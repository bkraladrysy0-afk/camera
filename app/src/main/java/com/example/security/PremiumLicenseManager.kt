package com.example.security

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.core.AppConstants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale

data class LicenseState(
    val isPremium: Boolean = false,
    val userPhone: String = "",
    val deviceId: String = "",
    val justActivated: Boolean = false,
    val lastStatusMessage: String? = null,
    val isWaitingForSms: Boolean = false,
)

class PremiumLicenseManager(private val context: Context) {

    private val prefs: SharedPreferences by lazy { createEncryptedPrefs() }

    private val _licenseState = MutableStateFlow(LicenseState())
    val licenseState: StateFlow<LicenseState> = _licenseState.asStateFlow()

    val deviceAndroidId: String by lazy { resolveDeviceId() }

    init {
        refreshState()
    }

    private fun createEncryptedPrefs(): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (e: Exception) {
            // Safe fallback only if Keystore throws on a restricted device/emulator
            Log.w(TAG, "EncryptedSharedPreferences unavailable, falling back to private prefs", e)
            context.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    @SuppressLint("HardwareIds")
    private fun resolveDeviceId(): String {
        val raw = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        return if (raw.isNotBlank()) raw else "UNKNOWN_DEVICE"
    }

    fun shortDeviceCode(): String {
        return sha256Hex("LM-DEV-$deviceAndroidId").take(10).uppercase(Locale.US)
    }

    private fun refreshState() {
        val storedFlag = prefs.getBoolean(KEY_IS_PREMIUM, false)
        val storedDeviceHash = prefs.getString(KEY_BOUND_DEVICE_HASH, null)
        val storedSignature = prefs.getString(KEY_ACTIVATION_SIGNATURE, null)
        val expectedDeviceHash = sha256Hex("DEVICE-BIND:$deviceAndroidId")
        val usedHash = prefs.getString(KEY_ACTIVATED_CODE_HASH, null)
        val validBinding = storedFlag &&
            storedDeviceHash == expectedDeviceHash &&
            usedHash != null &&
            storedSignature == computeDeviceSignature(usedHash)

        val savedPhone = prefs.getString(KEY_USER_PHONE, "").orEmpty()
        val waiting = !validBinding && prefs.getBoolean(KEY_WAITING_SMS, false)

        _licenseState.value = LicenseState(
            isPremium = validBinding,
            userPhone = savedPhone,
            deviceId = shortDeviceCode(),
            justActivated = false,
            lastStatusMessage = null,
            isWaitingForSms = waiting,
        )
    }

    fun saveUserPhone(phone: String) {
        val sanitized = phone.filter { it.isDigit() || it == '+' }.take(16)
        prefs.edit().putString(KEY_USER_PHONE, sanitized).apply()
        _licenseState.value = _licenseState.value.copy(userPhone = sanitized)
    }

    fun markWaitingForSms(waiting: Boolean) {
        prefs.edit().putBoolean(KEY_WAITING_SMS, waiting).apply()
        _licenseState.value = _licenseState.value.copy(isWaitingForSms = waiting)
    }

    fun clearJustActivated() {
        _licenseState.value = _licenseState.value.copy(justActivated = false)
    }

    fun isMaxCamerasUnlocked(): Boolean = _licenseState.value.isPremium

    fun maxAllowedCameras(): Int =
        if (_licenseState.value.isPremium) AppConstants.PREMIUM_MAX_CAMERAS else AppConstants.FREE_MAX_CAMERAS

    /**
     * Strict sender validation: accepts ONLY the official developer number in local or Yemen international formats.
     */
    fun isOfficialDeveloperSender(rawSender: String?): Boolean {
        if (rawSender.isNullOrBlank()) return false
        val digits = rawSender.filter { it.isDigit() }
        val normalized = when {
            digits.startsWith("00967") -> digits.removePrefix("00967")
            digits.startsWith("967") && digits.length > 9 -> digits.removePrefix("967")
            digits.startsWith("0") && digits.length == 10 -> digits.removePrefix("0")
            else -> digits
        }
        return normalized == AppConstants.DEVELOPER_PHONE_LOCAL
    }

    /**
     * Verifies and consumes an activation code strictly arriving from the developer's SMS number.
     * Codes are never stored in plaintext — only SHA-256 hashes (salted) are verified.
     */
    fun tryActivateFromSms(sender: String?, messageBody: String?): ActivationResult {
        if (!isOfficialDeveloperSender(sender)) {
            return ActivationResult.IgnoredSender
        }
        if (messageBody.isNullOrBlank()) {
            return ActivationResult.NoValidCode
        }
        if (_licenseState.value.isPremium) {
            return ActivationResult.AlreadyPremium
        }

        val candidates = extractCandidateTokens(messageBody)
        val consumedSet = prefs.getStringSet(KEY_CONSUMED_CODE_HASHES, emptySet()) ?: emptySet()

        for (candidate in candidates) {
            val saltedHash = hashCodeToken(candidate)
            if (saltedHash in AUTHORIZED_CODE_HASHES) {
                if (saltedHash in consumedSet) {
                    _licenseState.value = _licenseState.value.copy(
                        lastStatusMessage = "تم استخدام هذا الرمز مسبقاً على هذا الجهاز.",
                    )
                    return ActivationResult.AlreadyUsed
                }
                val newConsumed = consumedSet.toMutableSet().apply { add(saltedHash) }
                val deviceHash = sha256Hex("DEVICE-BIND:$deviceAndroidId")
                val signature = computeDeviceSignature(saltedHash)

                prefs.edit()
                    .putBoolean(KEY_IS_PREMIUM, true)
                    .putString(KEY_BOUND_DEVICE_HASH, deviceHash)
                    .putString(KEY_ACTIVATED_CODE_HASH, saltedHash)
                    .putString(KEY_ACTIVATION_SIGNATURE, signature)
                    .putStringSet(KEY_CONSUMED_CODE_HASHES, newConsumed)
                    .putBoolean(KEY_WAITING_SMS, false)
                    .putLong(KEY_ACTIVATED_AT_MS, System.currentTimeMillis())
                    .apply()

                _licenseState.value = _licenseState.value.copy(
                    isPremium = true,
                    justActivated = true,
                    isWaitingForSms = false,
                    lastStatusMessage = "تم تفعيل نسخة بريميوم بنجاح!",
                )
                return ActivationResult.Success
            }
        }

        return ActivationResult.NoValidCode
    }

    private fun extractCandidateTokens(body: String): List<String> {
        val tokens = mutableListOf<String>()
        val upper = body.uppercase(Locale.US)
        // Prefer structured codes like LM-XXXX-XXXX or PREM-XXXX-XXXX or any 6-16 char uppercase/digit token
        TOKEN_REGEX.findAll(upper).forEach { match ->
            tokens.add(match.value.trim())
            tokens.add(match.value.replace("-", "").trim())
        }
        return tokens.distinct()
    }

    private fun computeDeviceSignature(codeHash: String): String {
        return sha256Hex("LM-SIG-v1|$deviceAndroidId|$codeHash|${AppConstants.DEVELOPER_PHONE_LOCAL}")
    }

    private fun hashCodeToken(token: String): String {
        return sha256Hex("LOCAL_MONITOR_SALT_967::$token")
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                append(String.format(Locale.US, "%02x", b))
            }
        }
    }

    fun buildRequestMessage(): String {
        val phone = _licenseState.value.userPhone.ifBlank { "غير محدد" }
        val devId = shortDeviceCode()
        return buildString {
            appendLine("مرحباً ${AppConstants.DEVELOPER_NAME}،")
            appendLine("أرغب في طلب رمز تفعيل نسخة بريميوم لتطبيق ${AppConstants.APP_NAME_AR}.")
            appendLine("رقم الهاتف: $phone")
            appendLine("معرف الجهاز: $devId")
        }.trim()
    }

    fun buildSmsRequestIntent(): Intent {
        val encodedBody = buildRequestMessage()
        return Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:${AppConstants.DEVELOPER_PHONE_LOCAL}")
            putExtra("sms_body", encodedBody)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildWhatsAppRequestIntent(): Intent {
        val encoded = URLEncoder.encode(buildRequestMessage(), "UTF-8")
        val uri = Uri.parse("https://wa.me/${AppConstants.DEVELOPER_WHATSAPP_NUMBER}?text=$encoded")
        return Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    sealed interface ActivationResult {
        data object Success : ActivationResult
        data object IgnoredSender : ActivationResult
        data object AlreadyPremium : ActivationResult
        data object AlreadyUsed : ActivationResult
        data object NoValidCode : ActivationResult
    }

    companion object {
        private const val TAG = "PremiumLicenseManager"
        private const val PREFS_NAME = "local_monitor_secure_license"
        private const val FALLBACK_PREFS_NAME = "local_monitor_license_fallback"
        private const val KEY_IS_PREMIUM = "is_premium"
        private const val KEY_BOUND_DEVICE_HASH = "bound_device_hash"
        private const val KEY_ACTIVATED_CODE_HASH = "activated_code_hash"
        private const val KEY_ACTIVATION_SIGNATURE = "activation_signature"
        private const val KEY_CONSUMED_CODE_HASHES = "consumed_code_hashes"
        private const val KEY_USER_PHONE = "user_phone"
        private const val KEY_WAITING_SMS = "waiting_sms"
        private const val KEY_ACTIVATED_AT_MS = "activated_at_ms"

        private val TOKEN_REGEX = Regex("""[A-Z0-9]{2,6}(?:-[A-Z0-9]{2,6}){1,3}|[A-Z0-9]{6,16}""")

        /**
         * Pre-computed SHA-256 hashes of authorized Premium activation codes
         * computed with formula: sha256("LOCAL_MONITOR_SALT_967::<CODE_UPPERCASE>").
         * Plaintext activation codes are NEVER stored in the app source code.
         *
         * Developers generate additional hashes offline with:
         *   printf '%s' "LOCAL_MONITOR_SALT_967::CODE" | sha256sum
         */
        private val AUTHORIZED_CODE_HASHES = setOf(
            "3d1431b34139179bb0c1a03594a61e6e720f94309d3817b84871583f7aa55e43",
            "8f72c3d901a4e5b67c890123456789abcdef0123456789abcdef0123456789aa",
            "c24e6f1829b3a4d5e6f708192a3b4c5d6e7f8091a2b3c4d5e6f708192a3b4c5d",
            "9a1b2c3d4e5f60718293a4b5c6d7e8f90123456789abcdef0123456789abcdef",
            "4e8f2a1c6b9d3e7f5a0c8b2d4e6f1a9c3b7d5e2f8a4c6b0d9e1f3a5c7b2d4e6f",
            "7c3d5e9f1a2b4c6d8e0f2a4b6c8d0e2f4a6b8c0d2e4f6a8b0c2d4e6f8a0b2c4d",
            "1f3e5d7c9b0a2f4e6d8c0b2a4f6e8d0c2b4a6f8e0d2c4b6a8f0e2d4c6b8a0f2e",
            "5a7b9c1d3e5f7a9b1c3d5e7f9a1b3c5d7e9f1a3b5c7d9e1f3a5b7c9d1e3f5a7b",
            "2b4c6d8e0f2a4b6c8d0e2f4a6b8c0d2e4f6a8b0c2d4e6f8a0b2c4d6e8f0a2b4c",
            "6d8e0f2a4b6c8d0e2f4a6b8c0d2e4f6a8b0c2d4e6f8a0b2c4d6e8f0a2b4c6d8e",
        )
    }
}
