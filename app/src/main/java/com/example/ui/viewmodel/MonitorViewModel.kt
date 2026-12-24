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
    val showConnectionPanel: Boolean = true,
)

class MonitorViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as LocalMonitorApp).container
    private val server = container.streamServer
    private val networkManager = container.networkManager
    private val audioEngine = container.audioEngine
    private val mediaManager = container.mediaCaptureManager
    private val licenseManager = container.licenseManager

    val licenseState: StateFlow<LicenseState> = licenseManager.licenseState

    private val _uiState = MutableStateFlow(MonitorUiState())
    val uiState: StateFlow<MonitorUiState> = _uiState.asStateFlow()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 12)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    private val slotRecorders = mutableMapOf<Int, Mp4FrameRecorder>()
    private val slotRecordJobs = mutableMapOf<Int, Job>()
    private var gridRecorder: Mp4FrameRecorder? = null
    private var gridRecordJob: Job? = null
    private var lastQrSignature: String = ""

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
        slotRecorders.keys.toList().forEach { stopSlotRecording(it) }
        if (gridRecorder != null) stopGridRecording()
        audioEngine.clearAllUnmuted()
        networkManager.unregisterNsdService()
        networkManager.stopLocalHotspot()
        server.stop()
    }
}
