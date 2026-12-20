package com.specter.sls.cv

import android.graphics.RectF
import com.specter.sls.domain.model.FigureSource
import com.specter.sls.domain.model.NormalizedJoint
import com.specter.sls.domain.model.PoseSkeletonTopology
import com.specter.sls.domain.model.TrackedFigure
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class RawPoseCandidate(
    val joints: List<NormalizedJoint>,
    val confidence: Float,
    val source: FigureSource
)

/**
 * Tracks multiple skeletal figures across frames with persistent IDs, One-Euro joint smoothing,
 * low-light confidence gating, and automatic reacquisition via a coasting hold window.
 */
class MultiFigureTracker(
    private val maxAssociationDistance: Float = 0.28f
) {
    private var nextId = 1
    private val activeTracks = mutableMapOf<Int, TrackState>()

    private data class TrackState(
        val id: Int,
        val filters: Array<JointFilter2D>,
        var figure: TrackedFigure,
        var lastCenterX: Float,
        var lastCenterY: Float,
        var lastUpdateMs: Long
    )

    data class UpdateResult(
        val figures: List<TrackedFigure>,
        val newlyAcquired: List<TrackedFigure>,
        val lost: List<TrackedFigure>
    )

    fun update(
        candidates: List<RawPoseCandidate>,
        timestampMs: Long,
        smoothingEnabled: Boolean,
        autoReacquireWindowMs: Long,
        isLowLight: Boolean
    ): UpdateResult {
        val matchedTrackIds = mutableSetOf<Int>()
        val matchedCandidateIndices = mutableSetOf<Int>()
        val newlyAcquired = mutableListOf<TrackedFigure>()
        val lost = mutableListOf<TrackedFigure>()

        // Compute candidate bounding boxes & centroids
        val candidateMeta = candidates.map { c ->
            val box = computeBoundingBox(c.joints)
            Triple(c, box, box.centerX() to box.centerY())
        }

        // Greedy nearest-centroid association sorted by distance
        val pairs = mutableListOf<Triple<Int, Int, Float>>()
        activeTracks.forEach { (trackId, state) ->
            candidateMeta.forEachIndexed { idx, (_, _, center) ->
                val dist = hypot(center.first - state.lastCenterX, center.second - state.lastCenterY)
                if (dist <= maxAssociationDistance) {
                    pairs.add(Triple(trackId, idx, dist))
                }
            }
        }
        pairs.sortBy { it.third }

        for ((trackId, candIdx, _) in pairs) {
            if (trackId in matchedTrackIds || candIdx in matchedCandidateIndices) continue
            matchedTrackIds.add(trackId)
            matchedCandidateIndices.add(candIdx)

            val state = activeTracks[trackId] ?: continue
            val (cand, rawBox, center) = candidateMeta[candIdx]
            val dtSec = ((timestampMs - state.lastUpdateMs).coerceAtLeast(16L)) / 1000f
            val vx = (center.first - state.lastCenterX) / dtSec
            val vy = (center.second - state.lastCenterY) / dtSec

            val smoothedJoints = if (smoothingEnabled) {
                cand.joints.map { j ->
                    val filter = state.filters.getOrNull(j.index)
                    if (filter != null && j.visibility > 0.15f) {
                        val (sx, sy) = filter.filter(j.x, j.y, timestampMs)
                        j.copy(x = sx.coerceIn(0f, 1f), y = sy.coerceIn(0f, 1f))
                    } else j
                }
            } else cand.joints

            // Slightly temper confidence jitter in low-light environments
            val blendedConfidence = if (isLowLight) {
                (state.figure.confidence * 0.45f + cand.confidence * 0.55f).coerceIn(0f, 1f)
            } else {
                (state.figure.confidence * 0.25f + cand.confidence * 0.75f).coerceIn(0f, 1f)
            }

            state.figure = TrackedFigure(
                id = trackId,
                joints = smoothedJoints,
                boundingBox = computeBoundingBox(smoothedJoints).ifEmpty(rawBox),
                confidence = blendedConfidence,
                isCoasting = false,
                coastingFrames = 0,
                lastSeenMs = timestampMs,
                velocityX = vx,
                velocityY = vy,
                source = cand.source
            )
            state.lastCenterX = center.first
            state.lastCenterY = center.second
            state.lastUpdateMs = timestampMs
        }

        // Spawn new tracks for unmatched candidates
        candidateMeta.forEachIndexed { idx, (cand, box, center) ->
            if (idx in matchedCandidateIndices) return@forEachIndexed
            val id = nextId++
            val filters = Array(PoseSkeletonTopology.LANDMARK_COUNT) {
                JointFilter2D(minCutoff = if (isLowLight) 1.2f else 1.8f, beta = 0.04f)
            }
            val smoothed = if (smoothingEnabled) {
                cand.joints.map { j ->
                    val f = filters.getOrNull(j.index)
                    if (f != null) {
                        val (sx, sy) = f.filter(j.x, j.y, timestampMs)
                        j.copy(x = sx, y = sy)
                    } else j
                }
            } else cand.joints

            val fig = TrackedFigure(
                id = id,
                joints = smoothed,
                boundingBox = box,
                confidence = cand.confidence,
                isCoasting = false,
                coastingFrames = 0,
                lastSeenMs = timestampMs,
                source = cand.source
            )
            activeTracks[id] = TrackState(
                id = id,
                filters = filters,
                figure = fig,
                lastCenterX = center.first,
                lastCenterY = center.second,
                lastUpdateMs = timestampMs
            )
            newlyAcquired.add(fig)
        }

        // Coast unmatched tracks for automatic reacquisition; expire after hold window
        val expiredIds = mutableListOf<Int>()
        activeTracks.forEach { (trackId, state) ->
            if (trackId in matchedTrackIds || newlyAcquired.any { it.id == trackId }) return@forEach
            val elapsed = timestampMs - state.figure.lastSeenMs
            if (elapsed <= autoReacquireWindowMs) {
                val decay = (1f - elapsed.toFloat() / autoReacquireWindowMs.coerceAtLeast(1L))
                state.figure = state.figure.copy(
                    isCoasting = true,
                    coastingFrames = state.figure.coastingFrames + 1,
                    confidence = (state.figure.confidence * (0.94f.coerceAtLeast(decay))).coerceAtLeast(0.08f)
                )
            } else {
                lost.add(state.figure)
                expiredIds.add(trackId)
            }
        }
        expiredIds.forEach { activeTracks.remove(it) }

        return UpdateResult(
            figures = activeTracks.values.map { it.figure }.sortedBy { it.id },
            newlyAcquired = newlyAcquired,
            lost = lost
        )
    }

    fun reset() {
        activeTracks.clear()
        nextId = 1
    }

    private fun computeBoundingBox(joints: List<NormalizedJoint>): RectF {
        var minX = 1f
        var minY = 1f
        var maxX = 0f
        var maxY = 0f
        var found = false
        for (j in joints) {
            if (j.visibility < 0.2f) continue
            found = true
            minX = min(minX, j.x)
            minY = min(minY, j.y)
            maxX = max(maxX, j.x)
            maxY = max(maxY, j.y)
        }
        return if (found) RectF(minX, minY, maxX, maxY) else RectF()
    }

    private fun RectF.ifEmpty(fallback: RectF): RectF = if (isEmpty) fallback else this
}
