package com.aldxynnnn.droidpilot.core.model

import kotlinx.serialization.Serializable

/**
 * Selector semantik yang tahan terhadap pergeseran posisi tombol dan perbedaan resolusi layar.
 * [boundsRatio] menyimpan rasio relatif `[leftRatio, topRatio, rightRatio, bottomRatio]` pada rentang `0f..1f`.
 */
@Serializable
data class SemanticSelector(
    val packageName: String = "",
    val resourceId: String? = null,
    val text: String? = null,
    val contentDescription: String? = null,
    val className: String? = null,
    val boundsRatio: List<Float> = emptyList(),
) {
    val hasValidBoundsRatio: Boolean
        get() = boundsRatio.size == 4 && boundsRatio[2] > boundsRatio[0] && boundsRatio[3] > boundsRatio[1]

    val isEmpty: Boolean
        get() = resourceId.isNullOrBlank() &&
            text.isNullOrBlank() &&
            contentDescription.isNullOrBlank() &&
            className.isNullOrBlank() &&
            !hasValidBoundsRatio

    fun humanLabel(): String {
        return text?.takeIf { it.isNotBlank() }
            ?: contentDescription?.takeIf { it.isNotBlank() }
            ?: resourceId?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: className?.substringAfterLast('.')?.takeIf { it.isNotBlank() }
            ?: "elemen UI"
    }
}

/**
 * Utilitas auto-parameterization untuk variabel dinamis `{{var}}` pada Skill.
 */
object SkillParameterUtils {
    internal const val PLACEHOLDER_PATTERN = """\{\{\s*([a-zA-Z0-9_]+)\s*\}\}"""
    private val PLACEHOLDER_REGEX = Regex(PLACEHOLDER_PATTERN)

    /**
     * Mengekstrak daftar nama parameter unik (berurutan sesuai kemunculan) dari teks template.
     */
    fun extractPlaceholders(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        return PLACEHOLDER_REGEX.findAll(text)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
    }

    /**
     * Mengganti seluruh placeholder `{{key}}` menggunakan nilai pada [parameters].
     * Pencocokan kunci tidak peka huruf besar/kecil.
     */
    fun substitute(template: String?, parameters: Map<String, String>): String {
        val raw = template ?: return ""
        if (raw.isEmpty() || parameters.isEmpty()) return raw

        val normalizedParams = parameters.entries.associate { (k, v) -> k.trim().lowercase() to v }
        return PLACEHOLDER_REGEX.replace(raw) { match ->
            val key = match.groupValues[1].trim().lowercase()
            normalizedParams[key] ?: match.value
        }
    }

    /**
     * Menyarankan nama kunci parameter semantik (`query`, `penerima`, `pesan`, atau `input`)
     * berdasarkan atribut [SemanticSelector] dari field teks yang direkam.
     */
    fun suggestParameterKey(
        selector: SemanticSelector,
        usedKeys: Set<String> = emptySet(),
    ): String {
        val combined = listOfNotNull(
            selector.resourceId,
            selector.text,
            selector.contentDescription,
        ).joinToString(" ").lowercase()

        val baseKey = when {
            SEARCH_HINTS.any { combined.contains(it) } -> "query"
            RECIPIENT_HINTS.any { combined.contains(it) } -> "penerima"
            MESSAGE_HINTS.any { combined.contains(it) } -> "pesan"
            else -> "input"
        }

        if (baseKey !in usedKeys) return baseKey
        var suffix = 2
        while ("${baseKey}_$suffix" in usedKeys) {
            suffix++
        }
        return "${baseKey}_$suffix"
    }

    fun formatPlaceholder(key: String): String {
        val clean = sanitizeKey(key)
        return "{{$clean}}"
    }

    fun sanitizeKey(rawKey: String): String {
        val cleaned = rawKey.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9_]+"), "_")
            .trim('_')
        return cleaned.ifEmpty { "input" }
    }

    private val SEARCH_HINTS = listOf(
        "search", "cari", "query", "telusuri", "filter", "find", "url", "address", "keyword",
    )
    private val RECIPIENT_HINTS = listOf(
        "penerima", "recipient", "to", "contact", "kontak", "phone", "nomor", "email", "tujuan",
    )
    private val MESSAGE_HINTS = listOf(
        "pesan", "message", "chat", "reply", "balas", "note", "catatan", "body", "comment", "komentar", "tulis",
    )
}

/**
 * Ringkasan hasil eksekusi SkillReplayEngine untuk pelaporan HUD & persistensi metrik.
 */
@Serializable
data class SkillReplayResult(
    val skillId: Long,
    val skillName: String,
    val succeeded: Boolean,
    val totalSteps: Int,
    val completedSteps: Int,
    val zeroTokenSteps: Int,
    val healedByAiSteps: Int,
    val visionFallbackSteps: Int = 0,
    val healedStepIds: List<Long> = emptyList(),
    val durationMs: Long = 0L,
    val summary: String = "",
    val errorMessage: String? = null,
)
