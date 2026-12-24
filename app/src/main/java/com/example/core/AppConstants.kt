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

    const val AUDIO_SAMPLE_RATE = 16000
    const val STREAM_STALE_TIMEOUT_MS = 5500L
    const val MOTION_ALERT_HOLD_MS = 3500L
    const val QR_PAYLOAD_VERSION = 1
}
