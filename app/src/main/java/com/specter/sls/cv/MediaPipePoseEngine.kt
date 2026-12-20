package com.specter.sls.cv

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import com.specter.sls.domain.model.FigureSource
import com.specter.sls.domain.model.NormalizedJoint
import com.specter.sls.domain.model.PoseEngineStatus
import java.util.concurrent.atomic.AtomicReference

/**
 * Multi-pose real-time skeletal landmark engine powered by MediaPipe Pose Landmarker.
 *
 * Looks for `pose_landmarker_lite.task` (or `pose_landmarker_full.task`) in `app/src/main/assets/`.
 * Attempts GPU delegate first and gracefully falls back to CPU delegate, and then to
 * [PoseEngineStatus.CONTOUR_FALLBACK] if no `.task` model bundle is packaged yet.
 */
class MediaPipePoseEngine(private val context: Context) {

    private var poseLandmarker: PoseLandmarker? = null
    private val latestCandidates = AtomicReference<List<RawPoseCandidate>>(emptyList())

    var status: PoseEngineStatus = PoseEngineStatus.INITIALIZING
        private set

    var gpuDelegateActive: Boolean = false
        private set

    fun initialize(maxPoses: Int = 5): PoseEngineStatus {
        val modelAsset = findBundledModelAsset()
        if (modelAsset == null) {
            Log.w(TAG, "No MediaPipe pose_landmarker*.task asset found; using CV silhouette fallback.")
            status = PoseEngineStatus.CONTOUR_FALLBACK
            gpuDelegateActive = false
            return status
        }

        // Try GPU delegate first, then CPU
        if (tryCreateLandmarker(modelAsset, Delegate.GPU, maxPoses)) {
            status = PoseEngineStatus.MEDIAPIPE_GPU
            gpuDelegateActive = true
            return status
        }
        if (tryCreateLandmarker(modelAsset, Delegate.CPU, maxPoses)) {
            status = PoseEngineStatus.MEDIAPIPE_CPU
            gpuDelegateActive = false
            return status
        }

        status = PoseEngineStatus.CONTOUR_FALLBACK
        gpuDelegateActive = false
        return status
    }

    private fun findBundledModelAsset(): String? {
        val candidates = listOf(
            "pose_landmarker_lite.task",
            "pose_landmarker_full.task",
            "pose_landmarker_heavy.task"
        )
        val assetList = runCatching { context.assets.list("")?.toSet() }.getOrNull() ?: return null
        return candidates.firstOrNull { it in assetList }
    }

    private fun tryCreateLandmarker(modelPath: String, delegate: Delegate, maxPoses: Int): Boolean {
        return try {
            val baseOptions = BaseOptions.builder()
                .setDelegate(delegate)
                .setModelAssetPath(modelPath)
                .build()

            val options = PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumPoses(maxPoses)
                .setMinPoseDetectionConfidence(0.42f)
                .setMinPosePresenceConfidence(0.42f)
                .setMinTrackingConfidence(0.42f)
                .setOutputSegmentationMasks(false)
                .setResultListener { result, _ -> onPoseResult(result) }
                .setErrorListener { error ->
                    Log.e(TAG, "MediaPipe pose error: ${error.message}")
                }
                .build()

            poseLandmarker = PoseLandmarker.createFromOptions(context, options)
            Log.i(TAG, "MediaPipe Pose Landmarker initialized with $modelPath ($delegate)")
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to init MediaPipe with delegate=$delegate: ${t.message}")
            poseLandmarker = null
            false
        }
    }

    private fun onPoseResult(result: PoseLandmarkerResult) {
        val poses = result.landmarks().map { landmarkList ->
            val joints = landmarkList.mapIndexed { idx, lm ->
                val vis = lm.visibility().orElse(0.8f)
                NormalizedJoint(
                    index = idx,
                    x = lm.x().coerceIn(0f, 1f),
                    y = lm.y().coerceIn(0f, 1f),
                    z = lm.z(),
                    visibility = vis
                )
            }
            val avgVis = if (joints.isNotEmpty()) {
                joints.map { it.visibility }.average().toFloat()
            } else 0f
            RawPoseCandidate(
                joints = joints,
                confidence = avgVis.coerceIn(0f, 1f),
                source = FigureSource.MEDIAPIPE
            )
        }
        latestCandidates.set(poses)
    }

    fun detectAsync(bitmap: Bitmap) {
        val landmarker = poseLandmarker ?: return
        try {
            val mpImage = BitmapImageBuilder(bitmap).build()
            landmarker.detectAsync(mpImage, SystemClock.uptimeMillis())
        } catch (t: Throwable) {
            Log.w(TAG, "detectAsync error: ${t.message}")
        }
    }

    fun getLatestPoses(): List<RawPoseCandidate> = latestCandidates.get()

    val isUsingMediaPipe: Boolean get() = poseLandmarker != null

    fun close() {
        runCatching { poseLandmarker?.close() }
        poseLandmarker = null
    }

    companion object {
        private const val TAG = "MediaPipePoseEngine"
    }
}
