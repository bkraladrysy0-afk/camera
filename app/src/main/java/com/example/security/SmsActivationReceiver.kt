package com.example.security

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.example.LocalMonitorApp

class SmsActivationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        try {
            val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
            if (messages.isNullOrEmpty()) return

            val sender = messages.firstOrNull()?.displayOriginatingAddress
                ?: messages.firstOrNull()?.originatingAddress
                ?: return

            val app = context.applicationContext as? LocalMonitorApp
            val licenseManager = app?.container?.licenseManager ?: PremiumLicenseManager(context.applicationContext)

            if (!licenseManager.isOfficialDeveloperSender(sender)) {
                // Strictly ignore SMS from any sender other than the official developer number
                return
            }

            val fullBody = buildString {
                for (msg in messages) {
                    append(msg.displayMessageBody ?: msg.messageBody ?: "")
                }
            }

            val result = licenseManager.tryActivateFromSms(sender, fullBody)
            Log.d(TAG, "Developer SMS processed: $result")
        } catch (e: Exception) {
            Log.e(TAG, "Error handling incoming SMS safely", e)
        }
    }

    companion object {
        private const val TAG = "SmsActivationReceiver"
    }
}
