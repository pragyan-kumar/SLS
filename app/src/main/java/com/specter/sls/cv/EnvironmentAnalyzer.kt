package com.specter.sls.cv

import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.RectF
import com.specter.sls.domain.model.FigureSource
import com.specter.sls.domain.model.MotionRegion
import com.specter.sls.domain.model.NormalizedJoint
import com.specter.sls.domain.model.PoseSkeletonTopology
import com.specter.sls.domain.model.TracedContour
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * High-speed, low-allocation environment analysis engine running on downsampled grayscale frames
 * (160x120) so real-time analysis comfortably sustains 30–60 FPS on mid-range Android devices.
 *
 * Computes:
 * - Sobel environmental edges
 * - Adaptive frame-differencing motion regions + decay trail heat
 * - Connected-component silhouettes & traced polygonal contours
 * - Human-like silhouette skeleton synthesis (used as graceful fallback when MediaPipe model is absent)
 * - Simulated Ironbow thermal heat-map (luminance + motion fusion)
 * - Monocular luminance depth map fallback (used when ARCore Depth API is unavailable)
 */
class EnvironmentAnalyzer(
    val width: Int = 160,
    val height: Int = 120
) {
    private val pixelCount = width * height
    private var prevLuma = FloatArray(pixelCount)
    private var currLuma = FloatArray(pixelCount)
    private var hasPrevFrame = false

    private val motionHeat = FloatArray(pixelCount)
    private val edgeMag = FloatArray(pixelCount)
    private val binaryMask = BooleanArray(pixelCount)
    private val visited = BooleanArray(pixelCount)

    private val edgePixels = IntArray(pixelCount)
    private val motionPixels = IntArray(pixelCount)
    private val thermalPixels = IntArray(pixelCount)
    private val fallbackDepthPixels = IntArray(pixelCount)
    private val sampleBuffer = IntArray(pixelCount)

    // BFS queue for connected-component contour extraction
    private val bfsQueue = IntArray(pixelCount)

    data class EnvironmentResult(
        val edgePixels: IntArray,
        val motionPixels: IntArray,
        val thermalPixels: IntArray,
        val fallbackDepthPixels: IntArray,
        val motionRegions: List<MotionRegion>,
        val contours: List<TracedContour>,
        val fallbackPoses: List<RawPoseCandidate>,
        val motionActivityPercent: Float,
        val avgSceneLuminance: Float,
        val isLowLight: Boolean
    )

    fun analyze(
        sourceBitmap: Bitmap,
        sensitivity: Float,
        generateFallbackPoses: Boolean,
        lowLightBoost: Boolean
    ): EnvironmentResult {
        val scaled = if (sourceBitmap.width == width && sourceBitmap.height == height) {
            sourceBitmap
        } else {
            Bitmap.createScaledBitmap(sourceBitmap, width, height, true)
        }
        scaled.getPixels(sampleBuffer, 0, width, 0, 0, width, height)
        if (scaled !== sourceBitmap) scaled.recycle()

        // 1. Extract luminance & estimate scene lighting
        var lumaSum = 0f
        for (i in 0 until pixelCount) {
            val c = sampleBuffer[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val y = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            currLuma[i] = y
            lumaSum += y
        }
        val avgLuma = lumaSum / pixelCount
        val isLowLight = avgLuma < 0.22f
        val gain = if (lowLightBoost && isLowLight) (0.32f / avgLuma.coerceAtLeast(0.05f)).coerceAtMost(3.2f) else 1f

        // 2. Adaptive frame-differencing motion heat + Sobel edge detection
        val motionThreshold = (0.14f - sensitivity * 0.085f).coerceIn(0.035f, 0.14f)
        val edgeThreshold = (0.28f - sensitivity * 0.15f).coerceIn(0.09f, 0.28f)
        var movingPixelsCount = 0

        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val idx = row + x
                val lum = (currLuma[idx] * gain).coerceIn(0f, 1f)

                // Motion decay + difference
                val diff = if (hasPrevFrame) abs(currLuma[idx] - prevLuma[idx]) else 0f
                val decayed = motionHeat[idx] * 0.80f
                val nextMotion = if (diff > motionThreshold) {
                    movingPixelsCount++
                    max(decayed, ((diff - motionThreshold) / (0.35f)).coerceIn(0f, 1f))
                } else decayed
                motionHeat[idx] = nextMotion

                // Binary foreground mask combines motion & bright silhouette delta
                binaryMask[idx] = nextMotion > 0.26f

                // Sobel edge magnitude (skip border)
                var mag = 0f
                if (x in 1 until width - 1 && y in 1 until height - 1) {
                    val tl = currLuma[(y - 1) * width + (x - 1)]
                    val tc = currLuma[(y - 1) * width + x]
                    val tr = currLuma[(y - 1) * width + (x + 1)]
                    val ml = currLuma[row + (x - 1)]
                    val mr = currLuma[row + (x + 1)]
                    val bl = currLuma[(y + 1) * width + (x - 1)]
                    val bc = currLuma[(y + 1) * width + x]
                    val br = currLuma[(y + 1) * width + (x + 1)]
                    val gx = -tl + tr - 2f * ml + 2f * mr - bl + br
                    val gy = -tl - 2f * tc - tr + bl + 2f * bc + br
                    mag = (sqrt(gx * gx + gy * gy) * gain).coerceIn(0f, 1f)
                }
                edgeMag[idx] = mag

                // Edge overlay pixel (phosphor green wireframe)
                edgePixels[idx] = if (mag > edgeThreshold) {
                    val alpha = ((mag - edgeThreshold) / (1f - edgeThreshold) * 235f).toInt().coerceIn(40, 235)
                    (alpha shl 24) or 0x002AF598
                } else 0

                // Motion trail overlay pixel (amber/crimson)
                motionPixels[idx] = if (nextMotion > 0.10f) {
                    val alpha = (nextMotion * 195f).toInt().coerceIn(0, 195)
                    val color = motionColor(nextMotion)
                    (alpha shl 24) or (color and 0x00FFFFFF)
                } else 0

                // Simulated thermal pixel (luminance + motion fusion -> Ironbow LUT)
                val thermalVal = (lum * 0.62f + nextMotion * 0.58f).coerceIn(0f, 1f)
                thermalPixels[idx] = (0xE0 shl 24) or (ironbowColor(thermalVal) and 0x00FFFFFF)

                // Monocular fallback depth approximation (vertical perspective prior + edge/luminance cue)
                val verticalPrior = (y.toFloat() / height)
                val depthCue = (verticalPrior * 0.58f + lum * 0.30f + mag * 0.12f).coerceIn(0f, 1f)
                fallbackDepthPixels[idx] = (0xCC shl 24) or (turboColor(depthCue) and 0x00FFFFFF)
            }
        }

        // Swap luminance buffers
        val tmp = prevLuma
        prevLuma = currLuma
        currLuma = tmp
        hasPrevFrame = true

        // 3. Extract connected-component motion regions & traced contours
        val (motionRegions, contours, fallbackPoses) = extractContoursAndMotionRegions(
            generateFallbackPoses = generateFallbackPoses
        )

        val motionActivityPct = (movingPixelsCount.toFloat() / pixelCount * 100f).coerceIn(0f, 100f)

        return EnvironmentResult(
            edgePixels = edgePixels,
            motionPixels = motionPixels,
            thermalPixels = thermalPixels,
            fallbackDepthPixels = fallbackDepthPixels,
            motionRegions = motionRegions,
            contours = contours,
            fallbackPoses = fallbackPoses,
            motionActivityPercent = motionActivityPct,
            avgSceneLuminance = avgLuma,
            isLowLight = isLowLight
        )
    }

    private fun extractContoursAndMotionRegions(
        generateFallbackPoses: Boolean
    ): Triple<List<MotionRegion>, List<TracedContour>, List<RawPoseCandidate>> {
        visited.fill(false)
        val regions = mutableListOf<MotionRegion>()
        val contours = mutableListOf<TracedContour>()
        val fallbackPoses = mutableListOf<RawPoseCandidate>()
        var contourId = 1

        // Stride 2 for fast region discovery
        for (sy in 2 until height - 2 step 2) {
            for (sx in 2 until width - 2 step 2) {
                val startIdx = sy * width + sx
                if (!binaryMask[startIdx] || visited[startIdx]) continue

                var head = 0
                var tail = 0
                bfsQueue[tail++] = startIdx
                visited[startIdx] = true

                var minX = sx
                var maxX = sx
                var minY = sy
                var maxY = sy
                var sumX = 0L
                var sumY = 0L
                var heatSum = 0f
                var area = 0

                while (head < tail && area < 4500) {
                    val cur = bfsQueue[head++]
                    val cx = cur % width
                    val cy = cur / width
                    area++
                    sumX += cx
                    sumY += cy
                    heatSum += motionHeat[cur]
                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxY) maxY = cy

                    // 4-neighbor expansion
                    if (cx > 1) {
                        val n = cur - 1
                        if (binaryMask[n] && !visited[n]) { visited[n] = true; bfsQueue[tail++] = n }
                    }
                    if (cx < width - 2) {
                        val n = cur + 1
                        if (binaryMask[n] && !visited[n]) { visited[n] = true; bfsQueue[tail++] = n }
                    }
                    if (cy > 1) {
                        val n = cur - width
                        if (binaryMask[n] && !visited[n]) { visited[n] = true; bfsQueue[tail++] = n }
                    }
                    if (cy < height - 2) {
                        val n = cur + width
                        if (binaryMask[n] && !visited[n]) { visited[n] = true; bfsQueue[tail++] = n }
                    }
                }

                if (area < 28) continue

                val normBox = RectF(
                    minX.toFloat() / width,
                    minY.toFloat() / height,
                    maxX.toFloat() / width,
                    maxY.toFloat() / height
                )
                val cx = (sumX.toFloat() / area) / width
                val cy = (sumY.toFloat() / area) / height
                val intensity = (heatSum / area).coerceIn(0f, 1f)

                regions.add(
                    MotionRegion(
                        boundingBox = normBox,
                        intensity = intensity,
                        centroid = PointF(cx, cy)
                    )
                )

                val w = (normBox.width()).coerceAtLeast(0.01f)
                val h = (normBox.height()).coerceAtLeast(0.01f)
                val aspect = h / w
                // Human-like vertical silhouette proportion heuristic
                val humanScore = when {
                    aspect in 1.35f..3.6f && h > 0.16f -> (0.55f + intensity * 0.4f).coerceAtMost(0.95f)
                    aspect in 1.0f..4.2f && h > 0.12f -> (0.35f + intensity * 0.35f).coerceAtMost(0.75f)
                    else -> (0.15f + intensity * 0.25f).coerceAtMost(0.45f)
                }

                val hullPoints = buildOctagonalContour(normBox, cx, cy)
                contours.add(
                    TracedContour(
                        id = contourId++,
                        points = hullPoints,
                        boundingBox = normBox,
                        centroid = PointF(cx, cy),
                        areaRatio = area.toFloat() / pixelCount,
                        humanLikenessScore = humanScore,
                        isMoving = intensity > 0.28f
                    )
                )

                if (generateFallbackPoses && humanScore >= 0.48f && fallbackPoses.size < 3) {
                    fallbackPoses.add(
                        synthesizeSilhouettePose(normBox, humanScore)
                    )
                }
            }
        }

        // Keep strongest regions/contours to maintain crisp, readable HUD
        return Triple(
            regions.sortedByDescending { it.intensity }.take(6),
            contours.sortedByDescending { it.humanLikenessScore }.take(6),
            fallbackPoses
        )
    }

    /** Builds a clean organic 8-vertex contour approximation around a detected region. */
    private fun buildOctagonalContour(box: RectF, cx: Float, cy: Float): List<PointF> {
        val hw = box.width() * 0.5f
        val hh = box.height() * 0.5f
        return listOf(
            PointF(cx, box.top),
            PointF(cx + hw * 0.68f, box.top + hh * 0.32f),
            PointF(box.right, cy),
            PointF(cx + hw * 0.62f, box.bottom - hh * 0.32f),
            PointF(cx, box.bottom),
            PointF(cx - hw * 0.62f, box.bottom - hh * 0.32f),
            PointF(box.left, cy),
            PointF(cx - hw * 0.68f, box.top + hh * 0.32f)
        )
    }

    /**
     * Synthesizes a 33-landmark silhouette-derived stick figure when the device is running
     * without the bundled MediaPipe `.task` model file. Clearly tagged `CV_SILHOUETTE`.
     */
    private fun synthesizeSilhouettePose(box: RectF, confidence: Float): RawPoseCandidate {
        val cx = box.centerX()
        val top = box.top
        val h = box.height().coerceAtLeast(0.18f)
        val w = box.width().coerceAtLeast(0.08f)

        val joints = MutableList(PoseSkeletonTopology.LANDMARK_COUNT) { idx ->
            NormalizedJoint(idx, cx, top + h * 0.5f, visibility = 0.0f)
        }

        fun set(idx: Int, x: Float, y: Float, vis: Float = confidence) {
            joints[idx] = NormalizedJoint(idx, x.coerceIn(0f, 1f), y.coerceIn(0f, 1f), visibility = vis)
        }

        // Head
        set(PoseSkeletonTopology.NOSE, cx, top + h * 0.11f)
        // Shoulders & arms
        set(PoseSkeletonTopology.LEFT_SHOULDER, cx - w * 0.28f, top + h * 0.26f)
        set(PoseSkeletonTopology.RIGHT_SHOULDER, cx + w * 0.28f, top + h * 0.26f)
        set(PoseSkeletonTopology.LEFT_ELBOW, cx - w * 0.42f, top + h * 0.41f)
        set(PoseSkeletonTopology.RIGHT_ELBOW, cx + w * 0.42f, top + h * 0.41f)
        set(PoseSkeletonTopology.LEFT_WRIST, cx - w * 0.36f, top + h * 0.55f)
        set(PoseSkeletonTopology.RIGHT_WRIST, cx + w * 0.36f, top + h * 0.55f)
        // Hips & legs
        set(PoseSkeletonTopology.LEFT_HIP, cx - w * 0.17f, top + h * 0.54f)
        set(PoseSkeletonTopology.RIGHT_HIP, cx + w * 0.17f, top + h * 0.54f)
        set(PoseSkeletonTopology.LEFT_KNEE, cx - w * 0.19f, top + h * 0.74f)
        set(PoseSkeletonTopology.RIGHT_KNEE, cx + w * 0.19f, top + h * 0.74f)
        set(PoseSkeletonTopology.LEFT_ANKLE, cx - w * 0.21f, top + h * 0.93f)
        set(PoseSkeletonTopology.RIGHT_ANKLE, cx + w * 0.21f, top + h * 0.93f)
        set(PoseSkeletonTopology.LEFT_FOOT_INDEX, cx - w * 0.26f, top + h * 0.97f)
        set(PoseSkeletonTopology.RIGHT_FOOT_INDEX, cx + w * 0.26f, top + h * 0.97f)

        return RawPoseCandidate(
            joints = joints,
            confidence = (confidence * 0.72f).coerceIn(0.25f, 0.75f),
            source = FigureSource.CV_SILHOUETTE
        )
    }

    private fun motionColor(t: Float): Int {
        val v = t.coerceIn(0f, 1f)
        return when {
            v < 0.5f -> {
                val k = v * 2f
                val r = (42 + (255 - 42) * k).toInt()
                val g = (245 + (176 - 245) * k).toInt()
                val b = (152 * (1f - k)).toInt()
                (r shl 16) or (g shl 8) or b
            }
            else -> {
                val k = (v - 0.5f) * 2f
                val r = 255
                val g = (176 * (1f - k) + 56 * k).toInt()
                val b = (32 * (1f - k) + 64 * k).toInt()
                (r shl 16) or (g shl 8) or b
            }
        }
    }

    /** Ironbow pseudo-thermal color ramp (deep violet -> blue -> magenta -> orange -> yellow -> white). */
    private fun ironbowColor(t: Float): Int {
        val v = t.coerceIn(0f, 1f)
        val r = (min(1f, max(0f, (v - 0.15f) * 1.6f)) * 255f).toInt()
        val g = (min(1f, max(0f, (v - 0.48f) * 2.0f)) * 255f).toInt()
        val b = when {
            v < 0.35f -> (v / 0.35f * 165f + 24f).toInt()
            v < 0.72f -> ((1f - (v - 0.35f) / 0.37f) * 189f).toInt()
            else -> (((v - 0.72f) / 0.28f) * 190f).toInt()
        }.coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }

    /** Compact Turbo-like depth ramp (near = warm amber/red, mid = cyan/green, far = deep indigo). */
    private fun turboColor(t: Float): Int {
        val v = t.coerceIn(0f, 1f)
        val r = (sinApprox(v * 3.14f - 0.4f).coerceIn(0f, 1f) * 255f).toInt()
        val g = (sinApprox(v * 3.14f + 0.1f).coerceIn(0f, 1f) * 255f).toInt()
        val b = (sinApprox((1f - v) * 3.14f + 0.2f).coerceIn(0f, 1f) * 255f).toInt()
        return (r shl 16) or (g shl 8) or b
    }

    private fun sinApprox(x: Float): Float = kotlin.math.sin(x.toDouble()).toFloat()

    fun reset() {
        hasPrevFrame = false
        motionHeat.fill(0f)
    }
}
