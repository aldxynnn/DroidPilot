package com.aldxynnnn.droidpilot.core.model

import kotlinx.serialization.Serializable

/**
 * Jenis aksi terstruktur yang diizinkan pada Agent Action Schema.
 */
@Serializable
enum class AgentActionType {
    OPEN_APP,
    CLICK,
    TYPE,
    SCROLL_DOWN,
    SCROLL_UP,
    BACK,
    HOME,
    WAIT,
    ASK_CONFIRMATION,
    DONE,
    FAIL,
}

/**
 * Output JSON tunggal dari LLM yang merepresentasikan langkah berikutnya.
 */
@Serializable
data class AgentAction(
    val thought: String,
    val action: AgentActionType,
    val targetNodeId: Int? = null,
    val text: String? = null,
    val requiresConfirmation: Boolean = false,
    val tapX: Int? = null,
    val tapY: Int? = null,
    val targetMarkId: Int? = null,
    val targetMarkLabel: String? = null,
    val isSyntheticMark: Boolean = false,
)

/**
 * Fase runtime granular untuk ditampilkan secara real-time di Floating HUD.
 */
enum class AgentPhase(val hudLabel: String) {
    IDLE("Idle"),
    OBSERVING("Observing"),
    FAST_LOCAL("Fast Local"),
    AI_PLANNING("AI Planning"),
    VISION_FALLBACK("Vision"),
    RECORDING("Recording"),
    RECOVERING("Recovering"),
    SAFETY_PAUSE("Safety Pause"),
    PAUSED("Paused"),
    COMPLETED("Done"),
    FAILED("Failed"),
}

/**
 * Status runtime agen saat menjalankan tugas otonom.
 */
enum class AgentState {
    IDLE,
    RUNNING,
    PAUSED,
    WAITING_CONFIRMATION,
    COMPLETED,
    FAILED,
    CANCELLED,
    BLOCKED_BY_SAFETY,
}

/**
 * Status akhir atau berjalan suatu riwayat tugas di database Room.
 */
enum class TaskStatus {
    RUNNING,
    DONE,
    FAILED,
    CANCELLED,
    BLOCKED_BY_SAFETY,
}
