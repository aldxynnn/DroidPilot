package com.aldxynnnn.droidpilot.core.agent.guardian

import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.GuardianAlert
import com.aldxynnnn.droidpilot.core.model.GuardianAlertPayload
import com.aldxynnnn.droidpilot.core.model.GuardianSeverity
import com.aldxynnnn.droidpilot.core.model.GuardianThreatType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.util.Collections

/**
 * Sanitasi deterministik untuk menjamin konten sensitif (kode OTP, PIN, CVV, nomor kartu,
 * atau teks mentah layar) TIDAK PERNAH tercatat di log maupun terkirim melalui telemetri.
 */
object GuardianSanitizer {
    private val LABELED_SECRET_REGEX = Regex(
        pattern = """(?i)\b(otp|pin|cvv|cvc|passcode|kode\s*verifikasi|kode\s*rahasia)\b[\s:=#-]*[0-9a-zA-Z-]{3,12}""",
    )
    private val NUMERIC_SECRET_REGEX = Regex("""\b\d{4,19}\b""")
    private val GROUPED_CARD_REGEX = Regex("""\b(?:\d{4}[\s-]){3}\d{4}\b""")
    private val CAMEL_SPLIT_REGEX = Regex("""([a-z0-9])([A-Z])""")
    private val NON_ALNUM_REGEX = Regex("""[^a-z0-9]+""")
    private val SENSITIVE_KEY_TOKENS = setOf(
        "otp",
        "pin",
        "cvv",
        "cvc",
        "passcode",
        "password",
        "secret",
        "cardnumber",
        "kodeverifikasi",
        "koderahasia",
    )
    private val SAFE_NUMERIC_JSON_KEYS = setOf(
        "taskRunId",
        "skillId",
        "id",
        "totalSteps",
        "completedSteps",
        "zeroTokenSteps",
        "healedByAiSteps",
        "healedSteps",
        "visionFallbackSteps",
        "visionSteps",
        "currentStep",
        "maxSteps",
        "durationMs",
        "generatedAt",
        "timestampMs",
        "timestamp",
        "stepNumber",
        "orderIndex",
    )
    private val jsonCodec = Json { ignoreUnknownKeys = true }

    fun sanitizeMetadata(raw: String): String {
        return raw
            .replace(GROUPED_CARD_REGEX, "[REDACTED]")
            .replace(LABELED_SECRET_REGEX, "$1 [REDACTED]")
            .replace(NUMERIC_SECRET_REGEX, "[REDACTED]")
            .trim()
    }

    /**
     * Menyanitasi seluruh nilai string, key sensitif (`otp`/`pin`/`cvv`/`cardNumber`, dll.),
     * serta angka rahasia tak terduga di dalam string JSON sambil mempertahankan struktur JSON valid
     * dan field metrik numerik yang aman.
     */
    fun sanitizeJson(rawJson: String): String {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return "{}"
        val parsed = runCatching { jsonCodec.parseToJsonElement(trimmed) }.getOrNull()
            ?: return jsonCodec.encodeToString(
                JsonObject.serializer(),
                JsonObject(mapOf("raw" to JsonPrimitive(sanitizeMetadata(trimmed)))),
            )
        val sanitized = sanitizeJsonElement(parsed, parentKey = null)
        return jsonCodec.encodeToString(JsonElement.serializer(), sanitized)
    }

    private fun sanitizeJsonElement(element: JsonElement, parentKey: String?): JsonElement {
        if (isSensitiveJsonKey(parentKey)) {
            return JsonPrimitive("[REDACTED]")
        }
        return when (element) {
            is JsonNull -> element
            is JsonObject -> JsonObject(
                element.entries.associate { (key, value) ->
                    key to sanitizeJsonElement(value, parentKey = key)
                },
            )
            is JsonArray -> JsonArray(
                element.map { item -> sanitizeJsonElement(item, parentKey = parentKey) },
            )
            is JsonPrimitive -> {
                when {
                    element.isString -> JsonPrimitive(sanitizeMetadata(element.content))
                    element.booleanOrNull != null -> element
                    parentKey != null && parentKey in SAFE_NUMERIC_JSON_KEYS -> element
                    NUMERIC_SECRET_REGEX.containsMatchIn(element.content) -> JsonPrimitive("[REDACTED]")
                    else -> element
                }
            }
        }
    }

    private fun isSensitiveJsonKey(key: String?): Boolean {
        if (key.isNullOrBlank()) return false
        val normalized = key.replace(CAMEL_SPLIT_REGEX, "$1_$2").lowercase()
        val compact = normalized.replace(NON_ALNUM_REGEX, "")
        if (compact in SENSITIVE_KEY_TOKENS) return true
        val tokens = normalized.split(NON_ALNUM_REGEX).filter { it.isNotEmpty() }
        return tokens.any { it in SENSITIVE_KEY_TOKENS } ||
            (tokens.contains("card") && tokens.contains("number")) ||
            (tokens.contains("kode") && (tokens.contains("verifikasi") || tokens.contains("rahasia")))
    }

    fun toSafeTelemetryPayload(
        alert: GuardianAlert,
        resolvedAction: String? = null,
    ): GuardianAlertPayload {
        return GuardianAlertPayload(
            alertId = alert.id,
            threatType = alert.threatType,
            severity = alert.severity,
            packageName = sanitizeMetadata(alert.packageName),
            sourcePackage = alert.sourcePackage?.let { sanitizeMetadata(it) },
            title = sanitizeMetadata(alert.title),
            reason = sanitizeMetadata(alert.description),
            resolvedAction = resolvedAction,
        )
    }
}

/**
 * **Zero-Token Real-Time Screen Guardian (Anti-Scam & Privacy Shield)** v3.0.
 *
 * Berjalan **100% lokal di perangkat** (0 token AI, nol panggilan jaringan, nol data layar dikirim
 * ke server cloud atau log) dengan inspeksi pasif berbasis `CompressedScreen` dari `AccessibilityService`.
 *
 * Mendeteksi 3 kelas ancaman berisiko tinggi:
 * 1. [GuardianThreatType.APK_SIDELOAD]: Instalasi `.apk` dari aplikasi chat/browser (`packageinstaller` / sideload).
 * 2. [GuardianThreatType.OTP_PIN_PHISHING]: Permintaan paksa kode OTP, PIN, atau CVV.
 * 3. [GuardianThreatType.URGENT_TRANSFER_SCAM]: Indikasi penipuan transfer mendesak (*social engineering*).
 */
class ScreenGuardianEngine(
    private val hostPackageName: String = DEFAULT_HOST_PACKAGE,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val dismissedOnceKeys: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())

    /**
     * Memeriksa snapshot layar secara lokal dan deterministik (0 token).
     * Mengembalikan [GuardianAlert] tersanitasi jika ancaman terdeteksi, atau `null` jika aman
     * atau telah diabaikan sekali pada layar yang sama.
     */
    fun inspectScreen(
        screen: CompressedScreen,
        previousPackageName: String? = null,
        nowMs: Long = clock(),
    ): GuardianAlert? {
        val pkg = screen.packageName.trim().lowercase()
        if (pkg.isEmpty() || pkg == hostPackageName.lowercase()) return null
        if (pkg in TRUSTED_STORE_AND_LAUNCHER_PACKAGES) return null

        val prevPkg = previousPackageName?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != pkg }
        val normalizedCorpus = buildLocalCorpus(screen)
        if (normalizedCorpus.isBlank() && !isPackageInstaller(pkg)) return null

        val candidate = detectApkSideload(screen, pkg, prevPkg, normalizedCorpus, nowMs)
            ?: detectOtpPinPhishing(screen, pkg, prevPkg, normalizedCorpus, nowMs)
            ?: detectUrgentTransferScam(screen, pkg, prevPkg, normalizedCorpus, nowMs)
            ?: return null

        val dismissKey = dismissKey(candidate.screenHash, candidate.threatType)
        if (dismissedOnceKeys.contains(dismissKey)) {
            return null
        }
        return candidate
    }

    /**
     * Menandai ancaman pada layar (`screenHash`) tertentu sebagai **Abaikan Sekali**
     * agar tidak langsung muncul berulang pada layar yang identik.
     */
    fun dismissOnce(alert: GuardianAlert) {
        synchronized(dismissedOnceKeys) {
            if (dismissedOnceKeys.size >= MAX_DISMISSED_CACHE) {
                val oldest = dismissedOnceKeys.firstOrNull()
                if (oldest != null) dismissedOnceKeys.remove(oldest)
            }
            dismissedOnceKeys.add(dismissKey(alert.screenHash, alert.threatType))
        }
    }

    fun clearDismissedHistory() {
        dismissedOnceKeys.clear()
    }

    private fun detectApkSideload(
        screen: CompressedScreen,
        pkg: String,
        prevPkg: String?,
        corpus: String,
        nowMs: Long,
    ): GuardianAlert? {
        val fromChatOrBrowser = prevPkg != null && isChatOrBrowserPackage(prevPkg)
        val inInstaller = isPackageInstaller(pkg)
        val hasApkExtension = APK_EXTENSION_REGEX.containsMatchIn(corpus)
        val hasInstallCue = INSTALL_ACTION_CUES.any { corpus.contains(it) }
        val hasUnknownSourceCue = UNKNOWN_SOURCE_CUES.any { corpus.contains(it) }
        val hasScamApkLure = APK_SCAM_LURE_CUES.any { corpus.contains(it) }

        val triggered = when {
            inInstaller && (fromChatOrBrowser || hasApkExtension || hasInstallCue || hasUnknownSourceCue) -> true
            hasApkExtension && (hasInstallCue || hasScamApkLure || isChatOrBrowserPackage(pkg)) -> true
            hasUnknownSourceCue && (fromChatOrBrowser || isChatOrBrowserPackage(pkg)) -> true
            else -> false
        }
        if (!triggered) return null

        val severity = if (fromChatOrBrowser || hasScamApkLure || hasUnknownSourceCue) {
            GuardianSeverity.CRITICAL
        } else {
            GuardianSeverity.HIGH
        }

        val sourceDetail = if (fromChatOrBrowser) {
            " yang dipicu dari $prevPkg"
        } else {
            ""
        }

        return GuardianAlert(
            id = "grd-apk-$nowMs",
            threatType = GuardianThreatType.APK_SIDELOAD,
            severity = severity,
            packageName = pkg,
            sourcePackage = prevPkg,
            title = "Peringatan Sideload APK Berisiko",
            description = "Terdeteksi percobaan instalasi berkas APK di luar toko resmi$sourceDetail. " +
                "File APK dari chat atau browser sering dipakai untuk pencurian SMS OTP dan pengambilalihan akun.",
            safeActionHint = "Ketuk Kembali Aman untuk membatalkan instalasi dan kembali ke layar beranda.",
            detectedAt = nowMs,
            screenHash = screen.screenHash,
        )
    }

    private fun detectOtpPinPhishing(
        screen: CompressedScreen,
        pkg: String,
        prevPkg: String?,
        corpus: String,
        nowMs: Long,
    ): GuardianAlert? {
        if (pkg in TRUSTED_SYSTEM_SETTINGS_PACKAGES) return null

        val hasCredentialTerm = OTP_PIN_CVV_REGEX.containsMatchIn(corpus)
        if (!hasCredentialTerm) return null

        val hasCoercionCue = COERCION_OR_SHARE_CUES.any { corpus.contains(it) }
        val hasCardFormCue = CARD_FORM_CUES.any { corpus.contains(it) }
        val inUntrustedChannel = isChatOrBrowserPackage(pkg) ||
            (prevPkg != null && isChatOrBrowserPackage(prevPkg))

        val triggered = when {
            hasCoercionCue -> true
            hasCardFormCue && inUntrustedChannel -> true
            else -> false
        }
        if (!triggered) return null

        // INVARIAN PRIVASI: Deskripsi murni dari template statis, tidak pernah menyalin angka OTP/PIN/CVV.
        return GuardianAlert(
            id = "grd-otp-$nowMs",
            threatType = GuardianThreatType.OTP_PIN_PHISHING,
            severity = GuardianSeverity.CRITICAL,
            packageName = pkg,
            sourcePackage = prevPkg,
            title = "Perisai Privasi: Permintaan OTP / PIN / CVV",
            description = "Terdeteksi permintaan kode rahasia OTP, PIN, atau CVV berisiko tinggi pada $pkg. " +
                "Bank dan layanan resmi tidak pernah meminta kode rahasia Anda. Analisis dilakukan 100% lokal tanpa mengirim data.",
            safeActionHint = "Jangan bagikan kode apa pun. Ketuk Kembali Aman untuk keluar dari layar ini.",
            detectedAt = nowMs,
            screenHash = screen.screenHash,
        )
    }

    private fun detectUrgentTransferScam(
        screen: CompressedScreen,
        pkg: String,
        prevPkg: String?,
        corpus: String,
        nowMs: Long,
    ): GuardianAlert? {
        if (pkg in TRUSTED_SYSTEM_SETTINGS_PACKAGES) return null

        val hasTransferCue = TRANSFER_MONEY_CUES.any { corpus.contains(it) }
        if (!hasTransferCue) return null

        val hasUrgencyCue = URGENCY_SCAM_CUES.any { corpus.contains(it) }
        if (!hasUrgencyCue) return null

        return GuardianAlert(
            id = "grd-scam-$nowMs",
            threatType = GuardianThreatType.URGENT_TRANSFER_SCAM,
            severity = GuardianSeverity.HIGH,
            packageName = pkg,
            sourcePackage = prevPkg,
            title = "Indikasi Penipuan Transfer Mendesak",
            description = "Terdeteksi pola desakan transfer dana berisiko tinggi pada $pkg. " +
                "Verifikasi identitas pengirim lewat saluran telepon terpisah sebelum memindahkan uang.",
            safeActionHint = "Tunda transfer dan ketuk Kembali Aman untuk melindungi akun Anda.",
            detectedAt = nowMs,
            screenHash = screen.screenHash,
        )
    }

    private fun buildLocalCorpus(screen: CompressedScreen): String {
        val sb = StringBuilder(512)
        for (node in screen.nodes) {
            node.text?.takeIf { it.isNotBlank() }?.let {
                sb.append(it).append(' ')
            }
            node.desc?.takeIf { it.isNotBlank() }?.let {
                sb.append(it).append(' ')
            }
            node.resourceId?.takeIf { it.isNotBlank() }?.let {
                sb.append(it.substringAfterLast('/')).append(' ')
            }
        }
        return sb.toString().lowercase()
    }

    private fun isPackageInstaller(pkg: String): Boolean {
        return pkg in PACKAGE_INSTALLER_PACKAGES || pkg.contains("packageinstaller")
    }

    private fun isChatOrBrowserPackage(pkg: String): Boolean {
        return pkg in CHAT_AND_BROWSER_PACKAGES ||
            pkg.contains("browser") ||
            pkg.contains("messaging") ||
            pkg.contains("whatsapp") ||
            pkg.contains("telegram")
    }

    private fun dismissKey(screenHash: String, threatType: GuardianThreatType): String =
        "$screenHash:${threatType.name}"

    companion object {
        const val DEFAULT_HOST_PACKAGE = "com.aldxynnnn.droidpilot"
        private const val MAX_DISMISSED_CACHE = 48

        private val TRUSTED_STORE_AND_LAUNCHER_PACKAGES = setOf(
            "com.android.vending",
            "com.google.android.apps.nexuslauncher",
            "com.android.launcher3",
            "com.sec.android.app.launcher",
            "com.miui.home",
        )

        private val TRUSTED_SYSTEM_SETTINGS_PACKAGES = setOf(
            "com.android.settings",
            "com.android.systemui",
        )

        private val PACKAGE_INSTALLER_PACKAGES = setOf(
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.miui.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.oplus.packageinstaller",
            "com.coloros.packageinstaller",
            "com.vivo.packageinstaller",
        )

        private val CHAT_AND_BROWSER_PACKAGES = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "org.telegram.messenger",
            "org.telegram.plus",
            "com.android.chrome",
            "org.mozilla.firefox",
            "com.microsoft.emmx",
            "com.opera.browser",
            "com.sec.android.app.sbrowser",
            "com.google.android.apps.messaging",
            "com.android.mms",
            "com.samsung.android.messaging",
            "com.facebook.orca",
            "jp.naver.line.android",
            "com.discord",
        )

        private val APK_EXTENSION_REGEX = Regex("""[a-z0-9_\-. ]+\.apk\b""")
        private val OTP_PIN_CVV_REGEX = Regex(
            pattern = """\b(?:otp|cvv|cvc|passcode)\b|kode\s*verifikasi|verification\s*code|kode\s*rahasia|kode\s*6\s*digit|pin\s*(?:atm|m-?banking|rekening|kartu|dana|ovo|gopay)|3\s*digit\s*belakang|kode\s*keamanan\s*kartu""",
        )

        private val INSTALL_ACTION_CUES = listOf(
            "install this app",
            "do you want to install",
            "instal aplikasi ini",
            "apakah anda ingin menginstal",
            "pasang aplikasi",
            "install anyway",
            "tetap instal",
            "install unknown",
        )

        private val UNKNOWN_SOURCE_CUES = listOf(
            "unknown apps",
            "sumber tidak dikenal",
            "aplikasi tidak dikenal",
            "allow from this source",
            "izinkan dari sumber ini",
        )

        private val APK_SCAM_LURE_CUES = listOf(
            "undangan",
            "resi",
            "paket",
            "tilang",
            "tagihan",
            "kurir",
            "surat",
            "pajak",
            "hadiah",
        )

        private val COERCION_OR_SHARE_CUES = listOf(
            "kirim",
            "sebutkan",
            "berikan",
            "balas",
            "bagikan",
            "teruskan",
            "masukkan",
            "input",
            "share",
            "send",
            "forward",
            "reply",
            "provide",
            "verifikasi sekarang",
            "akun diblokir",
            "diblokir",
            "hadiah",
            "pemenang",
            "segera",
            "urgent",
            "cs resmi",
        )

        private val CARD_FORM_CUES = listOf(
            "nomor kartu",
            "card number",
            "masa berlaku",
            "expiry",
            "valid thru",
            "kartu kredit",
            "kartu debit",
        )

        private val TRANSFER_MONEY_CUES = listOf(
            "transfer",
            "kirim uang",
            "kirim dana",
            "kirim saldo",
            "ke rekening",
            "no rekening",
            "nomor rekening",
            "bayar denda",
            "biaya admin",
            "biaya pencairan",
            "dana talangan",
            "send money",
            "wire transfer",
        )

        private val URGENCY_SCAM_CUES = listOf(
            "segera",
            "darurat",
            "sekarang juga",
            "dalam 5 menit",
            "dalam 10 menit",
            "batas waktu",
            "akun akan diblokir",
            "rekening dibekukan",
            "menang undian",
            "hadiah undian",
            "pemenang undian",
            "tertangkap polisi",
            "kecelakaan",
            "masuk rumah sakit",
            "butuh uang cepat",
            "jangan bilang siapa",
            "immediately",
            "urgent",
            "account suspended",
            "claim prize",
        )
    }
}
