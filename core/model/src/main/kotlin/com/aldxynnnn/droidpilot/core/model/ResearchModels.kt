package com.aldxynnnn.droidpilot.core.model

import kotlinx.serialization.Serializable

/**
 * Satu item temuan terstruktur hasil riset lintas layar/aplikasi pada mode [AgentRunMode.RESEARCH_COMPARE].
 */
@Serializable
data class ResearchFinding(
    val title: String,
    val sourceApp: String,
    val primaryMetric: String,
    val rating: String? = null,
    val highlights: List<String> = emptyList(),
    val deepLinkOrPackage: String = "",
    val isTopPick: Boolean = false,
)

/**
 * Laporan perbandingan akhir lintas aplikasi untuk ditampilkan pada Floating Comparison Card.
 */
@Serializable
data class ResearchComparisonReport(
    val query: String,
    val topPickTitle: String,
    val recommendationSummary: String,
    val findings: List<ResearchFinding> = emptyList(),
    val generatedAt: Long = System.currentTimeMillis(),
) {
    val topPick: ResearchFinding?
        get() = findings.firstOrNull { it.isTopPick }
            ?: findings.firstOrNull { it.title.equals(topPickTitle, ignoreCase = true) }
            ?: findings.firstOrNull()
}
