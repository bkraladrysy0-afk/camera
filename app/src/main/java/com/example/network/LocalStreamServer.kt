package com.example.network

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.core.AppConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class CameraSlotState(
    val slot: Int, // 1..4
    val cameraName: String = "كاميرا $slot",
    val isConnected: Boolean = false,
    val frame: Bitmap? = null,
    val latestJpegBytes: ByteArray? = null,
    val fps: Int = 0,
    val lastFrameTimestampMs: Long = 0L,
    val motionDetected: Boolean = false,
    val lastMotionTimestampMs: Long = 0L,
    val hasAudio: Boolean = false,
    val clientIp: String = "",
    val personDetected: Boolean = false,
    val objectDetected: Boolean = false,
    val luminance: Int = -1,
    val flashUsed: Boolean = false,
    val lastClarityScore: Float = 0f,
    val smartCaptureCount: Int = 0,
)

data class MotionEvent(
    val slot: Int,
    val cameraName: String,
    val timestampMs: Long,
)

class LocalStreamServer(
    private val maxAllowedSlotsProvider: () -> Int,
    private val onAudioChunk: (slot: Int, pcmBytes: ByteArray) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val executor = Executors.newCachedThreadPool()
    private val running = AtomicBoolean(false)

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var watchdogJob: Job? = null

    private val _boundPort = MutableStateFlow(AppConstants.DEFAULT_SERVER_PORT)
    val boundPort: StateFlow<Int> = _boundPort.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _slots = MutableStateFlow(
        (1..4).map { CameraSlotState(slot = it) },
    )
    val slots: StateFlow<List<CameraSlotState>> = _slots.asStateFlow()

    private val _motionEvents = MutableSharedFlow<MotionEvent>(extraBufferCapacity = 16)
    val motionEvents: SharedFlow<MotionEvent> = _motionEvents.asSharedFlow()

    private val frameCounters = ConcurrentHashMap<Int, AtomicInteger>()
    private val lastFpsCalcTime = ConcurrentHashMap<Int, Long>()
    private val currentFps = ConcurrentHashMap<Int, Int>()
    private val lastMotionEmitTime = ConcurrentHashMap<Int, Long>()

    @Synchronized
    fun start(): Int {
        if (running.get()) return _boundPort.value

        var socket: ServerSocket? = null
        var chosenPort = AppConstants.DEFAULT_SERVER_PORT
        for (port in AppConstants.FALLBACK_PORTS) {
            try {
                socket = ServerSocket(port, 32, InetAddress.getByName("0.0.0.0"))
                socket.reuseAddress = true
                chosenPort = port
                break
            } catch (e: Exception) {
                Log.w(TAG, "Port $port busy, trying next", e)
            }
        }

        if (socket == null) {
            socket = runCatching { ServerSocket(0, 32, InetAddress.getByName("0.0.0.0")) }.getOrNull()
            chosenPort = socket?.localPort ?: AppConstants.DEFAULT_SERVER_PORT
        }

        serverSocket = socket
        _boundPort.value = chosenPort
        running.set(socket != null)
        _isRunning.value = socket != null

        if (socket == null) return chosenPort

        acceptJob = scope.launch {
            while (running.get() && isActive) {
                try {
                    val client = socket.accept()
                    client.soTimeout = 10_000
                    client.tcpNoDelay = true
                    executor.execute { handleClient(client) }
                } catch (e: Exception) {
                    if (running.get()) {
                        Log.w(TAG, "Accept error", e)
                    }
                }
            }
        }

        watchdogJob = scope.launch {
            while (running.get() && isActive) {
                delay(1500L)
                pruneStaleStreams()
            }
        }

        return chosenPort
    }

    @Synchronized
    fun stop() {
        running.set(false)
        _isRunning.value = false
        acceptJob?.cancel()
        watchdogJob?.cancel()
        runCatching { serverSocket?.close() }
        serverSocket = null
        _slots.value = (1..4).map { CameraSlotState(slot = it) }
        frameCounters.clear()
        currentFps.clear()
    }

    private fun handleClient(socket: Socket) {
        try {
            val input = BufferedInputStream(socket.getInputStream(), 32 * 1024)
            val output = socket.getOutputStream()
            val clientIp = socket.inetAddress?.hostAddress ?: ""

            while (running.get() && !socket.isClosed) {
                val requestLine = readAsciiLine(input) ?: break
                if (requestLine.isBlank()) continue

                val parts = requestLine.split(" ")
                if (parts.size < 2) break
                val method = parts[0].uppercase()
                val path = parts[1].substringBefore("?")

                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readAsciiLine(input) ?: return
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        val key = line.substring(0, idx).trim().lowercase()
                        val value = line.substring(idx + 1).trim()
                        headers[key] = value
                    }
                }

                val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, MAX_PAYLOAD_BYTES) ?: 0
                val connectionHeader = headers["connection"]?.lowercase() ?: "close"

                when {
                    method == "GET" && path == "/status" -> {
                        val maxSlots = maxAllowedSlotsProvider()
                        val active = _slots.value.count { it.isConnected }
                        val json = JSONObject().apply {
                            put("ok", true)
                            put("activeSlots", active)
                            put("maxSlots", maxSlots)
                            put("port", _boundPort.value)
                        }.toString()
                        writeResponse(output, 200, "OK", "application/json", json.toByteArray(), keepAlive = false)
                        break
                    }

                    method == "POST" && path.startsWith("/frame/") -> {
                        val slot = path.removePrefix("/frame/").toIntOrNull()
                        val maxSlots = maxAllowedSlotsProvider()
                        val body = readExactBytes(input, contentLength)
                        if (slot == null || slot !in 1..4) {
                            writeResponse(output, 400, "Bad Request", "text/plain", "INVALID_SLOT".toByteArray(), false)
                            break
                        }
                        if (slot > maxSlots) {
                            writeResponse(output, 403, "Forbidden", "text/plain", "PREMIUM_REQUIRED".toByteArray(), false)
                            break
                        }
                        if (body.isNotEmpty()) {
                            val rawName = headers["x-cam-name"].orEmpty()
                            val decodedName = runCatching {
                                URLDecoder.decode(rawName, "UTF-8")
                            }.getOrDefault(rawName).ifBlank { "كاميرا $slot" }.take(28)
                            val motionFlag = headers["x-motion"] == "1"
                            val audioFlag = headers["x-audio"] == "1"
                            val personFlag = headers["x-person"] == "1"
                            val objectFlag = headers["x-object"] == "1"
                            val luminanceVal = headers["x-luminance"]?.toIntOrNull()?.coerceIn(0, 255) ?: -1
                            val flashFlag = headers["x-flash"] == "1"
                            processIncomingFrame(
                                slot = slot,
                                cameraName = decodedName,
                                jpegBytes = body,
                                motionFlag = motionFlag,
                                hasAudio = audioFlag,
                                clientIp = clientIp,
                                personFlag = personFlag,
                                objectFlag = objectFlag,
                                luminance = luminanceVal,
                                flashUsed = flashFlag,
                            )
                        }
                        val keepAlive = connectionHeader == "keep-alive"
                        writeResponse(output, 200, "OK", "text/plain", "OK".toByteArray(), keepAlive)
                        if (!keepAlive) break
                    }

                    method == "POST" && path.startsWith("/audio/") -> {
                        val slot = path.removePrefix("/audio/").toIntOrNull()
                        val maxSlots = maxAllowedSlotsProvider()
                        val body = readExactBytes(input, contentLength)
                        if (slot != null && slot in 1..maxSlots && body.isNotEmpty()) {
                            onAudioChunk(slot, body)
                        }
                        val keepAlive = connectionHeader == "keep-alive"
                        writeResponse(output, 200, "OK", "text/plain", "OK".toByteArray(), keepAlive)
                        if (!keepAlive) break
                    }

                    method == "GET" && path.startsWith("/mjpeg/") -> {
                        val slot = path.removePrefix("/mjpeg/").toIntOrNull() ?: 1
                        streamMjpegToClient(slot, output)
                        break
                    }

                    else -> {
                        if (contentLength > 0) readExactBytes(input, contentLength)
                        writeResponse(output, 404, "Not Found", "text/plain", "NOT_FOUND".toByteArray(), false)
                        break
                    }
                }
            }
        } catch (_: SocketTimeoutException) {
            // Normal idle timeout
        } catch (_: Exception) {
            // Client disconnected
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun processIncomingFrame(
        slot: Int,
        cameraName: String,
        jpegBytes: ByteArray,
        motionFlag: Boolean,
        hasAudio: Boolean,
        clientIp: String,
        personFlag: Boolean = false,
        objectFlag: Boolean = false,
        luminance: Int = -1,
        flashUsed: Boolean = false,
    ) {
        val now = System.currentTimeMillis()
        val decoded = runCatching {
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, opts)
        }.getOrNull() ?: return

        val counter = frameCounters.getOrPut(slot) { AtomicInteger(0) }
        val count = counter.incrementAndGet()
        val lastCalc = lastFpsCalcTime.getOrPut(slot) { now }
        if (now - lastCalc >= 1000L) {
            val fpsVal = ((count * 1000L) / (now - lastCalc).coerceAtLeast(1L)).toInt()
            currentFps[slot] = fpsVal
            counter.set(0)
            lastFpsCalcTime[slot] = now
        }

        val slotIndex = slot - 1
        val currentList = _slots.value.toMutableList()
        val prev = currentList[slotIndex]
        val activeMotion = motionFlag || (now - prev.lastMotionTimestampMs < AppConstants.MOTION_ALERT_HOLD_MS)
        val newMotionTs = if (motionFlag) now else prev.lastMotionTimestampMs

        currentList[slotIndex] = CameraSlotState(
            slot = slot,
            cameraName = cameraName,
            isConnected = true,
            frame = decoded,
            latestJpegBytes = jpegBytes,
            fps = currentFps[slot] ?: 1,
            lastFrameTimestampMs = now,
            motionDetected = activeMotion,
            lastMotionTimestampMs = newMotionTs,
            hasAudio = hasAudio,
            clientIp = clientIp,
            personDetected = personFlag || prev.personDetected,
            objectDetected = objectFlag || prev.objectDetected,
            luminance = if (luminance >= 0) luminance else prev.luminance,
            flashUsed = flashUsed,
            lastClarityScore = prev.lastClarityScore,
            smartCaptureCount = prev.smartCaptureCount,
        )
        _slots.value = currentList

        if (motionFlag) {
            val lastEmit = lastMotionEmitTime[slot] ?: 0L
            if (now - lastEmit > AppConstants.MOTION_ALERT_HOLD_MS) {
                lastMotionEmitTime[slot] = now
                _motionEvents.tryEmit(MotionEvent(slot, cameraName, now))
            }
        }
    }

    fun updateSlotDetectionMetadata(
        slot: Int,
        personDetected: Boolean,
        objectDetected: Boolean,
        clarityScore: Float? = null,
        smartCaptureDelta: Int = 0,
    ) {
        val index = slot - 1
        if (index !in 0..3) return
        val list = _slots.value.toMutableList()
        val prev = list[index]
        if (!prev.isConnected) return
        list[index] = prev.copy(
            personDetected = personDetected,
            objectDetected = objectDetected,
            lastClarityScore = clarityScore ?: prev.lastClarityScore,
            smartCaptureCount = prev.smartCaptureCount + smartCaptureDelta,
        )
        _slots.value = list
    }

    private fun pruneStaleStreams() {
        val now = System.currentTimeMillis()
        var changed = false
        val updated = _slots.value.map { slotState ->
            if (slotState.isConnected && now - slotState.lastFrameTimestampMs > AppConstants.STREAM_STALE_TIMEOUT_MS) {
                changed = true
                currentFps.remove(slotState.slot)
                frameCounters.remove(slotState.slot)
                CameraSlotState(slot = slotState.slot)
            } else if (slotState.motionDetected && now - slotState.lastMotionTimestampMs >= AppConstants.MOTION_ALERT_HOLD_MS) {
                changed = true
                slotState.copy(motionDetected = false)
            } else {
                slotState
            }
        }
        if (changed) {
            _slots.value = updated
        }
    }

    private fun streamMjpegToClient(slot: Int, output: java.io.OutputStream) {
        val boundary = "frameboundary"
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: multipart/x-mixed-replace; boundary=$boundary\r\n")
            append("Cache-Control: no-cache\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        var lastSentTs = 0L
        while (running.get()) {
            val state = _slots.value.getOrNull(slot - 1) ?: break
            val bytes = state.latestJpegBytes
            if (state.isConnected && bytes != null && state.lastFrameTimestampMs != lastSentTs) {
                lastSentTs = state.lastFrameTimestampMs
                val partHeader = "--$boundary\r\nContent-Type: image/jpeg\r\nContent-Length: ${bytes.size}\r\n\r\n"
                output.write(partHeader.toByteArray(Charsets.US_ASCII))
                output.write(bytes)
                output.write("\r\n".toByteArray(Charsets.US_ASCII))
                output.flush()
            }
            Thread.sleep(80L)
        }
    }

    private fun writeResponse(
        output: java.io.OutputStream,
        code: Int,
        reason: String,
        contentType: String,
        body: ByteArray,
        keepAlive: Boolean,
    ) {
        val conn = if (keepAlive) "keep-alive" else "close"
        val header = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Connection: $conn\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    private fun readAsciiLine(input: InputStream): String? {
        val out = ByteArrayOutputStream(64)
        var b = input.read()
        if (b == -1) return null
        while (b != -1) {
            if (b == '\n'.code) break
            if (b != '\r'.code) {
                out.write(b)
                if (out.size() > 4096) break
            }
            b = input.read()
        }
        return out.toString(Charsets.US_ASCII.name())
    }

    private fun readExactBytes(input: InputStream, length: Int): ByteArray {
        if (length <= 0) return ByteArray(0)
        val buffer = ByteArray(length)
        var total = 0
        while (total < length) {
            val read = input.read(buffer, total, length - total)
            if (read == -1) break
            total += read
        }
        return if (total == length) buffer else buffer.copyOf(total)
    }

    companion object {
        private const val TAG = "LocalStreamServer"
        private const val MAX_PAYLOAD_BYTES = 2 * 1024 * 1024 // 2 MB cap per frame/chunk
    }
}
