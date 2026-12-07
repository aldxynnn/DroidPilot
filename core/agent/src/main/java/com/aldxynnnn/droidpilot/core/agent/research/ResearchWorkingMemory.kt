package com.aldxynnnn.droidpilot.core.agent.research

import com.aldxynnnn.droidpilot.core.model.CompressedScreen
import com.aldxynnnn.droidpilot.core.model.ResearchComparisonReport
import com.aldxynnnn.droidpilot.core.model.ResearchFinding
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Memori kerja lintas layar & lintas aplikasi untuk mode [com.aldxynnnn.droidpilot.core.model.AgentRunMode.RESEARCH_COMPARE].
 *
 * Mengumpulkan [ResearchFinding], melakukan deduplikasi dan penggabungan atribut,
 * mem-parsing output JSON terstruktur dari LLM, menyusun konteks prompt antar-langkah,
 * serta menentukan **Top Pick** secara deterministik untuk Floating Comparison Card.
 */
class ResearchWorkingMemory(
    private val maxFindings: Int = DEFAULT_MAX_FINDINGS,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val findings = mutableListOf<ResearchFinding>()
    private val visitedApps = linkedSetOf<String>()

    val size: Int
        get() = findings.size

    fun clear() {
        findings.clear()
        visitedApps.clear()
    }

    fun getFindings(): List<ResearchFinding> = findings.toList()

    fun getVisitedApps(): Set<String> = visitedApps.toSet()

    fun recordVisitedApp(packageName: String) {
        val clean = packageName.trim()
        if (clean.isNotEmpty() && clean != "unknown") {
            visitedApps += clean
        }
    }

    /**
     * Mencatat satu temuan riset baru atau menggabungkan informasi lebih lengkap bila item
     * dengan `(title, sourceApp)` yang sama sudah tersimpan.
     * Mengembalikan `true` jika menambah item baru, `false` jika di-merge/diabaikan.
     */
    fun recordFinding(finding: ResearchFinding): Boolean {
        val cleanTitle = finding.title.trim()
        if (cleanTitle.isEmpty()) return false

        val normalized = finding.copy(
            title = cleanTitle,
            sourceApp = finding.sourceApp.trim().ifBlank { "Unknown" },
            primaryMetric = finding.primaryMetric.trim().ifBlank { "-" },
            rating = finding.rating?.trim()?.takeIf { it.isNotEmpty() },
            highlights = finding.highlights.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(4),
            deepLinkOrPackage = finding.deepLinkOrPackage.trim(),
        )

        val key = dedupKey(normalized.title, normalized.sourceApp)
        val existingIdx = findings.indexOfFirst { dedupKey(it.title, it.sourceApp) == key }
        if (existingIdx >= 0) {
            val prev = findings[existingIdx]
            findings[existingIdx] = prev.copy(
                primaryMetric = if (prev.primaryMetric == "-" && normalized.primaryMetric != "-") {
                    normalized.primaryMetric
                } else {
                    normalized.primaryMetric.ifBlank { prev.primaryMetric }
                },
                rating = normalized.rating ?: prev.rating,
                highlights = (prev.highlights + normalized.highlights).distinct().take(4),
                deepLinkOrPackage = normalized.deepLinkOrPackage.ifBlank { prev.deepLinkOrPackage },
                isTopPick = prev.isTopPick || normalized.isTopPick,
            )
            return false
        }

        if (findings.size >= maxFindings) {
            return false
        }

        findings += normalized
        if (normalized.deepLinkOrPackage.isNotBlank() && !normalized.deepLinkOrPackage.startsWith("http")) {
            visitedApps += normalized.deepLinkOrPackage
        }
        return true
    }

    fun recordFindings(items: List<ResearchFinding>): Int {
        var added = 0
        for (item in items) {
            if (recordFinding(item)) added++
        }
        return added
    }

    /**
     * Ekstraksi heuristik ringan dari layar aktif ketika terlihat metrik harga atau rating,
     * sehingga memori kerja tetap terisi meski navigasi berakhir cepat.
     */
    fun extractHeuristicFindingFromScreen(screen: CompressedScreen): ResearchFinding? {
        recordVisitedApp(screen.packageName)
        if (screen.nodes.isEmpty()) return null

        val texts = screen.nodes.mapNotNull { it.text?.trim()?.takeIf(String::isNotEmpty) }
        val priceText = texts.firstOrNull { PRICE_REGEX.containsMatchIn(it) } ?: return null
        val ratingText = texts.firstOrNull { RATING_REGEX.containsMatchIn(it) }
        val titleCandidate = texts.firstOrNull { txt ->
            txt != priceText &&
                txt != ratingText &&
                txt.length in 8..90 &&
                !PRICE_REGEX.containsMatchIn(txt)
        } ?: return null

        val friendlyApp = friendlyAppName(screen.packageName)
        val highlights = texts
            .filter { it != titleCandidate && it != priceText && it != ratingText && it.length in 6..55 }
            .distinct()
            .take(2)

        val candidate = ResearchFinding(
            title = titleCandidate,
            sourceApp = friendlyApp,
            primaryMetric = priceText,
            rating = ratingText,
            highlights = highlights,
            deepLinkOrPackage = screen.packageName,
        )
        recordFinding(candidate)
        return candidate
    }

    /**
     * Mem-parsing laporan perbandingan JSON terstruktur yang dikembalikan LLM pada field `text` aksi `DONE`.
     */
    fun parseStructuredReportFromText(
        query: String,
        rawText: String?,
    ): ResearchComparisonReport? {
        if (rawText.isNullOrBlank()) return null

        val cleaned = extractJsonBlock(rawText) ?: return null

        // Format 1: objek lengkap { topPickTitle, recommendationSummary, findings: [...] }
        val parsedObject = runCatching {
            lenientJson.decodeFromString<RawComparisonPayload>(cleaned)
        }.getOrNull()
        if (parsedObject != null && parsedObject.findings.isNotEmpty()) {
            recordFindings(parsedObject.findings)
            return buildComparisonReport(
                query = query,
                preferredTopPickTitle = parsedObject.topPickTitle,
                aiSummary = parsedObject.recommendationSummary,
            )
        }

        // Format 2: array langsung [ { title, sourceApp, primaryMetric, ... }, ... ]
        val parsedArray = runCatching {
            lenientJson.decodeFromString<List<ResearchFinding>>(cleaned)
        }.getOrNull()
        if (!parsedArray.isNullOrEmpty()) {
            recordFindings(parsedArray)
            return buildComparisonReport(query = query)
        }

        return null
    }

    /**
     * Menyusun konteks ringkas temuan yang sudah terkumpul untuk prompt langkah riset berikutnya.
     */
    fun toPromptContext(): String {
        if (findings.isEmpty() && visitedApps.isEmpty()) {
            return "RESEARCH WORKING MEMORY: No findings collected yet."
        }
        return buildString {
            appendLine("RESEARCH WORKING MEMORY (${findings.size} findings, visitedApps=${visitedApps.joinToString(", ").ifBlank { "none" }}):")
            findings.forEachIndexed { idx, item ->
                val ratingPart = item.rating?.let { " | rating=$it" }.orEmpty()
                val highlightPart = item.highlights.takeIf { it.isNotEmpty() }
                    ?.joinToString("; ")
                    ?.let { " | highlights=$it" }
                    .orEmpty()
                appendLine("${idx + 1}. [${item.sourceApp}] ${item.title} — ${item.primaryMetric}$ratingPart$highlightPart")
            }
        }.trimEnd()
    }

    /**
     * Menyusun [ResearchComparisonReport] final dengan label **Top Pick** yang deterministik
     * dan urutan temuan yang bersih (Top Pick di posisi pertama).
     */
    fun buildComparisonReport(
        query: String,
        preferredTopPickTitle: String? = null,
        aiSummary: String? = null,
    ): ResearchComparisonReport {
        val snapshot = findings.toList()
        if (snapshot.isEmpty()) {
            return ResearchComparisonReport(
                query = query.trim(),
                topPickTitle = "",
                recommendationSummary = aiSummary?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "Belum cukup data perbandingan yang berhasil dikumpulkan untuk '$query'.",
                findings = emptyList(),
                generatedAt = clock(),
            )
        }

        val winnerIndex = resolveTopPickIndex(snapshot, preferredTopPickTitle)
        val ordered = snapshot.mapIndexed { index, item ->
            item.copy(isTopPick = index == winnerIndex)
        }.sortedByDescending { it.isTopPick }

        val topPick = ordered.first()
        val finalSummary = aiSummary?.trim()?.takeIf { it.isNotEmpty() } ?: buildString {
            append("Top Pick: ${topPick.title} di ${topPick.sourceApp} (${topPick.primaryMetric}")
            if (!topPick.rating.isNullOrBlank()) {
                append(", ★ ${topPick.rating}")
            }
            append("). Membandingkan ${ordered.size} opsi lintas aplikasi.")
        }

        return ResearchComparisonReport(
            query = query.trim(),
            topPickTitle = topPick.title,
            recommendationSummary = finalSummary,
            findings = ordered,
            generatedAt = clock(),
        )
    }

    private fun resolveTopPickIndex(
        items: List<ResearchFinding>,
        preferredTopPickTitle: String?,
    ): Int {
        if (!preferredTopPickTitle.isNullOrBlank()) {
            val byPreferred = items.indexOfFirst {
                it.title.equals(preferredTopPickTitle.trim(), ignoreCase = true)
            }
            if (byPreferred >= 0) return byPreferred
        }

        val explicitlyMarked = items.indexOfFirst { it.isTopPick }
        if (explicitlyMarked >= 0) return explicitlyMarked

        val parsedPrices = items.map { parseNumericMetric(it.primaryMetric) }
        val validPrices = parsedPrices.filterNotNull()
        val minPrice = validPrices.minOrNull()
        val maxPrice = validPrices.maxOrNull()

        var bestIdx = 0
        var bestScore = Double.NEGATIVE_INFINITY

        items.forEachIndexed { index, item ->
            var score = 0.0
            val rating = parseNumericRating(item.rating)
            if (rating != null) {
                score += (rating.coerceIn(0.0, 5.0) / 5.0) * 50.0
            }

            val price = parsedPrices[index]
            if (price != null && minPrice != null && maxPrice != null) {
                score += if (maxPrice > minPrice) {
                    (1.0 - ((price - minPrice) / (maxPrice - minPrice)).coerceIn(0.0, 1.0)) * 30.0
                } else {
                    15.0
                }
            }

            score += (item.highlights.size.coerceAtMost(3)) * 5.0
            if (item.deepLinkOrPackage.isNotBlank()) score += 5.0

            if (score > bestScore) {
                bestScore = score
                bestIdx = index
            }
        }
        return bestIdx
    }

    private fun dedupKey(title: String, sourceApp: String): String {
        val t = title.trim().lowercase().replace(WHITESPACE_REGEX, " ")
        val s = sourceApp.trim().lowercase().replace(WHITESPACE_REGEX, " ")
        return "$s::$t"
    }

    private fun extractJsonBlock(raw: String): String? {
        val trimmed = raw.trim()
        val unfenced = if (trimmed.startsWith("```")) {
            trimmed.removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .substringBeforeLast("```")
                .trim()
        } else {
            trimmed
        }

        val objStart = unfenced.indexOf('{')
        val objEnd = unfenced.lastIndexOf('}')
        if (objStart >= 0 && objEnd > objStart) {
            return unfenced.substring(objStart, objEnd + 1)
        }

        val arrStart = unfenced.indexOf('[')
        val arrEnd = unfenced.lastIndexOf(']')
        if (arrStart >= 0 && arrEnd > arrStart) {
            return unfenced.substring(arrStart, arrEnd + 1)
        }
        return null
    }

    private fun friendlyAppName(packageName: String): String {
        val pkg = packageName.lowercase()
        return when {
            pkg.contains("tokopedia") -> "Tokopedia"
            pkg.contains("shopee") -> "Shopee"
            pkg.contains("blibli") -> "Blibli"
            pkg.contains("lazada") -> "Lazada"
            pkg.contains("maps") -> "Google Maps"
            pkg.contains("chrome") -> "Chrome"
            pkg.contains("youtube") -> "YouTube"
            pkg.contains("settings") -> "Settings"
            else -> packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }.ifBlank { "App" }
        }
    }

    @Serializable
    private data class RawComparisonPayload(
        val topPickTitle: String? = null,
        val recommendationSummary: String? = null,
        val findings: List<ResearchFinding> = emptyList(),
    )

    companion object {
        const val DEFAULT_MAX_FINDINGS = 8

        private val lenientJson = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        private val WHITESPACE_REGEX = Regex("\\s+")
        private val PRICE_REGEX = Regex("""(?:Rp\.?\s*|IDR\s*|\$|USD\s*)\d[\d.,]*""", RegexOption.IGNORE_CASE)
        private val RATING_REGEX = Regex("""(?:★\s*)?([0-4][.,]\d|5[.,]0)(?:\s*/\s*5)?""")
        private val NUMBER_REGEX = Regex("""\d[\d.,]*""")

        internal fun parseNumericRating(rawRating: String?): Double? {
            if (rawRating.isNullOrBlank()) return null
            val match = RATING_REGEX.find(rawRating) ?: return null
            return match.groupValues[1].replace(',', '.').toDoubleOrNull()
        }

        internal fun parseNumericMetric(rawMetric: String?): Double? {
            if (rawMetric.isNullOrBlank()) return null
            val trimmed = rawMetric.trim()
            val match = NUMBER_REGEX.find(trimmed) ?: return null
            var digits = match.value
            val isIdrLike = trimmed.contains("rp", ignoreCase = true) || trimmed.contains("idr", ignoreCase = true)
            digits = if (isIdrLike) {
                digits.replace(".", "").replace(",", ".")
            } else {
                // Jika pola "1,299.00" hapus koma ribuan; jika "4,8" ganti koma ke titik
                if (digits.contains('.') && digits.contains(',')) {
                    digits.replace(",", "")
                } else if (digits.count { it == '.' } > 1) {
                    digits.replace(".", "")
                } else if (digits.count { it == ',' } >= 1 && digits.substringAfterLast(',').length == 3) {
                    digits.replace(",", "")
                } else {
                    digits.replace(',', '.')
                }
            }
            val base = digits.toDoubleOrNull() ?: return null
            val lower = trimmed.lowercase()
            return when {
                lower.contains("jt") || lower.contains("juta") -> base * 1_000_000.0
                lower.contains("rb") || lower.contains("ribu") || lower.endsWith("k") -> base * 1_000.0
                else -> base
            }
        }
    }
}
