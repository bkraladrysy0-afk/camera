package com.example.network

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class SendResult {
    OK,
    PREMIUM_REQUIRED,
    FAILED,
}

class LocalStreamClient {

    fun checkServerStatus(ip: String, port: Int): Boolean {
        return runCatching {
            val url = URL("http://$ip:$port/status")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 2200
                readTimeout = 2200
                requestMethod = "GET"
            }
            val ok = conn.responseCode == 200
            conn.disconnect()
            ok
        }.getOrDefault(false)
    }

    fun sendVideoFrame(
        ip: String,
        port: Int,
        slot: Int,
        cameraName: String,
        jpegBytes: ByteArray,
        motionDetected: Boolean,
        audioEnabled: Boolean,
        personDetected: Boolean = false,
        objectDetected: Boolean = false,
        luminance: Int = -1,
        flashUsed: Boolean = false,
    ): SendResult {
        var conn: HttpURLConnection? = null
        return try {
            val encodedName = URLEncoder.encode(cameraName, "UTF-8")
            val url = URL("http://$ip:$port/frame/$slot")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 1800
                readTimeout = 1800
                useCaches = false
                setFixedLengthStreamingMode(jpegBytes.size)
                setRequestProperty("Content-Type", "image/jpeg")
                setRequestProperty("Connection", "keep-alive")
                setRequestProperty("X-Cam-Name", encodedName)
                setRequestProperty("X-Motion", if (motionDetected) "1" else "0")
                setRequestProperty("X-Audio", if (audioEnabled) "1" else "0")
                setRequestProperty("X-Person", if (personDetected) "1" else "0")
                setRequestProperty("X-Object", if (objectDetected) "1" else "0")
                if (luminance >= 0) {
                    setRequestProperty("X-Luminance", luminance.coerceIn(0, 255).toString())
                }
                setRequestProperty("X-Flash", if (flashUsed) "1" else "0")
            }
            conn.outputStream.use { out ->
                out.write(jpegBytes)
                out.flush()
            }
            when (conn.responseCode) {
                200 -> SendResult.OK
                403 -> SendResult.PREMIUM_REQUIRED
                else -> SendResult.FAILED
            }
        } catch (_: Exception) {
            SendResult.FAILED
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    fun sendAudioChunk(
        ip: String,
        port: Int,
        slot: Int,
        pcmBytes: ByteArray,
    ): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("http://$ip:$port/audio/$slot")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 1500
                readTimeout = 1500
                useCaches = false
                setFixedLengthStreamingMode(pcmBytes.size)
                setRequestProperty("Content-Type", "application/octet-stream")
                setRequestProperty("Connection", "keep-alive")
            }
            conn.outputStream.use { out ->
                out.write(pcmBytes)
                out.flush()
            }
            conn.responseCode == 200
        } catch (_: Exception) {
            false
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}
