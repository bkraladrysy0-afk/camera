package com.example.network

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject

data class ConnectionQrPayload(
    val ssid: String,
    val password: String,
    val ip: String,
    val port: Int,
    val version: Int = 1,
)

object QrCodeGenerator {

    fun encodePayloadJson(payload: ConnectionQrPayload): String {
        return JSONObject().apply {
            put("ssid", payload.ssid)
            put("pass", payload.password)
            put("ip", payload.ip)
            put("port", payload.port)
            put("ver", payload.version)
        }.toString()
    }

    fun parsePayload(raw: String): ConnectionQrPayload? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return runCatching {
            if (trimmed.startsWith("{")) {
                val obj = JSONObject(trimmed)
                val ip = obj.optString("ip", "").trim()
                val port = obj.optInt("port", 8080)
                if (ip.isEmpty()) return null
                ConnectionQrPayload(
                    ssid = obj.optString("ssid", ""),
                    password = obj.optString("pass", ""),
                    ip = ip,
                    port = if (port in 1..65535) port else 8080,
                    version = obj.optInt("ver", 1),
                )
            } else if (trimmed.startsWith("http://") || trimmed.contains(":")) {
                val cleaned = trimmed.removePrefix("http://").removePrefix("https://").substringBefore("/")
                val parts = cleaned.split(":")
                val ip = parts[0].trim()
                val port = parts.getOrNull(1)?.toIntOrNull() ?: 8080
                if (ip.isEmpty()) return null
                ConnectionQrPayload(
                    ssid = "",
                    password = "",
                    ip = ip,
                    port = if (port in 1..65535) port else 8080,
                )
            } else {
                null
            }
        }.getOrNull()
    }

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap? {
        return runCatching {
            val hints = mapOf(
                EncodeHintType.MARGIN to 1,
                EncodeHintType.CHARACTER_SET to "UTF-8",
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(sizePx * sizePx)
            val darkColor = Color.rgb(6, 11, 20)
            val lightColor = Color.rgb(241, 245, 249)
            for (y in 0 until sizePx) {
                val offset = y * sizePx
                for (x in 0 until sizePx) {
                    pixels[offset + x] = if (matrix.get(x, y)) darkColor else lightColor
                }
            }
            bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            bitmap
        }.getOrNull()
    }
}
