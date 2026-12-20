package com.aldxynnnn.droidpilot.core.agent.recovery

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen

/**
 * Hasil evaluasi Start-State Normalizer sebelum langkah LLM pertama dijalankan.
 */
sealed interface StartNormalizationDecision {
    /** Layar aktif sudah sesuai atau tugas tidak menargetkan aplikasi spesifik. */
    data object AlreadyNormalized : StartNormalizationDecision

    /** Perlu meluncurkan aplikasi target secara lokal (0 token LLM). */
    data class LaunchTargetApp(
        val targetAppQuery: String,
        val expectedPackageHints: Set<String>,
        val action: AgentAction,
    ) : StartNormalizationDecision

    /** Layar aktif masih di dalam aplikasi DroidPilot; kembali ke Home terlebih dahulu (0 token LLM). */
    data class ReturnHome(
        val action: AgentAction,
    ) : StartNormalizationDecision
}

/**
 * Target aplikasi yang diekstrak secara deterministik dari perintah pengguna.
 */
data class InferredAppTarget(
    val launchQuery: String,
    val packageHints: Set<String>,
)

/**
 * Zero-Token Start-State Normalizer:
 * Memeriksa `packageName` layar aktif (dari `rootInActiveWindow?.packageName`) sebelum langkah pertama.
 * Jika perintah pengguna secara jelas menargetkan aplikasi tertentu dan layar aktif berbeda,
 * langsung luncurkan aplikasi target lewat `OPEN_APP` (`getLaunchIntentForPackage` / launcher intent)
 * tanpa memanggil LLM.
 */
class StartStateNormalizer(
    private val hostAppPackageName: String = DROIDPILOT_PACKAGE,
) {

    fun evaluate(
        goal: String,
        currentScreen: CompressedScreen,
        blockedPackages: Set<String> = emptySet(),
    ): StartNormalizationDecision {
        val activePkg = currentScreen.packageName.trim().lowercase()
        val normalizedBlocked = blockedPackages.map { it.trim().lowercase() }.toSet()

        // Jika layar aktif sendiri termasuk blocklist, biarkan SafetyGuard memblokir segera.
        if (activePkg.isNotEmpty() && activePkg in normalizedBlocked) {
            return StartNormalizationDecision.AlreadyNormalized
        }

        val inferred = inferTargetApp(goal)
        if (inferred != null) {
            // Jika target termasuk App Blocklist, jangan luncurkan — serahkan ke SafetyGuard.
            val targetBlocked = inferred.packageHints.any { hint ->
                normalizedBlocked.any { blocked -> blocked == hint || blocked.contains(hint) }
            } || inferred.launchQuery.lowercase() in normalizedBlocked
            if (targetBlocked) {
                return StartNormalizationDecision.AlreadyNormalized
            }

            if (isPackageMatchingTarget(activePkg, inferred)) {
                val isTargetingSettings = inferred.launchQuery.equals("Settings", ignoreCase = true) ||
                    inferred.packageHints.any { it.equals("com.android.settings", ignoreCase = true) }
                if (isTargetingSettings && isSettingsSubPage(currentScreen)) {
                    return StartNormalizationDecision.LaunchTargetApp(
                        targetAppQuery = inferred.launchQuery,
                        expectedPackageHints = inferred.packageHints,
                        action = AgentAction(
                            thought = "Fast Local: Layar masih berada di sub-halaman Setelan. Membuka halaman utama Setelan secara lokal.",
                            action = AgentActionType.OPEN_APP,
                            text = inferred.launchQuery,
                        ),
                    )
                }
                return StartNormalizationDecision.AlreadyNormalized
            }

            return StartNormalizationDecision.LaunchTargetApp(
                targetAppQuery = inferred.launchQuery,
                expectedPackageHints = inferred.packageHints,
                action = AgentAction(
                    thought = "Fast Local: Layar aktif ($activePkg) berbeda dari target '${inferred.launchQuery}'. Meluncurkan aplikasi target secara lokal tanpa LLM.",
                    action = AgentActionType.OPEN_APP,
                    text = inferred.launchQuery,
                ),
            )
        }

        // Jika tidak ada target spesifik tetapi layar masih di DroidPilot, kembali ke Home agar observasi bersih.
        if (activePkg == hostAppPackageName.lowercase()) {
            return StartNormalizationDecision.ReturnHome(
                action = AgentAction(
                    thought = "Fast Local: Layar aktif masih di DroidPilot. Kembali ke Home sebelum mengamati target.",
                    action = AgentActionType.HOME,
                ),
            )
        }

        return StartNormalizationDecision.AlreadyNormalized
    }

    internal fun inferTargetApp(goal: String): InferredAppTarget? {
        val trimmed = goal.trim()
        if (trimmed.isEmpty()) return null

        // 1. Package name eksplisit dalam goal (mis. "Buka com.android.settings")
        EXPLICIT_PACKAGE_REGEX.find(trimmed)?.let { match ->
            val pkg = match.value.lowercase()
            return InferredAppTarget(
                launchQuery = pkg,
                packageHints = setOf(pkg),
            )
        }

        val normalizedGoal = trimmed.lowercase().replace(WHITESPACE_REGEX, " ")

        // 2. Pencocokan kata kerja peluncuran + alias aplikasi yang dikenal
        for (rule in KNOWN_APP_RULES) {
            for (alias in rule.aliases) {
                val pattern = Regex(
                    """(?:^|[\s,.;:])(?:buka|bukakan|open|launch|jalankan|masuk ke|pergi ke|go to|switch to|ke aplikasi|di aplikasi)\s+(?:aplikasi\s+|app\s+)?${Regex.escape(alias)}(?:$|[\s,.;:!?])""",
                    RegexOption.IGNORE_CASE,
                )
                if (pattern.containsMatchIn(normalizedGoal)) {
                    return InferredAppTarget(
                        launchQuery = rule.launchQuery,
                        packageHints = rule.packageHints,
                    )
                }
            }
        }

        // 3. Pola generik: "buka aplikasi <Nama>" atau "open app <Nama>"
        GENERIC_OPEN_APP_REGEX.find(trimmed)?.let { match ->
            val rawCandidate = match.groupValues[1].trim().trimEnd(',', '.', ';', '!', '?')
            val clean = rawCandidate.lowercase()
            if (clean.length >= 2 && clean !in GENERIC_STOP_WORDS) {
                val knownRule = KNOWN_APP_RULES.firstOrNull { rule ->
                    rule.aliases.any { it.equals(clean, ignoreCase = true) }
                }
                if (knownRule != null) {
                    return InferredAppTarget(
                        launchQuery = knownRule.launchQuery,
                        packageHints = knownRule.packageHints,
                    )
                }
                return InferredAppTarget(
                    launchQuery = rawCandidate,
                    packageHints = setOf(clean.replace(" ", "")),
                )
            }
        }

        return null
    }

    private fun isSettingsSubPage(screen: CompressedScreen): Boolean {
        if (screen.nodes.isEmpty()) return false
        val labels = screen.nodes.flatMap { listOfNotNull(it.text, it.desc) }.map { it.trim().lowercase() }
        val hasNavigateUp = labels.any { it == "navigate up" || it == "back" || it == "kembali" }
        val looksLikeSettingsHome = labels.any { label ->
            label.contains("search settings") ||
                label.contains("cari setelan") ||
                label.contains("network & internet") ||
                label.contains("jaringan & internet")
        }
        return hasNavigateUp && !looksLikeSettingsHome
    }

    internal fun isPackageMatchingTarget(activePackage: String, target: InferredAppTarget): Boolean {
        val pkg = activePackage.trim().lowercase()
        if (pkg.isEmpty() || pkg == "unknown") return false
        return target.packageHints.any { hint ->
            val normalizedHint = hint.trim().lowercase()
            normalizedHint.isNotEmpty() && (
                pkg == normalizedHint ||
                    pkg.endsWith(".$normalizedHint") ||
                    (normalizedHint.length >= 4 && pkg.contains(normalizedHint))
                )
        }
    }

    private data class KnownAppRule(
        val launchQuery: String,
        val aliases: List<String>,
        val packageHints: Set<String>,
    )

    companion object {
        const val DROIDPILOT_PACKAGE = "com.aldxynnnn.droidpilot"

        private val WHITESPACE_REGEX = Regex("\\s+")
        private val EXPLICIT_PACKAGE_REGEX = Regex(
            """\b(?:com|id|org|net|io|app|android)\.[a-z0-9_]+(?:\.[a-z0-9_]+)+\b""",
            RegexOption.IGNORE_CASE,
        )
        private val GENERIC_OPEN_APP_REGEX = Regex(
            """(?:^|[\s,.;:])(?:buka|bukakan|open|launch|jalankan)\s+(?:aplikasi|app)\s+([a-zA-Z0-9][a-zA-Z0-9 ._+-]{1,28}?)(?=$|[,.;:!?]|\s+(?:dan|lalu|kemudian|untuk|and|then|to|for)\b)""",
            RegexOption.IGNORE_CASE,
        )
        private val GENERIC_STOP_WORDS = setOf(
            "menu",
            "halaman",
            "layar",
            "tombol",
            "tab",
            "ini",
            "itu",
            "screen",
            "page",
            "button",
            "popup",
            "dialog",
        )

        private val KNOWN_APP_RULES: List<KnownAppRule> = listOf(
            KnownAppRule(
                launchQuery = "Settings",
                aliases = listOf("settings", "pengaturan", "setelan"),
                packageHints = setOf("com.android.settings", "settings"),
            ),
            KnownAppRule(
                launchQuery = "Chrome",
                aliases = listOf("google chrome", "chrome", "browser"),
                packageHints = setOf("com.android.chrome", "org.chromium.chrome", "chrome"),
            ),
            KnownAppRule(
                launchQuery = "Calculator",
                aliases = listOf("calculator", "kalkulator", "calc"),
                packageHints = setOf("com.google.android.calculator", "com.android.calculator2", "calculator"),
            ),
            KnownAppRule(
                launchQuery = "YouTube",
                aliases = listOf("youtube", "yt"),
                packageHints = setOf("com.google.android.youtube", "youtube"),
            ),
            KnownAppRule(
                launchQuery = "WhatsApp",
                aliases = listOf("whatsapp", "wa"),
                packageHints = setOf("com.whatsapp", "whatsapp"),
            ),
            KnownAppRule(
                launchQuery = "Gmail",
                aliases = listOf("gmail", "email", "mail"),
                packageHints = setOf("com.google.android.gm", "gmail"),
            ),
            KnownAppRule(
                launchQuery = "Maps",
                aliases = listOf("google maps", "maps", "peta"),
                packageHints = setOf("com.google.android.apps.maps", "maps"),
            ),
            KnownAppRule(
                launchQuery = "Play Store",
                aliases = listOf("play store", "playstore", "google play"),
                packageHints = setOf("com.android.vending", "vending"),
            ),
            KnownAppRule(
                launchQuery = "Clock",
                aliases = listOf("clock", "jam", "alarm"),
                packageHints = setOf("com.google.android.deskclock", "deskclock", "clock"),
            ),
            KnownAppRule(
                launchQuery = "Calendar",
                aliases = listOf("calendar", "kalender"),
                packageHints = setOf("com.google.android.calendar", "calendar"),
            ),
            KnownAppRule(
                launchQuery = "Camera",
                aliases = listOf("camera", "kamera"),
                packageHints = setOf("com.android.camera", "com.android.camera2", "camera"),
            ),
            KnownAppRule(
                launchQuery = "Contacts",
                aliases = listOf("contacts", "kontak"),
                packageHints = setOf("com.google.android.contacts", "com.android.contacts", "contacts"),
            ),
            KnownAppRule(
                launchQuery = "Phone",
                aliases = listOf("phone", "telepon", "dialer"),
                packageHints = setOf("com.google.android.dialer", "com.android.dialer", "dialer"),
            ),
            KnownAppRule(
                launchQuery = "Messages",
                aliases = listOf("messages", "pesan", "sms"),
                packageHints = setOf("com.google.android.apps.messaging", "messaging", "mms"),
            ),
            KnownAppRule(
                launchQuery = "Photos",
                aliases = listOf("google photos", "photos", "gallery", "galeri", "foto"),
                packageHints = setOf("com.google.android.apps.photos", "photos", "gallery"),
            ),
            KnownAppRule(
                launchQuery = "Files",
                aliases = listOf("file manager", "my files", "file saya", "files", "berkas"),
                packageHints = setOf("com.google.android.documentsui", "com.android.documentsui", "files"),
            ),
            KnownAppRule(
                launchQuery = "Keep",
                aliases = listOf("google keep", "keep", "notes", "catatan", "memo"),
                packageHints = setOf("com.google.android.keep", "notes", "memo"),
            ),
        )
    }
}
