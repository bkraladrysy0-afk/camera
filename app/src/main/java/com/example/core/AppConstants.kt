package com.example.core

object AppConstants {
    const val APP_NAME_AR = "نظام المراقبة المحلي"
    const val DEVELOPER_NAME = "بكر الإدريسي"
    const val DEVELOPER_PHONE_LOCAL = "717183824"
    const val DEVELOPER_COUNTRY_CODE = "967"
    const val DEVELOPER_PHONE_INTL = "+967717183824"
    const val DEVELOPER_WHATSAPP_NUMBER = "967717183824"

    const val DEFAULT_SERVER_PORT = 8080
    val FALLBACK_PORTS = listOf(8080, 8081, 8082, 8083, 8084, 8085)

    const val FREE_MAX_CAMERAS = 2
    const val PREMIUM_MAX_CAMERAS = 4

    const val NSD_SERVICE_TYPE = "_localcam._tcp."
    const val NSD_SERVICE_NAME = "LocalMonitorHub"

    const val MEDIA_FOLDER_NAME = "LocalMonitor"
    const val SMART_CAPTURE_SUBFOLDER = "SmartCaptures"

    /**
     * Developer-supplied alarm audio resource name placed at:
     * app/src/main/res/raw/alarm_sound.mp3 (or .wav / .ogg)
     * Resolved safely at runtime via Resources.getIdentifier so builds succeed even before attaching the file.
     */
    const val ALARM_SOUND_RES_NAME = "alarm_sound"

    // Smart limited capture (strictly max 2 shots per detection burst + cooldown)
    const val MAX_SMART_CAPTURES_PER_EVENT = 2
    const val SMART_CAPTURE_BURST_WINDOW_MS = 12_000L
    const val SMART_CAPTURE_COOLDOWN_MS = 25_000L
    const val SMART_CAPTURE_IMPROVEMENT_DELTA = 8.0f

    // Vision & alarm thresholds
    const val VISION_ANALYSIS_INTERVAL_MS = 850L
    const val ALARM_COOLDOWN_MS = 6_000L
    const val DETECTION_BANNER_HOLD_MS = 4_500L

    // Smart flash in darkness + proximity thresholds
    const val DARKNESS_LUMINANCE_THRESHOLD = 55.0f // 0..255 Y-plane mean
    const val PROXIMITY_AREA_RATIO_THRESHOLD = 0.08f // >= 8% of frame area
    const val SMART_FLASH_STABILIZATION_MS = 260L
    const val SMART_FLASH_COOLDOWN_MS = 18_000L

    // Cryptographic SMS signature prefix/tag (never store raw activation codes here)
    const val LICENSE_INTEGRITY_VERSION = "LM-INTEGRITY-v3"

    const val AUDIO_SAMPLE_RATE = 16000
    const val STREAM_STALE_TIMEOUT_MS = 5500L
    const val MOTION_ALERT_HOLD_MS = 3500L
    const val QR_PAYLOAD_VERSION = 1
}
