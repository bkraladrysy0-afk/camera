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
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class ActivationDiagnostic(
    val hasCapturedSms: Boolean = false,
    val lastSource: String = "لا توجد محاولة بعد",
    val lastRawSender: String = "",
    val lastNormalizedSender: String = "",
    val senderMatched: Boolean? = null,
    val extractedCodePreview: String = "",
    val computedHashPrefix: String = "",
    val hashMatched: Boolean? = null,
    val resultSummary: String = "بانتظار رسالة SMS موثقة من رقم المطور الرسمي",
    val timestampMs: Long = 0L,
)

data class LicenseState(
    val isPremium: Boolean = false,
    val isPhoneRegistered: Boolean = false,
    val userPhone: String = "",
    val deviceId: String = "",
    val justActivated: Boolean = false,
    val lastStatusMessage: String? = null,
    val isWaitingForSms: Boolean = false,
    val tamperDetected: Boolean = false,
    val diagnostic: ActivationDiagnostic = ActivationDiagnostic(),
)

sealed interface PhoneRegistrationResult {
    data class Success(val normalizedPhone: String) : PhoneRegistrationResult
    data class Error(val message: String) : PhoneRegistrationResult
}

/**
 * Strict Developer-SMS-Only Premium License Manager.
 *
 * Security Safeguards:
 * 1. Zero open/manual code bypass pathway — activation occurs EXCLUSIVELY through
 *    an incoming SMS verified as originating from the official developer phone number.
 * 2. Requires cryptographic verification: code SHA-256 matched against GeneratedHashes.ALLOWED_SHA256
 *    (plus optional HMAC-SHA256 SMS signature verification when provided in format `BKR-XXXX-XXXX|<SIG>`).
 * 3. Startup & resume tamper verification: checks HMAC-SHA256 integrity seal binding
 *    (isPremium, deviceId, codeHash, activatedAtMs, developerSender) and immediately wipes
 *    the license and reverts to Free mode if ANY field is missing or altered.
 */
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

    /**
     * Reloads persisted license, phone registration, and diagnostic state immediately.
     * Performs strict HMAC-SHA256 integrity verification; if tampered with, immediately
     * reverts to Free mode and wipes invalid license fields.
     */
    fun refreshState() {
        val storedFlag = prefs.getBoolean(KEY_IS_PREMIUM, false)
        val storedDeviceHash = prefs.getString(KEY_BOUND_DEVICE_HASH, null)
        val storedCodeHash = prefs.getString(KEY_ACTIVATED_CODE_HASH, null)
        val storedSender = prefs.getString(KEY_ACTIVATED_SENDER, null)
        val storedActivatedAt = prefs.getLong(KEY_ACTIVATED_AT_MS, 0L)
        val storedSignature = prefs.getString(KEY_ACTIVATION_SIGNATURE, null)

        val expectedDeviceHash = sha256Hex("DEVICE-BIND:$deviceAndroidId")
        val senderValid = storedSender == AppConstants.DEVELOPER_PHONE_LOCAL
        val codeHashValid = storedCodeHash != null && storedCodeHash in GeneratedHashes.ALLOWED_SHA256
        val signatureValid = if (storedCodeHash != null && storedSender != null && storedActivatedAt > 0L && storedSignature != null) {
            constantTimeEquals(
                storedSignature,
                computeIntegrityHmac(storedCodeHash, storedActivatedAt, storedSender),
            )
        } else {
            false
        }

        val validBinding = storedFlag &&
            storedDeviceHash == expectedDeviceHash &&
            senderValid &&
            codeHashValid &&
            signatureValid

        var tamperFound = false
        if (storedFlag && !validBinding) {
            // Tamper detected: immediately revoke Premium and revert to Free mode
            Log.w(TAG, "License integrity verification failed — reverting to Free mode.")
            tamperFound = true
            wipeTamperedLicenseKeys()
            recordDiagnosticInternal(
                ActivationDiagnostic(
                    hasCapturedSms = prefs.getBoolean(KEY_DIAG_CAPTURED_SMS, false),
                    lastSource = "فحص النزاهة عند التشغيل",
                    lastRawSender = storedSender.orEmpty(),
                    lastNormalizedSender = storedSender.orEmpty(),
                    senderMatched = senderValid,
                    extractedCodePreview = "",
                    computedHashPrefix = storedCodeHash?.take(12).orEmpty(),
                    hashMatched = codeHashValid,
                    resultSummary = "تم اكتشاف تعديل غير مصرح به في بيانات التفعيل — تمت العودة للوضع المجاني فوراً.",
                    timestampMs = System.currentTimeMillis(),
                ),
            )
        }

        val savedPhone = prefs.getString(KEY_USER_PHONE, "").orEmpty()
        val phoneRegistered = prefs.getBoolean(KEY_PHONE_REGISTERED, false) && savedPhone.isNotBlank()
        val waiting = !validBinding && prefs.getBoolean(KEY_WAITING_SMS, false)
        val diagnostic = readDiagnostic()

        _licenseState.value = _licenseState.value.copy(
            isPremium = validBinding,
            isPhoneRegistered = phoneRegistered,
            userPhone = savedPhone,
            deviceId = shortDeviceCode(),
            isWaitingForSms = waiting,
            tamperDetected = tamperFound,
            diagnostic = diagnostic,
        )
    }

    private fun wipeTamperedLicenseKeys() {
        prefs.edit()
            .putBoolean(KEY_IS_PREMIUM, false)
            .remove(KEY_BOUND_DEVICE_HASH)
            .remove(KEY_ACTIVATED_CODE_HASH)
            .remove(KEY_ACTIVATED_SENDER)
            .remove(KEY_ACTIVATION_SIGNATURE)
            .remove(KEY_ACTIVATED_AT_MS)
            .apply()
    }

    /**
     * Converts Arabic/Indic (٠-٩) and Persian (۰-۹) digits to standard ASCII English digits (0-9).
     */
    fun normalizeDigitsToEnglish(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '\u0660'..'\u0669' -> sb.append((ch - '\u0660').toString())
                in '\u06F0'..'\u06F9' -> sb.append((ch - '\u06F0').toString())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Extracts canonical Yemen local 9-digit number (7xxxxxxxx) if valid, or null if invalid.
     */
    fun normalizeYemenPhoneOrNull(raw: String): String? {
        val ascii = normalizeDigitsToEnglish(raw)
        val digitsOnly = ascii.filter { it.isDigit() }
        val local = when {
            digitsOnly.startsWith("00967") -> digitsOnly.removePrefix("00967")
            digitsOnly.startsWith("967") && digitsOnly.length >= 12 -> digitsOnly.removePrefix("967")
            digitsOnly.startsWith("0") && digitsOnly.length == 10 -> digitsOnly.removePrefix("0")
            else -> digitsOnly
        }
        return if (local.length == 9 && local.startsWith("7")) local else null
    }

    /**
     * Validates and persists the mandatory user phone number during first-run onboarding.
     */
    fun registerUserPhone(rawInput: String): PhoneRegistrationResult {
        val normalized = normalizeYemenPhoneOrNull(rawInput)
            ?: return PhoneRegistrationResult.Error(
                "يرجى إدخال رقم يمني صحيح مكون من 9 أرقام يبدأ بـ 7 (مثال: 717183824 أو +967717183824)",
            )

        val formattedIntl = "+967$normalized"
        prefs.edit()
            .putString(KEY_USER_PHONE, normalized)
            .putBoolean(KEY_PHONE_REGISTERED, true)
            .apply()

        _licenseState.value = _licenseState.value.copy(
            userPhone = normalized,
            isPhoneRegistered = true,
            lastStatusMessage = "تم حفظ الرقم بنجاح: $formattedIntl",
        )
        return PhoneRegistrationResult.Success(normalized)
    }

    /**
     * Updates the saved user phone number from the Premium screen without affecting license state.
     */
    fun saveUserPhone(phone: String) {
        val ascii = normalizeDigitsToEnglish(phone).filter { it.isDigit() || it == '+' }.take(16)
        val canonical = normalizeYemenPhoneOrNull(ascii) ?: ascii
        if (canonical.isNotBlank()) {
            val isComplete = normalizeYemenPhoneOrNull(canonical) != null
            prefs.edit()
                .putString(KEY_USER_PHONE, canonical)
                .apply {
                    if (isComplete) putBoolean(KEY_PHONE_REGISTERED, true)
                }
                .apply()
            _licenseState.value = _licenseState.value.copy(
                userPhone = canonical,
                isPhoneRegistered = isComplete || _licenseState.value.isPhoneRegistered,
            )
        }
    }

    fun markWaitingForSms(waiting: Boolean) {
        prefs.edit().putBoolean(KEY_WAITING_SMS, waiting).apply()
        _licenseState.value = _licenseState.value.copy(isWaitingForSms = waiting)
    }

    fun clearJustActivated() {
        _licenseState.value = _licenseState.value.copy(justActivated = false)
    }

    fun clearDiagnostics() {
        val empty = ActivationDiagnostic()
        saveDiagnostic(empty)
        _licenseState.value = _licenseState.value.copy(
            diagnostic = empty,
            tamperDetected = false,
            lastStatusMessage = null,
        )
    }

    fun isMaxCamerasUnlocked(): Boolean = _licenseState.value.isPremium

    fun maxAllowedCameras(): Int =
        if (_licenseState.value.isPremium) AppConstants.PREMIUM_MAX_CAMERAS else AppConstants.FREE_MAX_CAMERAS

    /**
     * Extracts digits after converting Arabic/Hindi numerals and returns last 9 digits for flexible matching.
     */
    fun normalizeSenderLast9(rawSender: String?): String {
        if (rawSender.isNullOrBlank()) return ""
        val asciiDigits = normalizeDigitsToEnglish(rawSender).filter { it.isDigit() }
        return if (asciiDigits.length >= 9) asciiDigits.takeLast(9) else asciiDigits
    }

    /**
     * Flexible developer sender validation:
     * Matches 717183824, 967717183824, +967717183824, 00967717183824, 0717183824, or spaced variants.
     */
    fun isOfficialDeveloperSender(rawSender: String?): Boolean {
        return constantTimeEquals(normalizeSenderLast9(rawSender), AppConstants.DEVELOPER_PHONE_LOCAL)
    }

    /**
     * EXCLUSIVE activation entry point:
     * Verifies and consumes an activation code STRICTLY arriving from the official developer SMS number.
     * Supports signed format `BKR-XXXX-XXXX|<HMAC_HEX>` as well as `BKR-XXXX-XXXX` matched against
     * `GeneratedHashes.ALLOWED_SHA256`. No manual/open bypass exists.
     */
    fun tryActivateFromSms(sender: String?, messageBody: String?): ActivationResult {
        val rawSenderSafe = sender.orEmpty().trim()
        val normalizedSender = normalizeSenderLast9(sender)
        val senderMatches = isOfficialDeveloperSender(sender)
        val bodyText = normalizeDigitsToEnglish(messageBody.orEmpty())
        val extractedCandidates = extractBkrCodes(bodyText)
        val firstCodePreview = extractedCandidates.firstOrNull().orEmpty()

        if (!senderMatches) {
            // Only record sender rejection if the SMS actually looked like a BKR activation message
            if (extractedCandidates.isNotEmpty() || rawSenderSafe.contains("717")) {
                recordDiagnostic(
                    ActivationDiagnostic(
                        hasCapturedSms = true,
                        lastSource = "رسالة SMS (مرفوضة)",
                        lastRawSender = rawSenderSafe,
                        lastNormalizedSender = normalizedSender,
                        senderMatched = false,
                        extractedCodePreview = firstCodePreview,
                        computedHashPrefix = firstCodePreview.takeIf { it.isNotBlank() }?.let { sha256Hex(it).take(12) }.orEmpty(),
                        hashMatched = null,
                        resultSummary = "تم رفض الرسالة: رقم المرسل ($normalizedSender) لا يطابق رقم المطور الرسمي (${AppConstants.DEVELOPER_PHONE_LOCAL})",
                        timestampMs = System.currentTimeMillis(),
                    ),
                )
            }
            return ActivationResult.IgnoredSender
        }

        if (messageBody.isNullOrBlank()) {
            recordDiagnostic(
                ActivationDiagnostic(
                    hasCapturedSms = true,
                    lastSource = "رسالة SMS موثقة",
                    lastRawSender = rawSenderSafe,
                    lastNormalizedSender = normalizedSender,
                    senderMatched = true,
                    extractedCodePreview = "",
                    computedHashPrefix = "",
                    hashMatched = false,
                    resultSummary = "تم التقاط رسالة من المطور لكن النص فارغ",
                    timestampMs = System.currentTimeMillis(),
                ),
            )
            return ActivationResult.NoValidCode
        }

        val signedMatch = SIGNED_CODE_REGEX.find(bodyText.uppercase(Locale.US))
        val explicitSig = signedMatch?.groupValues?.getOrNull(2)?.lowercase(Locale.US)

        return verifyAndConsumeCandidates(
            candidates = extractedCandidates,
            explicitHmacSig = explicitSig,
            rawSender = rawSenderSafe,
            normalizedSender = normalizedSender,
        )
    }

    private fun verifyAndConsumeCandidates(
        candidates: List<String>,
        explicitHmacSig: String?,
        rawSender: String,
        normalizedSender: String,
    ): ActivationResult {
        val now = System.currentTimeMillis()
        if (_licenseState.value.isPremium) {
            recordDiagnostic(
                ActivationDiagnostic(
                    hasCapturedSms = true,
                    lastSource = "رسالة SMS موثقة",
                    lastRawSender = rawSender,
                    lastNormalizedSender = normalizedSender,
                    senderMatched = true,
                    extractedCodePreview = candidates.firstOrNull().orEmpty(),
                    computedHashPrefix = "",
                    hashMatched = true,
                    resultSummary = "نسخة بريميوم مفعلة مسبقاً على هذا الجهاز",
                    timestampMs = now,
                ),
            )
            return ActivationResult.AlreadyPremium
        }

        if (candidates.isEmpty()) {
            val msg = "لم يتم العثور على رمز بصيغة BKR-XXXX-XXXX داخل رسالة المطور"
            recordDiagnostic(
                ActivationDiagnostic(
                    hasCapturedSms = true,
                    lastSource = "رسالة SMS موثقة",
                    lastRawSender = rawSender,
                    lastNormalizedSender = normalizedSender,
                    senderMatched = true,
                    extractedCodePreview = "",
                    computedHashPrefix = "",
                    hashMatched = false,
                    resultSummary = msg,
                    timestampMs = now,
                ),
            )
            _licenseState.value = _licenseState.value.copy(lastStatusMessage = msg)
            return ActivationResult.NoValidCode
        }

        val consumedSet = prefs.getStringSet(KEY_CONSUMED_CODE_HASHES, emptySet())?.toSet() ?: emptySet()
        var lastHashPrefix = ""
        var lastCandidate = candidates.first()

        for (rawCandidate in candidates) {
            val canonicalCode = rawCandidate.trim().uppercase(Locale.US)
            val hash = sha256Hex(canonicalCode)
            lastCandidate = canonicalCode
            lastHashPrefix = hash.take(12)

            if (hash in GeneratedHashes.ALLOWED_SHA256) {
                // If an explicit HMAC signature tag (`BKR-XXXX-XXXX|<SIG>`) is attached, verify it strictly
                if (explicitHmacSig != null) {
                    val expectedSig = computeSmsSignature(canonicalCode, shortDeviceCode()).take(explicitHmacSig.length)
                    if (!constantTimeEquals(explicitHmacSig, expectedSig)) {
                        val sigFail = "تم رفض التفعيل: التوقيع الرقمي المرفق مع الرمز غير صالح"
                        recordDiagnostic(
                            ActivationDiagnostic(
                                hasCapturedSms = true,
                                lastSource = "رسالة SMS موثقة",
                                lastRawSender = rawSender,
                                lastNormalizedSender = normalizedSender,
                                senderMatched = true,
                                extractedCodePreview = canonicalCode,
                                computedHashPrefix = lastHashPrefix,
                                hashMatched = false,
                                resultSummary = sigFail,
                                timestampMs = now,
                            ),
                        )
                        return ActivationResult.InvalidSignature
                    }
                }

                if (hash in consumedSet) {
                    val msg = "تم استخدام هذا الرمز مسبقاً على هذا الجهاز ولا يمكن إعادة استخدامه"
                    recordDiagnostic(
                        ActivationDiagnostic(
                            hasCapturedSms = true,
                            lastSource = "رسالة SMS موثقة",
                            lastRawSender = rawSender,
                            lastNormalizedSender = normalizedSender,
                            senderMatched = true,
                            extractedCodePreview = canonicalCode,
                            computedHashPrefix = lastHashPrefix,
                            hashMatched = true,
                            resultSummary = msg,
                            timestampMs = now,
                        ),
                    )
                    _licenseState.value = _licenseState.value.copy(lastStatusMessage = msg)
                    return ActivationResult.AlreadyUsed
                }

                val newConsumed = consumedSet.toMutableSet().apply { add(hash) }
                val deviceHash = sha256Hex("DEVICE-BIND:$deviceAndroidId")
                val integritySeal = computeIntegrityHmac(hash, now, AppConstants.DEVELOPER_PHONE_LOCAL)

                prefs.edit()
                    .putBoolean(KEY_IS_PREMIUM, true)
                    .putString(KEY_BOUND_DEVICE_HASH, deviceHash)
                    .putString(KEY_ACTIVATED_CODE_HASH, hash)
                    .putString(KEY_ACTIVATED_SENDER, AppConstants.DEVELOPER_PHONE_LOCAL)
                    .putString(KEY_ACTIVATION_SIGNATURE, integritySeal)
                    .putStringSet(KEY_CONSUMED_CODE_HASHES, newConsumed)
                    .putBoolean(KEY_WAITING_SMS, false)
                    .putLong(KEY_ACTIVATED_AT_MS, now)
                    .apply()

                val successMsg = "تم التحقق من رقم المطور والبصمة الرقمية وتفعيل نسخة بريميوم بنجاح!"
                val diag = ActivationDiagnostic(
                    hasCapturedSms = true,
                    lastSource = "رسالة SMS موثقة",
                    lastRawSender = rawSender,
                    lastNormalizedSender = normalizedSender,
                    senderMatched = true,
                    extractedCodePreview = canonicalCode,
                    computedHashPrefix = lastHashPrefix,
                    hashMatched = true,
                    resultSummary = successMsg,
                    timestampMs = now,
                )
                saveDiagnostic(diag)

                _licenseState.value = _licenseState.value.copy(
                    isPremium = true,
                    justActivated = true,
                    isWaitingForSms = false,
                    tamperDetected = false,
                    lastStatusMessage = successMsg,
                    diagnostic = diag,
                )
                return ActivationResult.Success
            }
        }

        val failMsg = "الرمز المستخرج ($lastCandidate) لم يتطابق مع قائمة الهاشات المعتمدة"
        recordDiagnostic(
            ActivationDiagnostic(
                hasCapturedSms = true,
                lastSource = "رسالة SMS موثقة",
                lastRawSender = rawSender,
                lastNormalizedSender = normalizedSender,
                senderMatched = true,
                extractedCodePreview = lastCandidate,
                computedHashPrefix = lastHashPrefix,
                hashMatched = false,
                resultSummary = failMsg,
                timestampMs = now,
            ),
        )
        _licenseState.value = _licenseState.value.copy(lastStatusMessage = failMsg)
        return ActivationResult.NoValidCode
    }

    /**
     * Extracts activation codes strictly matching BKR-XXXX-XXXX (case-insensitive, trimmed uppercase).
     */
    fun extractBkrCodes(text: String): List<String> {
        val normalized = normalizeDigitsToEnglish(text).uppercase(Locale.US)
        return BKR_CODE_REGEX.findAll(normalized)
            .map { it.value.trim().uppercase(Locale.US) }
            .distinct()
            .toList()
    }

    /**
     * Computes HMAC-SHA256 integrity seal binding the license strictly to this device,
     * developer sender number, activation timestamp, and verified code hash.
     */
    private fun computeIntegrityHmac(codeHash: String, activatedAtMs: Long, sender: String): String {
        val keyMaterial = sha256Hex("${AppConstants.LICENSE_INTEGRITY_VERSION}|$deviceAndroidId|${context.packageName}|${AppConstants.DEVELOPER_PHONE_LOCAL}")
        val payload = "${AppConstants.LICENSE_INTEGRITY_VERSION}|$deviceAndroidId|$codeHash|$activatedAtMs|$sender"
        return hmacSha256Hex(keyMaterial, payload)
    }

    /**
     * Computes expected HMAC-SHA256 signature for optional signed SMS format `BKR-XXXX-XXXX|<SIG>`.
     * For production hardening, configure a private signing secret in CI/BuildConfig instead of deriving locally.
     */
    private fun computeSmsSignature(code: String, shortDeviceId: String): String {
        val keyMaterial = sha256Hex("SMS-SIG|${AppConstants.DEVELOPER_PHONE_LOCAL}|${context.packageName}")
        return hmacSha256Hex(keyMaterial, "$code|$shortDeviceId")
    }

    private fun hmacSha256Hex(keyMaterial: String, message: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        val keySpec = SecretKeySpec(keyMaterial.toByteArray(Charsets.UTF_8), "HmacSHA256")
        mac.init(keySpec)
        val digest = mac.doFinal(message.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                append(String.format(Locale.US, "%02x", b))
            }
        }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }

    /**
     * Computes standard lowercase hexadecimal SHA-256 hash matching GeneratedHashes.ALLOWED_SHA256.
     */
    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                append(String.format(Locale.US, "%02x", b))
            }
        }
    }

    private fun recordDiagnostic(diag: ActivationDiagnostic) {
        saveDiagnostic(diag)
        _licenseState.value = _licenseState.value.copy(diagnostic = diag)
    }

    private fun recordDiagnosticInternal(diag: ActivationDiagnostic) {
        saveDiagnostic(diag)
    }

    private fun saveDiagnostic(diag: ActivationDiagnostic) {
        prefs.edit()
            .putBoolean(KEY_DIAG_CAPTURED_SMS, diag.hasCapturedSms)
            .putString(KEY_DIAG_SOURCE, diag.lastSource)
            .putString(KEY_DIAG_RAW_SENDER, diag.lastRawSender)
            .putString(KEY_DIAG_NORM_SENDER, diag.lastNormalizedSender)
            .putInt(KEY_DIAG_SENDER_MATCHED, when (diag.senderMatched) { true -> 1; false -> 0; null -> -1 })
            .putString(KEY_DIAG_CODE, diag.extractedCodePreview)
            .putString(KEY_DIAG_HASH_PREFIX, diag.computedHashPrefix)
            .putInt(KEY_DIAG_HASH_MATCHED, when (diag.hashMatched) { true -> 1; false -> 0; null -> -1 })
            .putString(KEY_DIAG_SUMMARY, diag.resultSummary)
            .putLong(KEY_DIAG_TS, diag.timestampMs)
            .apply()
    }

    private fun readDiagnostic(): ActivationDiagnostic {
        val senderInt = prefs.getInt(KEY_DIAG_SENDER_MATCHED, -1)
        val hashInt = prefs.getInt(KEY_DIAG_HASH_MATCHED, -1)
        return ActivationDiagnostic(
            hasCapturedSms = prefs.getBoolean(KEY_DIAG_CAPTURED_SMS, false),
            lastSource = prefs.getString(KEY_DIAG_SOURCE, "لا توجد محاولة بعد").orEmpty(),
            lastRawSender = prefs.getString(KEY_DIAG_RAW_SENDER, "").orEmpty(),
            lastNormalizedSender = prefs.getString(KEY_DIAG_NORM_SENDER, "").orEmpty(),
            senderMatched = when (senderInt) { 1 -> true; 0 -> false; else -> null },
            extractedCodePreview = prefs.getString(KEY_DIAG_CODE, "").orEmpty(),
            computedHashPrefix = prefs.getString(KEY_DIAG_HASH_PREFIX, "").orEmpty(),
            hashMatched = when (hashInt) { 1 -> true; 0 -> false; else -> null },
            resultSummary = prefs.getString(KEY_DIAG_SUMMARY, "بانتظار رسالة SMS موثقة من رقم المطور الرسمي").orEmpty(),
            timestampMs = prefs.getLong(KEY_DIAG_TS, 0L),
        )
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
        return Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:${AppConstants.DEVELOPER_PHONE_LOCAL}")
            putExtra("sms_body", buildRequestMessage())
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
        data object InvalidSignature : ActivationResult
        data object NoValidCode : ActivationResult
    }

    companion object {
        private const val TAG = "PremiumLicenseManager"
        private const val PREFS_NAME = "local_monitor_secure_license"
        private const val FALLBACK_PREFS_NAME = "local_monitor_license_fallback"
        private const val KEY_IS_PREMIUM = "is_premium"
        private const val KEY_PHONE_REGISTERED = "phone_registered"
        private const val KEY_BOUND_DEVICE_HASH = "bound_device_hash"
        private const val KEY_ACTIVATED_CODE_HASH = "activated_code_hash"
        private const val KEY_ACTIVATED_SENDER = "activated_sender"
        private const val KEY_ACTIVATION_SIGNATURE = "activation_signature"
        private const val KEY_CONSUMED_CODE_HASHES = "consumed_code_hashes"
        private const val KEY_USER_PHONE = "user_phone"
        private const val KEY_WAITING_SMS = "waiting_sms"
        private const val KEY_ACTIVATED_AT_MS = "activated_at_ms"

        private const val KEY_DIAG_CAPTURED_SMS = "diag_captured_sms"
        private const val KEY_DIAG_SOURCE = "diag_source"
        private const val KEY_DIAG_RAW_SENDER = "diag_raw_sender"
        private const val KEY_DIAG_NORM_SENDER = "diag_norm_sender"
        private const val KEY_DIAG_SENDER_MATCHED = "diag_sender_matched"
        private const val KEY_DIAG_CODE = "diag_code"
        private const val KEY_DIAG_HASH_PREFIX = "diag_hash_prefix"
        private const val KEY_DIAG_HASH_MATCHED = "diag_hash_matched"
        private const val KEY_DIAG_SUMMARY = "diag_summary"
        private const val KEY_DIAG_TS = "diag_ts"

        private val BKR_CODE_REGEX = Regex("""\bBKR-[A-Z0-9]{4}-[A-Z0-9]{4}\b""")
        private val SIGNED_CODE_REGEX = Regex("""\b(BKR-[A-Z0-9]{4}-[A-Z0-9]{4})\|([A-F0-9]{8,64})\b""")
    }
}
