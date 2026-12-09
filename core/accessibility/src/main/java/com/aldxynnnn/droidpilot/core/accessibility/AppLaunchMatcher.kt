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
 * Exception keamanan ketika aksi `OPEN_APP` (baik melalui package name langsung maupun
 * resolusi label dari [AppLaunchMatcher]) mengarah ke paket di App Blocklist SafetyGuard.
 */
class BlockedPackageLaunchException(
    val packageName: String,
    override val message: String,
) : SecurityException(message)

/**
 * Hasil resolusi target peluncuran `OPEN_APP` yang telah divalidasi terhadap blocklist keamanan.
 */
sealed interface OpenAppResolution {
    data class LaunchPackage(
        val packageName: String,
        val activityName: String? = null,
    ) : OpenAppResolution

    data class LaunchSettings(
        val packageName: String,
    ) : OpenAppResolution

    data class Blocked(
        val packageName: String,
        val reason: String,
    ) : OpenAppResolution

    data object NotFound : OpenAppResolution
}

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

    /**
     * Meresolve target `OPEN_APP` (package name langsung, pencocokan label [findBestMatch], atau alias Settings)
     * dan **wajib** memvalidasi package name hasil resolusi terhadap [isPackageBlocked] SEBELUM
     * `startActivity` dipanggil.
     */
    fun resolveLaunchTarget(
        rawQuery: String,
        directPackageResolver: (String) -> String?,
        launchableAppsProvider: () -> List<LaunchableApp>,
        isPackageBlocked: (String) -> Boolean,
        settingsPackageResolver: () -> String? = { DEFAULT_SETTINGS_PACKAGE },
    ): OpenAppResolution {
        val query = rawQuery.trim()
        if (query.isEmpty()) return OpenAppResolution.NotFound

        if (isPackageBlocked(query)) {
            return OpenAppResolution.Blocked(
                packageName = query,
                reason = "Peluncuran aplikasi '$query' diblokir oleh App Blocklist SafetyGuard.",
            )
        }

        val directResolvedPackage = directPackageResolver(query)?.trim()?.takeIf { it.isNotEmpty() }
        if (directResolvedPackage != null) {
            if (isPackageBlocked(directResolvedPackage)) {
                return OpenAppResolution.Blocked(
                    packageName = directResolvedPackage,
                    reason = "Peluncuran aplikasi '$query' ($directResolvedPackage) diblokir oleh App Blocklist SafetyGuard.",
                )
            }
            return OpenAppResolution.LaunchPackage(packageName = directResolvedPackage)
        }

        val matched = findBestMatch(launchableAppsProvider(), query)
        if (matched != null) {
            if (isPackageBlocked(matched.packageName)) {
                return OpenAppResolution.Blocked(
                    packageName = matched.packageName,
                    reason = "Aplikasi '$query' (${matched.packageName}) berada di App Blocklist SafetyGuard dan dilarang diluncurkan.",
                )
            }
            return OpenAppResolution.LaunchPackage(
                packageName = matched.packageName,
                activityName = matched.activityName,
            )
        }

        if (isSettingsAlias(query)) {
            val settingsPkg = settingsPackageResolver()?.trim()?.takeIf { it.isNotEmpty() }
                ?: DEFAULT_SETTINGS_PACKAGE
            if (isPackageBlocked(settingsPkg)) {
                return OpenAppResolution.Blocked(
                    packageName = settingsPkg,
                    reason = "Aplikasi '$query' ($settingsPkg) berada di App Blocklist SafetyGuard dan dilarang diluncurkan.",
                )
            }
            return OpenAppResolution.LaunchSettings(packageName = settingsPkg)
        }

        return OpenAppResolution.NotFound
    }

    private const val DEFAULT_SETTINGS_PACKAGE = "com.android.settings"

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
