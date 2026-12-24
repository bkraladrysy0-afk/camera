package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import com.example.core.AppConstants
import com.example.network.CameraSlotState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class MediaSaveResult(
    val success: Boolean,
    val message: String,
)

/**
 * Handles saving single-camera snapshots, combined 4-camera grid snapshots,
 * and H.264 MP4 video recordings straight into MediaStore folder "LocalMonitor".
 */
class MediaCaptureManager(private val context: Context) {

    private fun timestampName(prefix: String, ext: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "${prefix}_${stamp}.$ext"
    }

    fun composeGridBitmap(slots: List<CameraSlotState>, maxAllowed: Int): Bitmap {
        val width = 1280
        val height = 720
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(Color.rgb(6, 11, 20))

        val halfW = width / 2
        val halfH = height / 2
        val pad = 4
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val borderPaint = Paint().apply {
            color = Color.rgb(35, 53, 80)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(241, 245, 249)
            textSize = 24f
            isFakeBoldText = true
        }
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(170, 6, 11, 20)
        }
        val emptyTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            textSize = 22f
            textAlign = Paint.Align.CENTER
        }

        val rects = listOf(
            Rect(pad, pad, halfW - pad, halfH - pad),
            Rect(halfW + pad, pad, width - pad, halfH - pad),
            Rect(pad, halfH + pad, halfW - pad, height - pad),
            Rect(halfW + pad, halfH + pad, width - pad, height - pad),
        )

        rects.forEachIndexed { index, rect ->
            val slot = slots.getOrNull(index)
            val isLocked = (index + 1) > maxAllowed
            val bmp = slot?.frame
            if (!isLocked && slot?.isConnected == true && bmp != null && !bmp.isRecycled) {
                canvas.drawBitmap(bmp, null, rect, paint)
            } else {
                canvas.drawRect(rect, Paint().apply { color = Color.rgb(14, 23, 38) })
                val label = if (isLocked) "مخصص لبريميوم (كاميرا ${index + 1})" else "لا يوجد اتصال (كاميرا ${index + 1})"
                canvas.drawText(label, rect.exactCenterX(), rect.exactCenterY(), emptyTextPaint)
            }
            canvas.drawRect(rect, borderPaint)
            // Label chip
            canvas.drawRect(
                rect.left.toFloat() + 10f,
                rect.top.toFloat() + 10f,
                rect.left.toFloat() + 210f,
                rect.top.toFloat() + 48f,
                badgeBgPaint,
            )
            val name = slot?.cameraName ?: "كاميرا ${index + 1}"
            canvas.drawText(name, rect.left.toFloat() + 20f, rect.top.toFloat() + 38f, textPaint)
        }

        // Timestamp watermark at bottom center
        val timeStamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 0, 212, 255)
            textSize = 20f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("LocalMonitor  •  $timeStamp", width / 2f, height - 18f, stampPaint)
        return result
    }

    suspend fun saveBitmapToGallery(bitmap: Bitmap, prefix: String): MediaSaveResult =
        withContext(Dispatchers.IO) {
            val fileName = timestampName(prefix, "jpg")
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/${AppConstants.MEDIA_FOLDER_NAME}")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: return@withContext MediaSaveResult(false, "تعذر إنشاء ملف الصورة في المعرض")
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
                        AppConstants.MEDIA_FOLDER_NAME,
                    )
                    if (!dir.exists()) dir.mkdirs()
                    val file = File(dir, fileName)
                    FileOutputStream(file).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    }
                    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/jpeg"), null)
                }
                MediaSaveResult(true, "تم حفظ اللقطة في مجلد ${AppConstants.MEDIA_FOLDER_NAME}")
            } catch (e: Exception) {
                Log.e(TAG, "Snapshot save failed", e)
                MediaSaveResult(false, "تعذر حفظ الصورة: تأكد من صلاحية التخزين")
            }
        }

    fun startVideoRecorder(prefix: String, width: Int = 640, height: Int = 480): Mp4FrameRecorder? {
        return try {
            val safeW = (width / 16) * 16
            val safeH = (height / 16) * 16
            val outFile = File(context.cacheDir, timestampName(prefix, "mp4"))
            Mp4FrameRecorder(context, outFile, safeW.coerceAtLeast(320), safeH.coerceAtLeast(240), prefix).apply {
                start()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start MP4 recorder", e)
            null
        }
    }

    companion object {
        private const val TAG = "MediaCaptureManager"
    }
}

/**
 * Encodes live Bitmap frames into H.264 MP4 via MediaCodec Surface + MediaMuxer
 * and publishes the completed clip directly to Movies/LocalMonitor.
 */
class Mp4FrameRecorder(
    private val context: Context,
    private val tempFile: File,
    private val width: Int,
    private val height: Int,
    private val prefix: String,
    private val fps: Int = 10,
) {
    private var codec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var trackIndex = -1
    private var muxerStarted = false
    private var frameCount = 0L
    private val bufferInfo = MediaCodec.BufferInfo()
    private val lock = Any()
    private var active = false

    fun start() {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, width * height * 3)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = encoder.createInputSurface()
        encoder.start()
        codec = encoder
        muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        active = true
    }

    fun writeFrame(bitmap: Bitmap) {
        synchronized(lock) {
            if (!active || inputSurface == null || codec == null) return
            if (bitmap.isRecycled) return
            try {
                val surface = inputSurface ?: return
                val canvas = surface.lockCanvas(null)
                canvas.drawColor(Color.rgb(6, 11, 20))
                val dst = Rect(0, 0, width, height)
                canvas.drawBitmap(bitmap, null, dst, null)
                surface.unlockCanvasAndPost(canvas)
                frameCount++
                drainEncoder(endOfStream = false)
            } catch (e: Exception) {
                Log.w(TAG, "Frame encode skipped", e)
            }
        }
    }

    fun stopAndSaveToGallery(): MediaSaveResult {
        synchronized(lock) {
            if (!active) return MediaSaveResult(false, "لا يوجد تسجيل نشط")
            active = false
            try {
                codec?.signalEndOfInputStream()
                drainEncoder(endOfStream = true)
            } catch (e: Exception) {
                Log.w(TAG, "Error draining encoder", e)
            } finally {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { inputSurface?.release() }
                runCatching { if (muxerStarted) muxer?.stop() }
                runCatching { muxer?.release() }
                codec = null
                inputSurface = null
                muxer = null
            }

            if (!tempFile.exists() || tempFile.length() == 0L || frameCount == 0L) {
                runCatching { tempFile.delete() }
                return MediaSaveResult(false, "لم يتم التقاط إطارات كافية للتسجيل")
            }

            return publishMp4ToGallery()
        }
    }

    private fun drainEncoder(endOfStream: Boolean) {
        val encoder = codec ?: return
        val m = muxer ?: return
        var attempts = 0
        while (attempts < 40) {
            val status = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            when {
                status == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) return
                    attempts++
                }
                status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = m.addTrack(encoder.outputFormat)
                        m.start()
                        muxerStarted = true
                    }
                }
                status >= 0 -> {
                    val data = encoder.getOutputBuffer(status)
                    if (data != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0 && muxerStarted) {
                        data.position(bufferInfo.offset)
                        data.limit(bufferInfo.offset + bufferInfo.size)
                        m.writeSampleData(trackIndex, data, bufferInfo)
                    }
                    encoder.releaseOutputBuffer(status, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                }
                else -> return
            }
        }
    }

    private fun publishMp4ToGallery(): MediaSaveResult {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "${prefix}_${stamp}.mp4"
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/${AppConstants.MEDIA_FOLDER_NAME}")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return MediaSaveResult(false, "تعذر إنشاء ملف الفيديو في المعرض")
                resolver.openOutputStream(uri)?.use { out ->
                    tempFile.inputStream().use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    AppConstants.MEDIA_FOLDER_NAME,
                )
                if (!dir.exists()) dir.mkdirs()
                val dstFile = File(dir, fileName)
                tempFile.copyTo(dstFile, overwrite = true)
                MediaScannerConnection.scanFile(context, arrayOf(dstFile.absolutePath), arrayOf("video/mp4"), null)
            }
            runCatching { tempFile.delete() }
            MediaSaveResult(true, "تم حفظ التسجيل في مجلد ${AppConstants.MEDIA_FOLDER_NAME}")
        } catch (e: Exception) {
            Log.e(TAG, "MP4 publish failed", e)
            runCatching { tempFile.delete() }
            MediaSaveResult(false, "تعذر حفظ الفيديو في المعرض")
        }
    }

    companion object {
        private const val TAG = "Mp4FrameRecorder"
    }
}
