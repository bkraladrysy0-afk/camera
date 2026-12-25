package com.example.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.util.Log
import com.example.core.AppConstants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Local alarm audio player bound dynamically to `res/raw/alarm_sound.*`
 * via [AppConstants.ALARM_SOUND_RES_NAME].
 *
 * Safeguards:
 * - Resolves raw resource dynamically so the app compiles even before the developer attaches the audio file.
 * - Prevents overlapping duplicate playback.
 * - Respects device alarm/ringer volume and silent mode.
 * - Supports instant stop() and clean MediaPlayer release.
 */
class SmartAlarmPlayer(private val context: Context) {

    private val lock = Any()
    private var mediaPlayer: MediaPlayer? = null
    private var lastTriggerMs: Long = 0L

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _missingAssetWarning = MutableStateFlow(false)
    val missingAssetWarning: StateFlow<Boolean> = _missingAssetWarning.asStateFlow()

    private val alarmResId: Int by lazy {
        val id = context.resources.getIdentifier(
            AppConstants.ALARM_SOUND_RES_NAME,
            "raw",
            context.packageName,
        )
        if (id == 0) {
            Log.w(
                TAG,
                "Alarm sound resource missing! Attach audio at app/src/main/res/raw/${AppConstants.ALARM_SOUND_RES_NAME}.mp3 (or .wav/.ogg).",
            )
            _missingAssetWarning.value = true
        }
        id
    }

    fun isSoundAssetAvailable(): Boolean = alarmResId != 0

    /**
     * Triggers local alarm playback when a person or object is detected.
     * Respects cooldown, prevents overlapping playback, and honors system alarm volume/silent state.
     */
    fun triggerIfAllowed(force: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            if (_isPlaying.value) {
                return false // Prevent duplicate overlapping playback
            }
            if (!force && (now - lastTriggerMs < AppConstants.ALARM_COOLDOWN_MS)) {
                return false
            }

            val resId = alarmResId
            if (resId == 0) {
                _missingAssetWarning.value = true
                Log.w(
                    TAG,
                    "Skipping alarm playback: res/raw/${AppConstants.ALARM_SOUND_RES_NAME}.* not found.",
                )
                lastTriggerMs = now
                return false
            }

            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager != null) {
                val alarmVol = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
                val ringerSilent = audioManager.ringerMode == AudioManager.RINGER_MODE_SILENT
                if (alarmVol <= 0 && ringerSilent) {
                    Log.i(TAG, "Alarm muted by device silent mode / zero alarm volume")
                    return false
                }
            }

            return runCatching {
                releaseLocked()
                val afd = context.resources.openRawResourceFd(resId)
                    ?: run {
                        Log.w(TAG, "Unable to open raw alarm sound file descriptor")
                        return false
                    }
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    isLooping = false
                    setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    afd.close()
                    setOnCompletionListener {
                        stop()
                    }
                    setOnErrorListener { _, what, extra ->
                        Log.e(TAG, "MediaPlayer alarm error what=$what extra=$extra")
                        stop()
                        true
                    }
                    prepare()
                    start()
                }
                mediaPlayer = player
                lastTriggerMs = now
                _isPlaying.value = true
                true
            }.onFailure { err ->
                Log.e(TAG, "Failed to start local alarm sound", err)
                releaseLocked()
                _isPlaying.value = false
            }.getOrDefault(false)
        }
    }

    /**
     * Immediately stops and releases the active alarm playback.
     */
    fun stop() {
        synchronized(lock) {
            releaseLocked()
            _isPlaying.value = false
        }
    }

    fun release() {
        stop()
    }

    private fun releaseLocked() {
        mediaPlayer?.let { mp ->
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.reset() }
            runCatching { mp.release() }
        }
        mediaPlayer = null
    }

    companion object {
        private const val TAG = "SmartAlarmPlayer"
    }
}
