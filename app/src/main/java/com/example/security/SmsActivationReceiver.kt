package com.example.security

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsMessage
import android.util.Log
import com.example.LocalMonitorApp

/**
 * Handles incoming SMS broadcasts reliably across Android 7 through Android 16 (API 24..37).
 * Uses Telephony.Sms.Intents.getMessagesFromIntent with PDU fallback for OEM compatibility,
 * normalizes sender to last 9 digits, verifies BKR-XXXX-XXXX SHA-256 against GeneratedHashes,
 * and logs compact diagnostics inside PremiumLicenseManager.
 */
class SmsActivationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        try {
            val messages = extractSmsMessages(intent)
            if (messages.isEmpty()) return

            val sender = messages.firstOrNull()?.displayOriginatingAddress
                ?: messages.firstOrNull()?.originatingAddress
                ?: ""

            val fullBody = buildString {
                for (msg in messages) {
                    append(msg.displayMessageBody ?: msg.messageBody ?: "")
                }
            }

            val app = context.applicationContext as? LocalMonitorApp
            val licenseManager = app?.container?.licenseManager
                ?: PremiumLicenseManager(context.applicationContext)

            // Let PremiumLicenseManager handle flexible last-9-digits matching,
            // BKR-XXXX-XXXX extraction, SHA-256 check, single-use guard, and diagnostics.
            val result = licenseManager.tryActivateFromSms(sender, fullBody)
            Log.d(TAG, "SMS processed -> sender=${licenseManager.normalizeSenderLast9(sender)}, result=$result")
        } catch (e: Exception) {
            Log.e(TAG, "Error handling incoming SMS safely", e)
        }
    }

    private fun extractSmsMessages(intent: Intent): List<SmsMessage> {
        val fromTelephony = runCatching {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)?.toList().orEmpty()
        }.getOrDefault(emptyList())
        if (fromTelephony.isNotEmpty()) return fromTelephony

        // Fallback PDU decoding for specific OEM ROMs on Android 12–16
        return runCatching {
            @Suppress("DEPRECATION")
            val pdus = intent.extras?.get("pdus") as? Array<*> ?: return emptyList()
            val format = intent.getStringExtra("format")
            pdus.mapNotNull { rawPdu ->
                val bytes = rawPdu as? ByteArray ?: return@mapNotNull null
                if (format != null) {
                    SmsMessage.createFromPdu(bytes, format)
                } else {
                    @Suppress("DEPRECATION")
                    SmsMessage.createFromPdu(bytes)
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val TAG = "SmsActivationReceiver"
    }
}
