package com.aldxynnnn.droidpilot.core.data.skills

import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillStepEntity
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.SemanticSelector
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Payload JSON portabel untuk Export & Import Semantic Skill antar perangkat.
 */
@Serializable
data class SkillJsonDocument(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val name: String,
    val description: String = "",
    val targetPackage: String = "",
    val steps: List<SkillStepJsonItem>,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

@Serializable
data class SkillStepJsonItem(
    val orderIndex: Int,
    val actionType: AgentActionType,
    val selector: SemanticSelector = SemanticSelector(),
    val inputText: String? = null,
    val parameterKey: String? = null,
    val isSensitive: Boolean = false,
)

/**
 * Codec JSON untuk mengekspor dan mengimpor Semantic Skill (beserta validasi struktur
 * dan serialisasi [SemanticSelector] yang aman).
 */
object SkillJsonCodec {

    private val prettyJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val compactJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        prettyPrint = false
    }

    fun encodeSelector(selector: SemanticSelector): String {
        return compactJson.encodeToString(selector)
    }

    fun decodeSelector(rawJson: String?): SemanticSelector {
        if (rawJson.isNullOrBlank()) return SemanticSelector()
        return runCatching {
            compactJson.decodeFromString<SemanticSelector>(rawJson)
        }.getOrDefault(SemanticSelector())
    }

    /**
     * Mengekspor satu [SkillWithSteps] menjadi dokumen JSON yang bersih dan mudah dibagikan.
     */
    fun exportToJson(skillWithSteps: SkillWithSteps): String {
        val document = SkillJsonDocument(
            schemaVersion = SkillJsonDocument.CURRENT_SCHEMA_VERSION,
            name = skillWithSteps.skill.name,
            description = skillWithSteps.skill.description,
            targetPackage = skillWithSteps.skill.targetPackage,
            steps = skillWithSteps.orderedSteps.mapIndexed { index, step ->
                SkillStepJsonItem(
                    orderIndex = index,
                    actionType = step.actionType,
                    selector = decodeSelector(step.semanticSelectorJson),
                    inputText = step.inputText,
                    parameterKey = step.parameterKey,
                    isSensitive = step.isSensitive,
                )
            },
        )
        return prettyJson.encodeToString(document)
    }

    /**
     * Mengimpor JSON dokumen Skill menjadi pasangan [SkillEntity] dan daftar [SkillStepEntity] baru
     * (dengan `id = 0` dan statistik direset agar siap disimpan ke Room DB).
     */
    fun importFromJson(
        rawJson: String,
        createdAt: Long = System.currentTimeMillis(),
    ): Result<Pair<SkillEntity, List<SkillStepEntity>>> = runCatching {
        val trimmed = rawJson.trim()
        require(trimmed.isNotEmpty()) { "JSON Skill tidak boleh kosong." }

        val document = prettyJson.decodeFromString<SkillJsonDocument>(trimmed)
        require(document.schemaVersion in 1..SkillJsonDocument.CURRENT_SCHEMA_VERSION) {
            "Versi skema Skill tidak didukung: ${document.schemaVersion}."
        }
        val cleanName = document.name.trim()
        require(cleanName.isNotEmpty()) { "Nama Skill pada JSON tidak boleh kosong." }
        require(document.steps.isNotEmpty()) { "Skill JSON harus memiliki minimal 1 langkah." }

        val sortedSteps = document.steps.sortedBy { it.orderIndex }
        val inferredTargetPkg = document.targetPackage.trim().ifBlank {
            sortedSteps.firstNotNullOfOrNull { it.selector.packageName.trim().takeIf(String::isNotEmpty) }
                ?: sortedSteps.firstOrNull { it.actionType == AgentActionType.OPEN_APP }?.inputText?.trim().orEmpty()
        }

        val entity = SkillEntity(
            id = 0L,
            name = cleanName,
            description = document.description.trim().ifBlank { "Diimpor dari Skill JSON (${sortedSteps.size} langkah)." },
            targetPackage = inferredTargetPkg,
            createdAt = createdAt,
            runCount = 0,
            successCount = 0,
            totalZeroTokenSteps = 0,
            totalHealedSteps = 0,
        )

        val stepEntities = sortedSteps.mapIndexed { index, item ->
            SkillStepEntity(
                id = 0L,
                skillId = 0L,
                orderIndex = index,
                actionType = item.actionType,
                semanticSelectorJson = encodeSelector(item.selector),
                inputText = item.inputText,
                parameterKey = item.parameterKey?.trim()?.takeIf { it.isNotEmpty() },
                isSensitive = item.isSensitive,
            )
        }

        entity to stepEntities
    }
}
