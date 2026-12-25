package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.util.Log
import androidx.camera.core.ImageProxy
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.LocalMonitorApp
import com.example.core.AppConstants
import com.example.media.FrameQualityAnalyzer
import com.example.media.MotionDetector
import com.example.network.DiscoveredHub
import com.example.network.QrCodeGenerator
import com.example.network.SendResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class CameraConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    PREMIUM_BLOCKED,
}

data class SmartFlashPulseRequest(
    val requestId: Long,
    val slot: Int,
    val cameraName: String,
    val clarityHint: Float,
    val luminance: Float,
)

data class CameraNodeUiState(
    val serverIpPort: String = "192.168.43.1:8080",
    val selectedSlot: Int = 1,
    val cameraName: String = "كاميرا المدخل",
    val isStreaming: Boolean = false,
    val connectionStatus: CameraConnectionStatus = CameraConnectionStatus.DISCONNECTED,
    val useFrontCamera: Boolean = false,
    val torchEnabled: Boolean = false,
    val smartFlashEnabled: Boolean = true,
    val isSmartFlashCapturing: Boolean = false,
    val currentLuminance: Float = 128f,
    val personDetectedOnNode: Boolean = false,
    val objectDetectedOnNode: Boolean = false,
    val audioEnabled: Boolean = false,
    val motionEnabled: Boolean = true,
    val motionTriggeredRecently: Boolean = false,
    val dimModeEnabled: Boolean = false,
    val qrScannerActive: Boolean = false,
    val lastQrSsid: String = "",
    val lastQrPassword: String = "",
    val framesSent: Int = 0,
    val discoveredHubs: List<DiscoveredHub> = emptyList(),
    val isDiscovering: Boolean = false,
)

class CameraNodeViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as LocalMonitorApp).container
    private val streamClient = container.streamClient
    private val audioEngine = container.audioEngine
    private val networkManager = container.networkManager
    private val visionEngine = container.visionDetectorEngine
    private val smartCaptureManager = container.smartCaptureManager
    private val motionDetector = MotionDetector()

    private val _uiState = MutableStateFlow(CameraNodeUiState())
    val uiState: StateFlow<CameraNodeUiState> = _uiState.asStateFlow()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 10)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    private val _smartFlashPulse = MutableSharedFlow<SmartFlashPulseRequest>(extraBufferCapacity = 4)
    val smartFlashPulse: SharedFlow<SmartFlashPulseRequest> = _smartFlashPulse.asSharedFlow()

    private val sendingFrame = AtomicBoolean(false)
    private val analyzingNodeFrame = AtomicBoolean(false)
    private val lastFrameSentMs = AtomicLong(0L)
    private val lastNodeVisionMs = AtomicLong(0L)
    private val lastSmartFlashMs = AtomicLong(0L)
    private var consecutiveFailures = 0

    @Volatile
    private var nextFrameHasFlashFlag = false

    @Volatile
    private var pendingFlashSnapshotSave = false

    init {
        viewModelScope.launch {
            networkManager.discoveredHubs.collect { hubs ->
                _uiState.value = _uiState.value.copy(discoveredHubs = hubs)
            }
        }
        viewModelScope.launch {
            networkManager.isDiscovering.collect { discovering ->
                _uiState.value = _uiState.value.copy(isDiscovering = discovering)
            }
        }
    }

    fun updateServerIpPort(value: String) {
        _uiState.value = _uiState.value.copy(serverIpPort = value.trim())
    }

    fun updateSelectedSlot(slot: Int) {
        _uiState.value = _uiState.value.copy(selectedSlot = slot.coerceIn(1, 4))
    }

    fun updateCameraName(name: String) {
        _uiState.value = _uiState.value.copy(cameraName = name.take(24))
    }

    fun toggleLensFacing() {
        _uiState.value = _uiState.value.copy(
            useFrontCamera = !_uiState.value.useFrontCamera,
            torchEnabled = false,
            isSmartFlashCapturing = false,
        )
    }

    fun toggleTorch() {
        if (_uiState.value.useFrontCamera) {
            _toastMessage.tryEmit("الفلاش متاح مع الكاميرا الخلفية فقط")
            return
        }
        _uiState.value = _uiState.value.copy(torchEnabled = !_uiState.value.torchEnabled)
    }

    fun toggleSmartFlash() {
        val next = !_uiState.value.smartFlashEnabled
        _uiState.value = _uiState.value.copy(smartFlashEnabled = next)
        _toastMessage.tryEmit(
            if (next) "تم تفعيل الفلاش الذكي في الظلام" else "تم إيقاف الفلاش الذكي",
        )
    }

    fun setSmartFlashActive(active: Boolean) {
        _uiState.value = _uiState.value.copy(isSmartFlashCapturing = active)
    }

    fun markCaptureFlashFrameNow() {
        nextFrameHasFlashFlag = true
        pendingFlashSnapshotSave = true
    }

    fun toggleMotionDetection() {
        motionDetector.reset()
        _uiState.value = _uiState.value.copy(motionEnabled = !_uiState.value.motionEnabled)
    }

    fun toggleDimMode(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(dimModeEnabled = enabled)
    }

    fun setQrScannerActive(active: Boolean) {
        _uiState.value = _uiState.value.copy(qrScannerActive = active)
    }

    fun onQrCodeScanned(rawValue: String) {
        val parsed = QrCodeGenerator.parsePayload(rawValue)
        if (parsed != null) {
            _uiState.value = _uiState.value.copy(
                serverIpPort = "${parsed.ip}:${parsed.port}",
                lastQrSsid = parsed.ssid,
                lastQrPassword = parsed.password,
                qrScannerActive = false,
            )
            _toastMessage.tryEmit("تم قراءة عنوان شاشة المراقبة: ${parsed.ip}:${parsed.port}")
        }
    }

    fun startDiscovery() {
        networkManager.startNsdDiscovery()
        _toastMessage.tryEmit("جاري البحث عن شاشات المراقبة في الشبكة المحلية…")
    }

    fun selectDiscoveredHub(hub: DiscoveredHub) {
        networkManager.stopNsdDiscovery()
        _uiState.value = _uiState.value.copy(serverIpPort = "${hub.host}:${hub.port}")
        _toastMessage.tryEmit("تم اختيار ${hub.name}")
    }

    fun toggleAudioStreaming(hasAudioPermission: Boolean) {
        if (!_uiState.value.audioEnabled) {
            if (!hasAudioPermission) {
                _toastMessage.tryEmit("يرجى منح صلاحية الميكروفون لتفعيل الصوت")
                return
            }
            _uiState.value = _uiState.value.copy(audioEnabled = true)
            if (_uiState.value.isStreaming) {
                startAudioStreamIfNeeded()
            }
        } else {
            _uiState.value = _uiState.value.copy(audioEnabled = false)
            audioEngine.stopMicCapture()
        }
    }

    fun toggleStreaming() {
        if (_uiState.value.isStreaming) {
            stopStreaming()
        } else {
            startStreaming()
        }
    }

    private fun startStreaming() {
        val (ip, port) = parseIpPort(_uiState.value.serverIpPort) ?: run {
            _toastMessage.tryEmit("يرجى إدخال عنوان IP ومنفذ صحيحين (مثال: 192.168.43.1:8080)")
            return
        }
        networkManager.stopNsdDiscovery()
        consecutiveFailures = 0
        _uiState.value = _uiState.value.copy(
            isStreaming = true,
            connectionStatus = CameraConnectionStatus.CONNECTING,
            framesSent = 0,
        )
        viewModelScope.launch(Dispatchers.IO) {
            val reachable = streamClient.checkServerStatus(ip, port)
            if (!_uiState.value.isStreaming) return@launch
            _uiState.value = _uiState.value.copy(
                connectionStatus = if (reachable) CameraConnectionStatus.CONNECTED else CameraConnectionStatus.RECONNECTING,
            )
            if (reachable) {
                startAudioStreamIfNeeded()
            }
        }
    }

    fun stopStreaming() {
        audioEngine.stopMicCapture()
        motionDetector.reset()
        pendingFlashSnapshotSave = false
        nextFrameHasFlashFlag = false
        _uiState.value = _uiState.value.copy(
            isStreaming = false,
            connectionStatus = CameraConnectionStatus.DISCONNECTED,
            dimModeEnabled = false,
            isSmartFlashCapturing = false,
            torchEnabled = false,
            personDetectedOnNode = false,
            objectDetectedOnNode = false,
        )
    }

    private fun startAudioStreamIfNeeded() {
        if (!_uiState.value.audioEnabled || !_uiState.value.isStreaming) return
        audioEngine.startMicCapture { pcm ->
            val st = _uiState.value
            if (!st.isStreaming || !st.audioEnabled) return@startMicCapture
            val parsed = parseIpPort(st.serverIpPort) ?: return@startMicCapture
            streamClient.sendAudioChunk(parsed.first, parsed.second, st.selectedSlot, pcm)
        }
    }

    /**
     * Called on ImageAnalysis background executor.
     * Throttles to ~8-10 FPS for ultra-stable, low-latency local Wi-Fi streaming,
     * while periodically checking luminance + proximity for smart darkness flash capture.
     */
    fun onCameraFrameAvailable(imageProxy: ImageProxy) {
        val st = _uiState.value
        if (!st.isStreaming || st.qrScannerActive) {
            imageProxy.close()
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastFrameSentMs.get() < 110L || !sendingFrame.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        val parsed = parseIpPort(st.serverIpPort)
        if (parsed == null) {
            sendingFrame.set(false)
            imageProxy.close()
            return
        }

        try {
            val (nv21, yBytes) = imageProxyToNv21AndY(imageProxy)
            val luminance = FrameQualityAnalyzer.computeMeanLuminanceFromY(yBytes)
            val motionDetected = st.motionEnabled && motionDetector.analyzeLumaPlane(yBytes)
            val yuvImage = YuvImage(nv21, ImageFormat.NV21, imageProxy.width, imageProxy.height, null)
            val baos = ByteArrayOutputStream(32 * 1024)
            yuvImage.compressToJpeg(Rect(0, 0, imageProxy.width, imageProxy.height), 60, baos)
            val rawJpeg = baos.toByteArray()

            // Rotate JPEG upright if sensor reports rotation
            val rotation = imageProxy.imageInfo.rotationDegrees
            val jpegBytes = if (rotation != 0) rotateJpegBytes(rawJpeg, rotation, st.useFrontCamera) else rawJpeg
            imageProxy.close()

            lastFrameSentMs.set(now)

            val flashFlag = nextFrameHasFlashFlag
            nextFrameHasFlashFlag = false
            val saveFlashSnapshot = pendingFlashSnapshotSave
            pendingFlashSnapshotSave = false

            // Throttled on-node vision check for darkness + close target smart flash
            if (now - lastNodeVisionMs.get() >= AppConstants.VISION_ANALYSIS_INTERVAL_MS &&
                analyzingNodeFrame.compareAndSet(false, true)
            ) {
                lastNodeVisionMs.set(now)
                viewModelScope.launch(Dispatchers.Default) {
                    val decoded = runCatching {
                        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
                    }.getOrNull()
                    try {
                        if (decoded != null && !decoded.isRecycled) {
                            val detection = visionEngine.analyzeBitmap(decoded)
                            val isDark = luminance < AppConstants.DARKNESS_LUMINANCE_THRESHOLD
                            val targetClose = (detection.hasPerson || detection.hasObject) &&
                                detection.largestTargetRatio >= AppConstants.PROXIMITY_AREA_RATIO_THRESHOLD
                            val currentState = _uiState.value
                            _uiState.value = currentState.copy(
                                currentLuminance = luminance,
                                personDetectedOnNode = detection.hasPerson,
                                objectDetectedOnNode = detection.hasObject,
                            )

                            if (currentState.smartFlashEnabled &&
                                !currentState.useFrontCamera &&
                                !currentState.torchEnabled &&
                                !currentState.isSmartFlashCapturing &&
                                isDark &&
                                targetClose &&
                                (now - lastSmartFlashMs.get() >= AppConstants.SMART_FLASH_COOLDOWN_MS)
                            ) {
                                lastSmartFlashMs.set(now)
                                val clarityHint = FrameQualityAnalyzer.computeClarityScore(
                                    bitmap = decoded,
                                    slot = currentState.selectedSlot,
                                    largestTargetRatio = detection.largestTargetRatio,
                                    faceAnglePenalty = detection.faceAnglePenalty,
                                )
                                _smartFlashPulse.tryEmit(
                                    SmartFlashPulseRequest(
                                        requestId = now,
                                        slot = currentState.selectedSlot,
                                        cameraName = currentState.cameraName.ifBlank { "كاميرا ${currentState.selectedSlot}" },
                                        clarityHint = clarityHint,
                                        luminance = luminance,
                                    ),
                                )
                            }
                        }
                    } finally {
                        decoded?.let { if (!it.isRecycled) it.recycle() }
                        analyzingNodeFrame.set(false)
                    }
                }
            } else {
                // Keep UI luminance responsive even between ML Kit cycles
                _uiState.value = _uiState.value.copy(currentLuminance = luminance)
            }

            if (saveFlashSnapshot) {
                viewModelScope.launch(Dispatchers.IO) {
                    val bmp = runCatching {
                        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
                    }.getOrNull()
                    if (bmp != null && !bmp.isRecycled) {
                        val clarity = FrameQualityAnalyzer.computeClarityScore(
                            bitmap = bmp,
                            slot = st.selectedSlot,
                            largestTargetRatio = 0.2f,
                            faceAnglePenalty = 30f,
                        )
                        smartCaptureManager.evaluateAndCapture(
                            slot = st.selectedSlot,
                            cameraName = st.cameraName.ifBlank { "كاميرا ${st.selectedSlot}" },
                            bitmap = bmp,
                            clarityScore = clarity,
                            detectionType = if (st.personDetectedOnNode) "person_flash" else "object_flash",
                            flashUsed = true,
                        )
                        bmp.recycle()
                        _toastMessage.tryEmit("تم التقاط صورة سريعة بالفلاش الذكي ثم إطفاؤه فوراً")
                    }
                }
            }

            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val result = streamClient.sendVideoFrame(
                        ip = parsed.first,
                        port = parsed.second,
                        slot = st.selectedSlot,
                        cameraName = st.cameraName.ifBlank { "كاميرا ${st.selectedSlot}" },
                        jpegBytes = jpegBytes,
                        motionDetected = motionDetected,
                        audioEnabled = st.audioEnabled,
                        personDetected = st.personDetectedOnNode,
                        objectDetected = st.objectDetectedOnNode,
                        luminance = luminance.toInt().coerceIn(0, 255),
                        flashUsed = flashFlag,
                    )
                    when (result) {
                        SendResult.OK -> {
                            consecutiveFailures = 0
                            if (_uiState.value.connectionStatus != CameraConnectionStatus.CONNECTED && _uiState.value.isStreaming) {
                                startAudioStreamIfNeeded()
                            }
                            _uiState.value = _uiState.value.copy(
                                connectionStatus = CameraConnectionStatus.CONNECTED,
                                framesSent = _uiState.value.framesSent + 1,
                                motionTriggeredRecently = motionDetected,
                            )
                        }
                        SendResult.PREMIUM_REQUIRED -> {
                            audioEngine.stopMicCapture()
                            _uiState.value = _uiState.value.copy(
                                connectionStatus = CameraConnectionStatus.PREMIUM_BLOCKED,
                                isStreaming = false,
                                torchEnabled = false,
                            )
                            _toastMessage.tryEmit("القناة ${st.selectedSlot} تتطلب تفعيل نسخة بريميوم في شاشة المراقبة")
                        }
                        SendResult.FAILED -> {
                            consecutiveFailures++
                            if (consecutiveFailures >= 2 && _uiState.value.isStreaming) {
                                _uiState.value = _uiState.value.copy(
                                    connectionStatus = CameraConnectionStatus.RECONNECTING,
                                )
                            }
                        }
                    }
                } finally {
                    sendingFrame.set(false)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Frame convert error", e)
            runCatching { imageProxy.close() }
            sendingFrame.set(false)
        }
    }

    private fun imageProxyToNv21AndY(image: ImageProxy): Pair<ByteArray, ByteArray> {
        val width = image.width
        val height = image.height
        val ySize = width * height
        val uvSize = width * height / 2
        val nv21 = ByteArray(ySize + uvSize)
        val yOnly = ByteArray(ySize)

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride
        var pos = 0
        for (row in 0 until height) {
            val rowStart = row * yRowStride
            if (yPixStride == 1) {
                yBuf.position(rowStart)
                val toRead = width.coerceAtMost(yBuf.remaining())
                yBuf.get(nv21, pos, toRead)
                System.arraycopy(nv21, pos, yOnly, pos, toRead)
                pos += width
            } else {
                for (col in 0 until width) {
                    val idx = rowStart + col * yPixStride
                    val b = if (idx < yBuf.limit()) yBuf.get(idx) else 0
                    nv21[pos] = b
                    yOnly[pos] = b
                    pos++
                }
            }
        }

        val vBuf = vPlane.buffer
        val uBuf = uPlane.buffer
        val uvRowStride = vPlane.rowStride
        val uvPixStride = vPlane.pixelStride
        val halfH = height / 2
        val halfW = width / 2
        for (row in 0 until halfH) {
            for (col in 0 until halfW) {
                val offset = row * uvRowStride + col * uvPixStride
                val vByte = if (offset < vBuf.limit()) vBuf.get(offset) else 128.toByte()
                val uByte = if (offset < uBuf.limit()) uBuf.get(offset) else 128.toByte()
                if (pos + 1 < nv21.size) {
                    nv21[pos++] = vByte
                    nv21[pos++] = uByte
                }
            }
        }
        return nv21 to yOnly
    }

    private fun rotateJpegBytes(bytes: ByteArray, degrees: Int, mirror: Boolean): ByteArray {
        return runCatching {
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return bytes
            val matrix = Matrix().apply {
                postRotate(degrees.toFloat())
                if (mirror) postScale(-1f, 1f)
            }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
            val out = ByteArrayOutputStream(bytes.size)
            rotated.compress(Bitmap.CompressFormat.JPEG, 60, out)
            if (rotated !== bmp) rotated.recycle()
            bmp.recycle()
            out.toByteArray()
        }.getOrDefault(bytes)
    }

    private fun parseIpPort(raw: String): Pair<String, Int>? {
        val cleaned = raw.trim().removePrefix("http://").removePrefix("https://").substringBefore("/")
        val parts = cleaned.split(":")
        val ip = parts.getOrNull(0)?.trim().orEmpty()
        val port = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 8080
        if (ip.isBlank() || port !in 1..65535) return null
        return ip to port
    }

    override fun onCleared() {
        super.onCleared()
        stopStreaming()
        networkManager.stopNsdDiscovery()
    }

    companion object {
        private const val TAG = "CameraNodeViewModel"
    }
}
