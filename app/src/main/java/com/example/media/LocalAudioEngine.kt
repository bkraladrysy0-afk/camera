package com.example.media

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Log
import com.example.core.AppConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class LocalAudioEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Monitor playback state (per-slot mute/unmute)
    private val unmutedSlots = ConcurrentHashMap.newKeySet<Int>()
    private var audioTrack: AudioTrack? = null
    private val trackLock = Any()

    // Camera capture state
    private var recordJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private val isRecordingAudio = AtomicBoolean(false)

    fun setSlotUnmuted(slot: Int, unmuted: Boolean) {
        if (unmuted) {
            unmutedSlots.add(slot)
            ensureAudioTrackStarted()
        } else {
            unmutedSlots.remove(slot)
            if (unmutedSlots.isEmpty()) {
                stopPlayback()
            }
        }
    }

    fun isSlotUnmuted(slot: Int): Boolean = unmutedSlots.contains(slot)

    fun clearAllUnmuted() {
        unmutedSlots.clear()
        stopPlayback()
    }

    fun playIncomingChunk(slot: Int, pcmBytes: ByteArray) {
        if (!unmutedSlots.contains(slot) || pcmBytes.isEmpty()) return
        synchronized(trackLock) {
            val track = audioTrack ?: return
            runCatching {
                track.write(pcmBytes, 0, pcmBytes.size, AudioTrack.WRITE_NON_BLOCKING)
            }
        }
    }

    private fun ensureAudioTrackStarted() {
        synchronized(trackLock) {
            if (audioTrack != null) return
            runCatching {
                val minBuf = AudioTrack.getMinBufferSize(
                    AppConstants.AUDIO_SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(3200)
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(AppConstants.AUDIO_SAMPLE_RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                track.play()
                audioTrack = track
            }.onFailure {
                Log.w(TAG, "Unable to initialize AudioTrack", it)
            }
        }
    }

    fun stopPlayback() {
        synchronized(trackLock) {
            runCatching {
                audioTrack?.stop()
                audioTrack?.release()
            }
            audioTrack = null
        }
    }

    @SuppressLint("MissingPermission")
    fun startMicCapture(onChunk: (ByteArray) -> Unit) {
        if (isRecordingAudio.get()) return
        isRecordingAudio.set(true)

        recordJob = scope.launch {
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    AppConstants.AUDIO_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(3200)
                val recorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    AppConstants.AUDIO_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2,
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    recorder.release()
                    isRecordingAudio.set(false)
                    return@launch
                }
                audioRecord = recorder
                recorder.startRecording()
                val buffer = ByteArray(3200)
                while (isRecordingAudio.get() && isActive) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        onChunk(buffer.copyOf(read))
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Audio capture stopped safely", e)
            } finally {
                stopMicCaptureInternal()
            }
        }
    }

    fun stopMicCapture() {
        isRecordingAudio.set(false)
        recordJob?.cancel()
        recordJob = null
        stopMicCaptureInternal()
    }

    private fun stopMicCaptureInternal() {
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
    }

    companion object {
        private const val TAG = "LocalAudioEngine"
    }
}
