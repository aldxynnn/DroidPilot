package com.aldxynnnn.droidpilot.core.model

import kotlinx.serialization.Serializable

/**
 * Konteks koreksi suara mid-flight (*True Jarvis* barge-in) yang disuntikkan
 * ke `AgentOrchestrator` dan `PromptBuilder` agar agen langsung mengubah arah
 * dari layar saat ini tanpa mengulang misi dari nol.
 */
@Serializable
data class LiveCorrectionContext(
    val originalGoal: String,
    val completedSteps: List<String> = emptyList(),
    val correctionInstruction: String,
    val spokenAcknowledgment: String,
    val interruptedStepNumber: Int = 0,
    val interruptedAtEpochMs: Long = 0L,
    val cancelledQueuedAction: String? = null,
    val isAbortToHome: Boolean = false,
    val targetHint: String? = null,
)

/**
 * Payload telemetri event `VOICE_INTERRUPT` yang disiarkan melalui `MissionControlBridge`.
 */
@Serializable
data class VoiceInterruptPayload(
    val originalGoal: String,
    val correctionText: String,
    val spokenAcknowledgment: String,
    val interruptedStep: Int = 0,
    val cancelledQueuedAction: String? = null,
    val isAbortToHome: Boolean = false,
)
