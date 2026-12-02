package com.aldxynnnn.droidpilot.core.accessibility

/**
 * Representasi ringan aplikasi terpasang yang memiliki Launcher Activity,
 * dipisahkan dari Android framework API agar dapat diuji di JVM unit test.
 */
data class LaunchableApp(
    val packageName: String,
    val activityName: String,
    val activityLabel: String,
    val appLabel: String = activityLabel,
)

/**
 * Pencocokan nama aplikasi dan package name (case-insensitive + sinonim bilingual ID/EN)
 * untuk aksi `OPEN_APP`.
 */
object AppLaunchMatcher {

    private val synonymGroups: List<Set<String>> = listOf(
        setOf("settings", "pengaturan", "setelan"),
        setOf("calculator", "kalkulator", "calc"),
        setOf("chrome", "google chrome", "browser"),
        setOf("camera", "kamera"),
        setOf("clock", "jam", "alarm"),
        setOf("calendar", "kalender"),
        setOf("contacts", "kontak"),
        setOf("phone", "telepon", "dialer", "panggilan"),
        setOf("messages", "pesan", "sms"),
        setOf("gallery", "galeri", "photos", "foto", "google photos"),
        setOf("files", "file", "berkas", "my files", "file saya", "file manager"),
        setOf("notes", "catatan", "keep", "memo"),
        setOf("maps", "peta", "google maps"),
        setOf("play store", "playstore", "google play"),
        setOf("youtube", "yt"),
        setOf("whatsapp", "wa"),
        setOf("gmail", "email", "mail"),
    )

    fun expandQueryVariants(rawQuery: String): List<String> {
        val normalized = normalize(rawQuery)
        if (normalized.isEmpty()) return emptyList()

        val variants = linkedSetOf(normalized)
        for (group in synonymGroups) {
            if (group.any { it == normalized }) {
                variants.addAll(group)
            }
        }
        return variants.toList()
    }

    fun isSettingsAlias(rawQuery: String): Boolean {
        val normalized = normalize(rawQuery)
        return normalized == "settings" || normalized == "pengaturan" || normalized == "setelan"
    }

    fun findBestMatch(apps: List<LaunchableApp>, rawQuery: String): LaunchableApp? {
        val variants = expandQueryVariants(rawQuery)
        if (variants.isEmpty() || apps.isEmpty()) return null
        val primaryQuery = variants.first()

        // 1. Exact packageName match
        apps.firstOrNull { app ->
            app.packageName.trim().lowercase() == primaryQuery
        }?.let { return it }

        // 2. Exact label match against primary query
        apps.firstOrNull { app ->
            normalize(app.activityLabel) == primaryQuery || normalize(app.appLabel) == primaryQuery
        }?.let { return it }

        // 3. Exact label or package-segment match against expanded bilingual synonyms
        val aliasVariants = variants.drop(1)
        if (aliasVariants.isNotEmpty()) {
            apps.firstOrNull { app ->
                val actLabel = normalize(app.activityLabel)
                val appLbl = normalize(app.appLabel)
                val pkgTail = app.packageName.substringAfterLast('.').trim().lowercase()
                aliasVariants.any { alias ->
                    actLabel == alias || appLbl == alias || pkgTail == alias
                }
            }?.let { return it }
        }

        // 4. Partial / bidirectional match, preferring closest label length
        val candidates = apps.mapNotNull { app ->
            val actLabel = normalize(app.activityLabel)
            val appLbl = normalize(app.appLabel)
            val pkg = app.packageName.trim().lowercase()

            var bestScore = Int.MAX_VALUE
            for ((index, variant) in variants.withIndex()) {
                val variantPenalty = if (index == 0) 0 else 50
                for (label in listOf(actLabel, appLbl).filter { it.isNotEmpty() }.distinct()) {
                    if (label.contains(variant)) {
                        val score = variantPenalty + (label.length - variant.length).coerceAtLeast(0)
                        if (score < bestScore) bestScore = score
                    } else if (label.length >= 3 && variant.contains(label)) {
                        val score = variantPenalty + 100 + (variant.length - label.length).coerceAtLeast(0)
                        if (score < bestScore) bestScore = score
                    }
                }
                if (variant.length >= 3 && pkg.contains(variant)) {
                    val score = variantPenalty + 200 + (pkg.length - variant.length).coerceAtLeast(0)
                    if (score < bestScore) bestScore = score
                }
            }
            if (bestScore != Int.MAX_VALUE) app to bestScore else null
        }

        return candidates.minByOrNull { it.second }?.first
    }

    private fun normalize(value: String): String {
        return value.trim().lowercase().replace(WHITESPACE_REGEX, " ")
    }

    private val WHITESPACE_REGEX = Regex("\\s+")
}
