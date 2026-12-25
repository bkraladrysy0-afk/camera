package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.LocalMonitorApp
import com.example.core.AppConstants
import com.example.media.FrameQualityAnalyzer
import com.example.media.Mp4FrameRecorder
import com.example.network.CameraSlotState
import com.example.network.ConnectionQrPayload
import com.example.network.HotspotInfo
import com.example.network.MotionEvent
import com.example.network.QrCodeGenerator
import com.example.security.LicenseState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

data class DetectionAlertBanner(
    val slot: Int,
    val cameraName: String,
    val message: String,
    val isPerson: Boolean,
    val timestampMs: Long,
)

data class MonitorUiState(
    val isServerRunning: Boolean = false,
    val boundPort: Int = 8080,
    val hotspotInfo: HotspotInfo = HotspotInfo(),
    val qrBitmap: Bitmap? = null,
    val slots: List<CameraSlotState> = (1..4).map { CameraSlotState(slot = it) },
    val recordingSlots: Set<Int> = emptySet(),
    val isRecordingGrid: Boolean = false,
    val unmutedSlots: Set<Int> = emptySet(),
    val fullscreenSlot: Int? = null,
    val lastMotionBanner: MotionEvent? = null,
    val lastDetectionBanner: DetectionAlertBanner? = null,
    val showConnectionPanel: Boolean = true,
    // Smart Alarm & Smart Limited Capture states
    val smartAlarmEnabled: Boolean = true,
    val isAlarmPlaying: Boolean = false,
    val alarmAssetMissing: Boolean = false,
    val smartCaptureEnabled: Boolean = true,
    val smartCaptureTotalCount: Int = 0,
    val lastSmartCaptureSummary: String? = null,
)

class MonitorViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as LocalMonitorApp).container
    private val server = container.streamServer
    private val networkManager = container.networkManager
    private val audioEngine = container.audioEngine
    private val mediaManager = container.mediaCaptureManager
    private val licenseManager = container.licenseManager
    private val smartAlarmPlayer = container.smartAlarmPlayer
    private val smartCaptureManager = container.smartCaptureManager
    private val visionEngine = container.visionDetectorEngine

    val licenseState: StateFlow<LicenseState> = licenseManager.licenseState

    private val _uiState = MutableStateFlow(MonitorUiState())
    val uiState: StateFlow<MonitorUiState> = _uiState.asStateFlow()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 12)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    private val slotRecorders = mutableMapOf<Int, Mp4FrameRecorder>()
    private val slotRecordJobs = mutableMapOf<Int, Job>()
    private var gridRecorder: Mp4FrameRecorder? = null
    private var gridRecordJob: Job? = null
    private var visionAnalysisJob: Job? = null
    private var lastQrSignature: String = ""
    private val lastAnalyzedFrameTs = mutableMapOf<Int, Long>()

    init {
        viewModelScope.launch {
            server.slots.collect { slots ->
                _uiState.value = _uiState.value.copy(slots = slots)
            }
        }
        viewModelScope.launch {
            server.isRunning.collect { running ->
                _uiState.value = _uiState.value.copy(isServerRunning = running)
            }
        }
        viewModelScope.launch {
            server.boundPort.collect { port ->
                _uiState.value = _uiState.value.copy(boundPort = port)
                updateQrCode(_uiState.value.hotspotInfo.copy(port = port))
            }
        }
        viewModelScope.launch {
            networkManager.hotspotInfo.collect { info ->
                _uiState.value = _uiState.value.copy(hotspotInfo = info)
                updateQrCode(info)
            }
        }
        viewModelScope.launch {
            server.motionEvents.collect { event ->
                _uiState.value = _uiState.value.copy(lastMotionBanner = event)
                triggerMotionFeedback()
                delay(3500L)
                if (_uiState.value.lastMotionBanner?.timestampMs == event.timestampMs) {
                    _uiState.value = _uiState.value.copy(lastMotionBanner = null)
                }
            }
        }
        viewModelScope.launch {
            smartAlarmPlayer.isPlaying.collect { playing ->
                _uiState.value = _uiState.value.copy(isAlarmPlaying = playing)
            }
        }
        viewModelScope.launch {
            smartAlarmPlayer.missingAssetWarning.collect { missing ->
                _uiState.value = _uiState.value.copy(alarmAssetMissing = missing)
            }
        }
        startVisionAnalysisLoop()
    }

    private fun startVisionAnalysisLoop() {
        visionAnalysisJob?.cancel()
        visionAnalysisJob = viewModelScope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(AppConstants.VISION_ANALYSIS_INTERVAL_MS)
                val maxAllowed = licenseManager.maxAllowedCameras()
                val activeSlots = _uiState.value.slots.filter {
                    it.isConnected && it.slot <= maxAllowed && it.frame != null && !it.frame.isRecycled
                }

                for (slotState in activeSlots) {
                    val lastTs = lastAnalyzedFrameTs[slotState.slot] ?: 0L
                    if (slotState.lastFrameTimestampMs == lastTs) continue
                    val sourceFrame = slotState.frame ?: continue
                    val frameCopy = runCatching {
                        sourceFrame.copy(Bitmap.Config.ARGB_8888, false)
                    }.getOrNull() ?: continue
                    lastAnalyzedFrameTs[slotState.slot] = slotState.lastFrameTimestampMs

                    try {
                        val detection = visionEngine.analyzeBitmap(frameCopy)
                        val personDetected = detection.hasPerson || slotState.personDetected
                        val objectDetected = detection.hasObject || slotState.objectDetected

                        var clarityScore: Float? = null
                        var captureIncrement = 0

                        if (personDetected) {
                            clarityScore = FrameQualityAnalyzer.computeClarityScore(
                                bitmap = frameCopy,
                                slot = slotState.slot,
                                largestTargetRatio = detection.largestTargetRatio.coerceAtLeast(0.05f),
                                faceAnglePenalty = detection.faceAnglePenalty,
                            )

                            if (_uiState.value.smartCaptureEnabled) {
                                val record = smartCaptureManager.evaluateAndCapture(
                                    slot = slotState.slot,
                                    cameraName = slotState.cameraName,
                                    bitmap = frameCopy,
                                    clarityScore = clarityScore,
                                    detectionType = "person",
                                    flashUsed = slotState.flashUsed,
                                )
                                if (record != null) {
                                    captureIncrement = 1
                                    val summary = "قناة ${record.slot} • لقطة ${record.captureIndex}/${record.maxPerEvent} • وضوح ${String.format(Locale.US, "%.0f%%", record.clarityScore)}"
                                    _uiState.value = _uiState.value.copy(
                                        smartCaptureTotalCount = _uiState.value.smartCaptureTotalCount + 1,
                                        lastSmartCaptureSummary = summary,
                                    )
                                    _toastMessage.tryEmit("التقاط ذكي ($summary)")
                                }
                            }
                        }

                        server.updateSlotDetectionMetadata(
                            slot = slotState.slot,
                            personDetected = detection.hasPerson,
                            objectDetected = detection.hasObject,
                            clarityScore = clarityScore,
                            smartCaptureDelta = captureIncrement,
                        )

                        if (personDetected || objectDetected) {
                            val now = System.currentTimeMillis()
                            val alertLabel = if (personDetected) {
                                "تم رصد شخص في ${slotState.cameraName} (قناة ${slotState.slot})"
                            } else {
                                "تم رصد جسم في ${slotState.cameraName} (قناة ${slotState.slot})"
                            }
                            val banner = DetectionAlertBanner(
                                slot = slotState.slot,
                                cameraName = slotState.cameraName,
                                message = alertLabel,
                                isPerson = personDetected,
                                timestampMs = now,
                            )
                            _uiState.value = _uiState.value.copy(lastDetectionBanner = banner)
                            if (_uiState.value.smartAlarmEnabled) {
                                smartAlarmPlayer.triggerIfAllowed()
                            }
                            viewModelScope.launch {
                                delay(AppConstants.DETECTION_BANNER_HOLD_MS)
                                if (_uiState.value.lastDetectionBanner?.timestampMs == now) {
                                    _uiState.value = _uiState.value.copy(lastDetectionBanner = null)
                                }
                            }
                        }
                    } finally {
                        frameCopy.recycle()
                    }
                }
            }
        }
    }

    fun stopAlarm() {
        smartAlarmPlayer.stop()
        _toastMessage.tryEmit("تم إيقاف صوت الإنذار")
    }

    fun toggleSmartAlarmEnabled() {
        val next = !_uiState.value.smartAlarmEnabled
        _uiState.value = _uiState.value.copy(smartAlarmEnabled = next)
        if (!next) {
            smartAlarmPlayer.stop()
        }
        _toastMessage.tryEmit(if (next) "تم تفعيل الإنذار الصوتي الذكي" else "تم كتم الإنذار الصوتي الذكي")
    }

    fun toggleSmartCaptureEnabled() {
        val next = !_uiState.value.smartCaptureEnabled
        _uiState.value = _uiState.value.copy(smartCaptureEnabled = next)
        _toastMessage.tryEmit(if (next) "تم تفعيل الالتقاط الذكي (1-2 لقطة)" else "تم إيقاف الالتقاط الذكي")
    }

    fun startMonitorHub(hasHotspotPermission: Boolean) {
        val port = server.start()
        networkManager.registerNsdService(port)
        if (hasHotspotPermission) {
            networkManager.startLocalHotspot(port)
        } else {
            networkManager.refreshLocalIp(port)
        }
    }

    fun retryHotspot() {
        val port = _uiState.value.boundPort
        networkManager.startLocalHotspot(port)
    }

    fun refreshNetworkInfo() {
        networkManager.refreshLocalIp(_uiState.value.boundPort)
    }

    fun toggleConnectionPanel() {
        _uiState.value = _uiState.value.copy(showConnectionPanel = !_uiState.value.showConnectionPanel)
    }

    fun openFullscreen(slot: Int) {
        _uiState.value = _uiState.value.copy(fullscreenSlot = slot)
    }

    fun closeFullscreen() {
        _uiState.value = _uiState.value.copy(fullscreenSlot = null)
    }

    fun toggleSlotAudio(slot: Int) {
        val current = _uiState.value.unmutedSlots.toMutableSet()
        val nowUnmuted = if (current.contains(slot)) {
            current.remove(slot)
            false
        } else {
            current.add(slot)
            true
        }
        audioEngine.setSlotUnmuted(slot, nowUnmuted)
        _uiState.value = _uiState.value.copy(unmutedSlots = current)
    }

    fun takeSlotSnapshot(slot: Int) {
        val bmp = _uiState.value.slots.getOrNull(slot - 1)?.frame
        if (bmp == null || bmp.isRecycled) {
            _toastMessage.tryEmit("لا توجد صورة متاحة لهذه الكاميرا حالياً")
            return
        }
        val copy = bmp.copy(Bitmap.Config.ARGB_8888, false)
        viewModelScope.launch {
            val result = mediaManager.saveBitmapToGallery(copy, "CAM$slot")
            _toastMessage.tryEmit(result.message)
        }
    }

    fun takeGridSnapshot() {
        val snapshot = _uiState.value.slots
        val maxAllowed = licenseManager.maxAllowedCameras()
        viewModelScope.launch(Dispatchers.IO) {
            val composite = mediaManager.composeGridBitmap(snapshot, maxAllowed)
            val result = mediaManager.saveBitmapToGallery(composite, "GRID4")
            _toastMessage.tryEmit(result.message)
        }
    }

    fun toggleSlotRecording(slot: Int) {
        if (slotRecorders.containsKey(slot)) {
            stopSlotRecording(slot)
        } else {
            startSlotRecording(slot)
        }
    }

    private fun startSlotRecording(slot: Int) {
        val state = _uiState.value.slots.getOrNull(slot - 1)
        val bmp = state?.frame
        if (bmp == null || !state.isConnected) {
            _toastMessage.tryEmit("لا يمكن التسجيل قبل اتصال الكاميرا $slot")
            return
        }
        val recorder = mediaManager.startVideoRecorder("CAM$slot", bmp.width, bmp.height)
        if (recorder == null) {
            _toastMessage.tryEmit("تعذر بدء تسجيل الفيديو على هذا الجهاز")
            return
        }
        slotRecorders[slot] = recorder
        _uiState.value = _uiState.value.copy(recordingSlots = _uiState.value.recordingSlots + slot)
        _toastMessage.tryEmit("بدأ تسجيل فيديو الكاميرا $slot")

        slotRecordJobs[slot] = viewModelScope.launch(Dispatchers.IO) {
            while (isActive && slotRecorders.containsKey(slot)) {
                val latest = _uiState.value.slots.getOrNull(slot - 1)?.frame
                if (latest != null && !latest.isRecycled) {
                    recorder.writeFrame(latest)
                }
                delay(100L) // ~10 FPS
            }
        }
    }

    private fun stopSlotRecording(slot: Int) {
        slotRecordJobs.remove(slot)?.cancel()
        val recorder = slotRecorders.remove(slot)
        _uiState.value = _uiState.value.copy(recordingSlots = _uiState.value.recordingSlots - slot)
        if (recorder != null) {
            viewModelScope.launch(Dispatchers.IO) {
                val result = recorder.stopAndSaveToGallery()
                _toastMessage.tryEmit(result.message)
            }
        }
    }

    fun toggleGridRecording() {
        if (_uiState.value.isRecordingGrid) {
            stopGridRecording()
        } else {
            startGridRecording()
        }
    }

    private fun startGridRecording() {
        val recorder = mediaManager.startVideoRecorder("GRID4", 1280, 720)
        if (recorder == null) {
            _toastMessage.tryEmit("تعذر بدء تسجيل الشبكة الكاملة")
            return
        }
        gridRecorder = recorder
        _uiState.value = _uiState.value.copy(isRecordingGrid = true)
        _toastMessage.tryEmit("بدأ تسجيل الشاشة الكاملة (4 كاميرات)")

        gridRecordJob = viewModelScope.launch(Dispatchers.IO) {
            while (isActive && gridRecorder != null) {
                val composite = mediaManager.composeGridBitmap(
                    _uiState.value.slots,
                    licenseManager.maxAllowedCameras(),
                )
                recorder.writeFrame(composite)
                delay(120L)
            }
        }
    }

    private fun stopGridRecording() {
        gridRecordJob?.cancel()
        gridRecordJob = null
        val recorder = gridRecorder
        gridRecorder = null
        _uiState.value = _uiState.value.copy(isRecordingGrid = false)
        if (recorder != null) {
            viewModelScope.launch(Dispatchers.IO) {
                val result = recorder.stopAndSaveToGallery()
                _toastMessage.tryEmit(result.message)
            }
        }
    }

    private fun updateQrCode(info: HotspotInfo) {
        val ip = info.localIp.ifBlank { "192.168.43.1" }
        val payload = ConnectionQrPayload(
            ssid = info.ssid,
            password = info.password,
            ip = ip,
            port = info.port,
        )
        val json = QrCodeGenerator.encodePayloadJson(payload)
        if (json == lastQrSignature && _uiState.value.qrBitmap != null) return
        lastQrSignature = json
        viewModelScope.launch(Dispatchers.Default) {
            val bmp = QrCodeGenerator.generateQrBitmap(json, 420)
            _uiState.value = _uiState.value.copy(qrBitmap = bmp)
        }
    }

    private fun triggerMotionFeedback() {
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 220)
            viewModelScope.launch {
                delay(300L)
                runCatching { tone.release() }
            }
        }
        runCatching {
            val app = getApplication<Application>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val mgr = app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                mgr?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(180L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val vibrator = app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createOneShot(180L, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(180L)
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        visionAnalysisJob?.cancel()
        smartAlarmPlayer.stop()
        FrameQualityAnalyzer.clearAll()
        slotRecorders.keys.toList().forEach { stopSlotRecording(it) }
        if (gridRecorder != null) stopGridRecording()
        audioEngine.clearAllUnmuted()
        networkManager.unregisterNsdService()
        networkManager.stopLocalHotspot()
        server.stop()
    }
}
