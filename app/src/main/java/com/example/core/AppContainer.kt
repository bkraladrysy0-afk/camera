package com.example.core

import android.content.Context
import com.example.media.LocalAudioEngine
import com.example.media.MediaCaptureManager
import com.example.media.SmartAlarmPlayer
import com.example.media.SmartCaptureManager
import com.example.media.VisionDetectorEngine
import com.example.network.LocalNetworkManager
import com.example.network.LocalStreamClient
import com.example.network.LocalStreamServer
import com.example.security.PremiumLicenseManager

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val licenseManager = PremiumLicenseManager(appContext)
    val networkManager = LocalNetworkManager(appContext)
    val audioEngine = LocalAudioEngine()
    val mediaCaptureManager = MediaCaptureManager(appContext)
    val smartAlarmPlayer = SmartAlarmPlayer(appContext)
    val smartCaptureManager = SmartCaptureManager(appContext)
    val visionDetectorEngine = VisionDetectorEngine()
    val streamClient = LocalStreamClient()
    val streamServer = LocalStreamServer(
        maxAllowedSlotsProvider = { licenseManager.maxAllowedCameras() },
        onAudioChunk = { slot, pcm -> audioEngine.playIncomingChunk(slot, pcm) },
    )
}
