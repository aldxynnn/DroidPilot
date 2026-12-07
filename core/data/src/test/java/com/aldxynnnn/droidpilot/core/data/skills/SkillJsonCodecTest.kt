package com.aldxynnnn.droidpilot.core.data.skills

import com.aldxynnnn.droidpilot.core.data.local.DefaultSkills
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.SkillStepEntity
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.SemanticSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillJsonCodecTest {

    @Test
    fun `exportToJson and importFromJson preserve all semantic selector and parameter fields`() {
        val originalSelector = SemanticSelector(
            packageName = "com.android.settings",
            resourceId = "android:id/search_src_text",
            text = "Search settings",
            contentDescription = "Search query",
            className = "android.widget.EditText",
            boundsRatio = listOf(0.12f, 0.06f, 0.88f, 0.13f),
        )
        val originalSkill = SkillWithSteps(
            skill = SkillEntity(
                id = 42L,
                name = "Cari Pengaturan ({{query}})",
                description = "Mencari opsi tertentu di Android Settings.",
                targetPackage = "com.android.settings",
                createdAt = 1_700_000_000_000L,
                runCount = 12,
                successCount = 11,
                totalZeroTokenSteps = 34,
                totalHealedSteps = 2,
            ),
            steps = listOf(
                SkillStepEntity(
                    id = 101L,
                    skillId = 42L,
                    orderIndex = 1,
                    actionType = AgentActionType.TYPE,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(originalSelector),
                    inputText = "{{query}}",
                    parameterKey = "query",
                    isSensitive = false,
                ),
                SkillStepEntity(
                    id = 100L,
                    skillId = 42L,
                    orderIndex = 0,
                    actionType = AgentActionType.OPEN_APP,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(
                        SemanticSelector(packageName = "com.android.settings"),
                    ),
                    inputText = "com.android.settings",
                    parameterKey = null,
                    isSensitive = false,
                ),
            ),
        )

        val exportedJson = SkillJsonCodec.exportToJson(originalSkill)
        assertTrue(exportedJson.contains("\"schemaVersion\": 1"))
        assertTrue(exportedJson.contains("Cari Pengaturan ({{query}})"))
        assertTrue(exportedJson.contains("android:id/search_src_text"))

        val importedResult = SkillJsonCodec.importFromJson(exportedJson, createdAt = 9_999L)
        assertTrue(importedResult.isSuccess)
        val (importedSkill, importedSteps) = importedResult.getOrThrow()

        // ID & statistik runtime direset bersih saat import
        assertEquals(0L, importedSkill.id)
        assertEquals(0, importedSkill.runCount)
        assertEquals(0, importedSkill.successCount)
        assertEquals(0, importedSkill.totalZeroTokenSteps)
        assertEquals(0, importedSkill.totalHealedSteps)
        assertEquals(9_999L, importedSkill.createdAt)
        assertEquals("Cari Pengaturan ({{query}})", importedSkill.name)
        assertEquals("com.android.settings", importedSkill.targetPackage)

        // Urutan langkah tersortir ulang rapi 0, 1
        assertEquals(2, importedSteps.size)
        assertEquals(AgentActionType.OPEN_APP, importedSteps[0].actionType)
        assertEquals(0, importedSteps[0].orderIndex)
        assertEquals(AgentActionType.TYPE, importedSteps[1].actionType)
        assertEquals(1, importedSteps[1].orderIndex)
        assertEquals("{{query}}", importedSteps[1].inputText)
        assertEquals("query", importedSteps[1].parameterKey)
        assertFalse(importedSteps[1].isSensitive)

        val decodedSelector = SkillJsonCodec.decodeSelector(importedSteps[1].semanticSelectorJson)
        assertEquals(originalSelector, decodedSelector)
    }

    @Test
    fun `importFromJson fails gracefully on invalid JSON, empty steps, or unsupported schemaVersion`() {
        assertTrue(SkillJsonCodec.importFromJson("   ").isFailure)
        assertTrue(SkillJsonCodec.importFromJson("{not-json").isFailure)

        val emptyStepsJson = """
            {
              "schemaVersion": 1,
              "name": "Skill Kosong",
              "steps": []
            }
        """.trimIndent()
        assertTrue(SkillJsonCodec.importFromJson(emptyStepsJson).isFailure)

        val unsupportedVersionJson = """
            {
              "schemaVersion": 99,
              "name": "Future Skill",
              "steps": [
                { "orderIndex": 0, "actionType": "BACK" }
              ]
            }
        """.trimIndent()
        assertTrue(SkillJsonCodec.importFromJson(unsupportedVersionJson).isFailure)
    }

    @Test
    fun `built-in DefaultSkills presets export cleanly and expose expected parameters`() {
        assertEquals(2, DefaultSkills.items.size)
        val parameterizedPreset = DefaultSkills.items.last()
        val withSteps = SkillWithSteps(
            skill = parameterizedPreset.first.copy(id = 2L),
            steps = parameterizedPreset.second.mapIndexed { i, step -> step.copy(id = i + 1L, skillId = 2L) },
        )
        assertEquals(listOf("query"), withSteps.parameterKeys)

        val json = SkillJsonCodec.exportToJson(withSteps)
        val reimported = SkillJsonCodec.importFromJson(json)
        assertTrue(reimported.isSuccess)
        assertEquals(withSteps.steps.size, reimported.getOrThrow().second.size)
    }

    @Test
    fun `SkillWithSteps extracts deduplicated ordered parameterKeys from step parameterKey and template placeholders`() {
        val multiParamSkill = SkillWithSteps(
            skill = SkillEntity(
                id = 99L,
                name = "Kirim Pesan ({{penerima}})",
                description = "Multi parameter test",
                targetPackage = "com.whatsapp",
            ),
            steps = listOf(
                SkillStepEntity(
                    id = 1L,
                    skillId = 99L,
                    orderIndex = 0,
                    actionType = AgentActionType.TYPE,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(SemanticSelector(packageName = "com.whatsapp")),
                    inputText = "{{ penerima }}",
                    parameterKey = "penerima",
                ),
                SkillStepEntity(
                    id = 2L,
                    skillId = 99L,
                    orderIndex = 1,
                    actionType = AgentActionType.TYPE,
                    semanticSelectorJson = SkillJsonCodec.encodeSelector(SemanticSelector(packageName = "com.whatsapp")),
                    inputText = "Halo {{penerima}}, {{ pesan }} ({{catatan}})",
                    parameterKey = null,
                ),
            ),
        )

        assertEquals(listOf("penerima", "pesan", "catatan"), multiParamSkill.parameterKeys)
    }
}
