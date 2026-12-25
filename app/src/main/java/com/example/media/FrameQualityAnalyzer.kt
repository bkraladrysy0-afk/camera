package com.example.media

import android.graphics.Bitmap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Lightweight on-device frame quality & lighting analyzer used for:
 * 1. Darkness detection (mean luminance 0..255).
 * 2. Smart capture clarity scoring (sharpness, target size, viewing angle, frame stability).
 */
object FrameQualityAnalyzer {

    private val previousThumbnails = ConcurrentHashMap<Int, IntArray>()

    /**
     * Fast subsampled luminance average (0..255) from a CameraX Y-plane byte array.
     */
    fun computeMeanLuminanceFromY(yBytes: ByteArray): Float {
        if (yBytes.isEmpty()) return 128f
        val step = (yBytes.size / 1200).coerceAtLeast(1)
        var sum = 0L
        var count = 0
        var i = 0
        while (i < yBytes.size) {
            sum += (yBytes[i].toInt() and 0xFF)
            count++
            i += step
        }
        return if (count == 0) 128f else sum.toFloat() / count.toFloat()
    }

    /**
     * Computes mean perceived luminance (0..255) from a decoded Bitmap.
     */
    fun computeMeanLuminance(bitmap: Bitmap): Float {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return 128f
        val w = bitmap.width
        val h = bitmap.height
        val stepX = (w / 24).coerceAtLeast(1)
        val stepY = (h / 18).coerceAtLeast(1)
        var sum = 0f
        var count = 0
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val p = bitmap.getPixel(x, y)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                sum += (0.299f * r + 0.587f * g + 0.114f * b)
                count++
                x += stepX
            }
            y += stepY
        }
        return if (count == 0) 128f else sum / count.toFloat()
    }

    /**
     * Computes an edge/sharpness score (0..100) using finite-difference gradient energy
     * across a downsampled grayscale grid (fast Laplacian/Sobel proxy).
     */
    fun computeSharpnessScore(bitmap: Bitmap): Float {
        if (bitmap.isRecycled || bitmap.width < 16 || bitmap.height < 16) return 0f
        val gridW = 48
        val gridH = 36
        val scaled = runCatching {
            Bitmap.createScaledBitmap(bitmap, gridW, gridH, true)
        }.getOrNull() ?: return 0f

        val luma = IntArray(gridW * gridH)
        var idx = 0
        for (y in 0 until gridH) {
            for (x in 0 until gridW) {
                val p = scaled.getPixel(x, y)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                luma[idx++] = (299 * r + 587 * g + 114 * b) / 1000
            }
        }
        if (scaled !== bitmap) scaled.recycle()

        var laplacianSum = 0.0
        var count = 0
        for (y in 1 until gridH - 1) {
            val row = y * gridW
            for (x in 1 until gridW - 1) {
                val c = luma[row + x]
                val lap = 4 * c - luma[row + x - 1] - luma[row + x + 1] - luma[row - gridW + x] - luma[row + gridW + x]
                laplacianSum += abs(lap)
                count++
            }
        }
        if (count == 0) return 0f
        val meanEdge = (laplacianSum / count).toFloat()
        // Normalize typical mobile surveillance JPEG edge values (~4..38) into 0..100
        return ((meanEdge / 32f) * 100f).coerceIn(0f, 100f)
    }

    /**
     * Estimates frame stability (0..100) by comparing a tiny grayscale thumbnail against
     * the previous frame from the same camera slot (lower motion blur => higher stability).
     */
    fun computeStabilityScore(slot: Int, bitmap: Bitmap): Float {
        if (bitmap.isRecycled || bitmap.width < 8 || bitmap.height < 8) return 50f
        val w = 24
        val h = 18
        val scaled = runCatching {
            Bitmap.createScaledBitmap(bitmap, w, h, true)
        }.getOrNull() ?: return 50f

        val current = IntArray(w * h)
        var idx = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val p = scaled.getPixel(x, y)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                current[idx++] = (299 * r + 587 * g + 114 * b) / 1000
            }
        }
        if (scaled !== bitmap) scaled.recycle()

        val prev = previousThumbnails.put(slot, current) ?: return 70f
        if (prev.size != current.size) return 70f

        var diffSum = 0L
        for (i in current.indices) {
            diffSum += abs(current[i] - prev[i])
        }
        val meanDiff = diffSum.toFloat() / current.size.toFloat()
        // 0 diff -> 100 stability; >= 40 diff -> 0 stability
        return (100f - (meanDiff * 2.5f)).coerceIn(0f, 100f)
    }

    /**
     * Combined clarity score (0..100) factoring:
     * - Sharpness (35%)
     * - Face/body bounding-box size ratio (30%)
     * - Frame stability (20%)
     * - Viewing angle / frontalness (15%)
     */
    fun computeClarityScore(
        bitmap: Bitmap,
        slot: Int,
        largestTargetRatio: Float,
        faceAnglePenalty: Float,
    ): Float {
        val sharpness = computeSharpnessScore(bitmap)
        val sizeScore = ((largestTargetRatio / 0.25f) * 100f).coerceIn(0f, 100f)
        val stability = computeStabilityScore(slot, bitmap)
        val angleScore = (100f - faceAnglePenalty.coerceIn(0f, 100f)).coerceIn(0f, 100f)
        return (0.35f * sharpness + 0.30f * sizeScore + 0.20f * stability + 0.15f * angleScore)
            .coerceIn(0f, 100f)
    }

    fun clearSlotHistory(slot: Int) {
        previousThumbnails.remove(slot)
    }

    fun clearAll() {
        previousThumbnails.clear()
    }
}
