package com.specter.sls.cv

import kotlin.math.PI
import kotlin.math.abs

/**
 * One-Euro Filter (Casiez et al., CHI 2012) for jitter-free, low-latency skeletal joint tracking.
 * High smoothing when stationary (eliminates SLS shimmer), fast response when moving.
 */
class OneEuroFilter(
    private val minCutoff: Float = 1.6f,
    private val beta: Float = 0.045f,
    private val dCutoff: Float = 1.0f
) {
    private var prevValue: Float = 0f
    private var prevDerivative: Float = 0f
    private var prevTimeMs: Long = -1L

    fun filter(value: Float, timestampMs: Long): Float {
        if (prevTimeMs < 0L) {
            prevValue = value
            prevDerivative = 0f
            prevTimeMs = timestampMs
            return value
        }
        val dt = ((timestampMs - prevTimeMs).coerceAtLeast(1L)) / 1000f
        prevTimeMs = timestampMs

        val dx = (value - prevValue) / dt
        val aD = smoothingFactor(dt, dCutoff)
        val edx = exponentialSmoothing(aD, dx, prevDerivative)
        prevDerivative = edx

        val cutoff = minCutoff + beta * abs(edx)
        val a = smoothingFactor(dt, cutoff)
        val result = exponentialSmoothing(a, value, prevValue)
        prevValue = result
        return result
    }

    fun reset() {
        prevTimeMs = -1L
        prevDerivative = 0f
    }

    private fun smoothingFactor(dt: Float, cutoff: Float): Float {
        val r = (2f * PI.toFloat()) * cutoff * dt
        return r / (r + 1f)
    }

    private fun exponentialSmoothing(alpha: Float, current: Float, previous: Float): Float {
        return alpha * current + (1f - alpha) * previous
    }
}

/**
 * Paired X/Y One-Euro filter for a single 2D skeletal joint.
 */
class JointFilter2D(
    minCutoff: Float = 1.6f,
    beta: Float = 0.05f
) {
    private val fx = OneEuroFilter(minCutoff = minCutoff, beta = beta)
    private val fy = OneEuroFilter(minCutoff = minCutoff, beta = beta)

    fun filter(x: Float, y: Float, timestampMs: Long): Pair<Float, Float> {
        return fx.filter(x, timestampMs) to fy.filter(y, timestampMs)
    }
}
