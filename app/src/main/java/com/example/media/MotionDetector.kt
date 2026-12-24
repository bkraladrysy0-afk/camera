package com.example.media

import kotlin.math.abs

/**
 * Lightweight frame-difference motion detector using sampled luma bytes.
 */
class MotionDetector(
    private val pixelDiffThreshold: Int = 26,
    private val changedRatioThreshold: Float = 0.045f,
    private val cooldownMs: Long = 2200L,
) {
    private var previousSample: ByteArray? = null
    private var lastTriggerMs: Long = 0L

    fun analyzeLumaPlane(yBytes: ByteArray, step: Int = 16): Boolean {
        val sampleSize = (yBytes.size / step).coerceAtLeast(1)
        val current = ByteArray(sampleSize)
        var idx = 0
        var i = 0
        while (i < yBytes.size && idx < sampleSize) {
            current[idx] = yBytes[i]
            idx++
            i += step
        }

        val prev = previousSample
        previousSample = current
        if (prev == null || prev.size != current.size) return false

        var changed = 0
        for (k in current.indices) {
            val a = current[k].toInt() and 0xFF
            val b = prev[k].toInt() and 0xFF
            if (abs(a - b) > pixelDiffThreshold) {
                changed++
            }
        }

        val ratio = changed.toFloat() / current.size.toFloat()
        val now = System.currentTimeMillis()
        if (ratio >= changedRatioThreshold && now - lastTriggerMs >= cooldownMs) {
            lastTriggerMs = now
            return true
        }
        return false
    }

    fun reset() {
        previousSample = null
        lastTriggerMs = 0L
    }
}
