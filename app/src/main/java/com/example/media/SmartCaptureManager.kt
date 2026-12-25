package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.core.AppConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class SmartCaptureRecord(
    val slot: Int,
    val cameraName: String,
    val captureIndex: Int,
    val maxPerEvent: Int,
    val clarityScore: Float,
    val timestampMs: Long,
    val fileName: String,
    val detectionType: String,
    val flashUsed: Boolean,
)

/**
 * Smart limited capture manager:
 * - Fast primary capture upon first person detection (capture #1).
 * - Measures clarity score (size, sharpness, viewing angle, stability).
 * - Allows at most 1 additional capture (total <= 2 per detection burst) ONLY when clarity improves significantly.
 * - Enforces a cooldown window after each burst to prevent random duplicate captures.
 * - Stores images in `Pictures/LocalMonitor/SmartCaptures` + JSON metadata sidecars in app-private organized storage.
 */
class SmartCaptureManager(private val context: Context) {

    private data class BurstState(
        var burstStartMs: Long = 0L,
        var captureCount: Int = 0,
        var bestClarityScore: Float = 0f,
        var cooldownUntilMs: Long = 0L,
    )

    private val slotBursts = ConcurrentHashMap<Int, BurstState>()

    /**
     * Evaluates whether a smart capture should execute for this person-detection frame,
     * and if so, saves the JPEG + structured JSON metadata immediately.
     */
    suspend fun evaluateAndCapture(
        slot: Int,
        cameraName: String,
        bitmap: Bitmap,
        clarityScore: Float,
        detectionType: String = "person",
        flashUsed: Boolean = false,
    ): SmartCaptureRecord? = withContext(Dispatchers.IO) {
        if (bitmap.isRecycled) return@withContext null

        val now = System.currentTimeMillis()
        val state = slotBursts.getOrPut(slot) { BurstState() }

        val shouldCapture: Int
        synchronized(state) {
            // Reset burst if burst window elapsed
            val burstExpired = state.burstStartMs > 0L &&
                (now - state.burstStartMs) > AppConstants.SMART_CAPTURE_BURST_WINDOW_MS
            if (burstExpired) {
                if (state.captureCount > 0 && state.cooldownUntilMs < now) {
                    state.cooldownUntilMs = now + AppConstants.SMART_CAPTURE_COOLDOWN_MS
                }
                state.burstStartMs = 0L
                state.captureCount = 0
                state.bestClarityScore = 0f
            }

            // Enforce active cooldown between bursts
            if (state.captureCount == 0 && now < state.cooldownUntilMs) {
                return@withContext null
            }

            when {
                // Shot #1: Fast primary capture immediately on person detection
                state.captureCount == 0 -> {
                    state.burstStartMs = now
                    state.captureCount = 1
                    state.bestClarityScore = clarityScore
                    shouldCapture = 1
                }

                // Shot #2 (hard cap <= 2): only if clarity meaningfully improved
                state.captureCount < AppConstants.MAX_SMART_CAPTURES_PER_EVENT &&
                    clarityScore >= state.bestClarityScore + AppConstants.SMART_CAPTURE_IMPROVEMENT_DELTA -> {
                    state.captureCount = 2
                    state.bestClarityScore = clarityScore
                    // Burst complete -> start cooldown right after reaching max cap
                    state.cooldownUntilMs = now + AppConstants.SMART_CAPTURE_COOLDOWN_MS
                    shouldCapture = 2
                }

                else -> return@withContext null
            }
        }

        val copy = runCatching { bitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
            ?: return@withContext null

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
        val clarityTag = clarityScore.toInt().coerceIn(0, 100)
        val baseName = "SMART_CH${slot}_S${shouldCapture}_Q${clarityTag}_$stamp"
        val fileName = "$baseName.jpg"

        val metadata = JSONObject().apply {
            put("timestampMs", now)
            put("timestampIso", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date(now)))
            put("slot", slot)
            put("cameraName", cameraName)
            put("captureIndex", shouldCapture)
            put("maxPerEvent", AppConstants.MAX_SMART_CAPTURES_PER_EVENT)
            put("clarityScore", String.format(Locale.US, "%.1f", clarityScore))
            put("detectionType", detectionType)
            put("flashUsed", flashUsed)
            put("fileName", fileName)
        }

        val saved = try {
            saveSmartImage(copy, fileName, metadata.toString())
            saveMetadataSidecar(baseName, metadata.toString(2))
            true
        } catch (e: Exception) {
            Log.e(TAG, "Smart capture save failed", e)
            false
        } finally {
            copy.recycle()
        }

        if (!saved) return@withContext null

        SmartCaptureRecord(
            slot = slot,
            cameraName = cameraName,
            captureIndex = shouldCapture,
            maxPerEvent = AppConstants.MAX_SMART_CAPTURES_PER_EVENT,
            clarityScore = clarityScore,
            timestampMs = now,
            fileName = fileName,
            detectionType = detectionType,
            flashUsed = flashUsed,
        )
    }

    private fun saveSmartImage(bitmap: Bitmap, fileName: String, descriptionJson: String) {
        val relativePath = "${Environment.DIRECTORY_PICTURES}/${AppConstants.MEDIA_FOLDER_NAME}/${AppConstants.SMART_CAPTURE_SUBFOLDER}"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
                put(MediaStore.Images.Media.DESCRIPTION, descriptionJson)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore insert returned null")
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "${AppConstants.MEDIA_FOLDER_NAME}/${AppConstants.SMART_CAPTURE_SUBFOLDER}",
            )
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, fileName)
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/jpeg"), null)
        }
    }

    private fun saveMetadataSidecar(baseName: String, jsonContent: String) {
        val metaDir = File(context.filesDir, "${AppConstants.MEDIA_FOLDER_NAME}/${AppConstants.SMART_CAPTURE_SUBFOLDER}")
        if (!metaDir.exists()) metaDir.mkdirs()
        val metaFile = File(metaDir, "$baseName.json")
        metaFile.writeText(jsonContent, Charsets.UTF_8)
    }

    fun resetBurst(slot: Int) {
        slotBursts.remove(slot)
    }

    fun resetAll() {
        slotBursts.clear()
    }

    companion object {
        private const val TAG = "SmartCaptureManager"
    }
}
