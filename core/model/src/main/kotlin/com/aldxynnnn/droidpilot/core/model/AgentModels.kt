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
 * Mode eksekusi DroidPilot:
 * - [AUTO_ACT]: Agen otonom mengeksekusi aksi di perangkat secara otomatis.
 * - [COPILOT_GUIDE]: Mode panduan langsung — membaca layar, menjawab pengguna, dan menyorot target via AR Overlay.
 * - [RESEARCH_COMPARE]: Agen riset lintas aplikasi yang mengumpulkan temuan dan menampilkan kartu perbandingan.
 */
@Serializable
enum class AgentRunMode {
    AUTO_ACT,
    COPILOT_GUIDE,
    RESEARCH_COMPARE,
}

/**
 * Fase runtime granular untuk ditampilkan secara real-time di Floating Dynamic Pill HUD.
 */
enum class AgentPhase(val hudLabel: String) {
    IDLE("Idle"),
    OBSERVING("Observing"),
    FAST_LOCAL("Fast Local"),
    AI_PLANNING("AI Planning"),
    VISION_FALLBACK("Vision"),
    GUIDING("Guiding"),
    RESEARCHING("Researching"),
    RECORDING("Recording"),
    RECOVERING("Recovering"),
    INTERRUPTED_REPLAN("Re-Plan"),
    SAFETY_PAUSE("Safety Pause"),
    PAUSED("Paused"),
    COMPLETED("Done"),
    FAILED("Failed"),
}

/**
 * Target sorotan AR Guidance Overlay untuk mode Co-Pilot Guide.
 */
@Serializable
data class GuidanceHighlight(
    val targetNodeId: Int? = null,
    val bounds: List<Int> = emptyList(),
    val label: String,
    val answer: String,
    val packageName: String = "",
) {
    val hasValidBounds: Boolean
        get() = bounds.size == 4 && bounds[2] > bounds[0] && bounds[3] > bounds[1]
}

/**
 * Status runtime agen saat menjalankan tugas otonom.
 */
enum class AgentState {
    IDLE,
    RUNNING,
    GUIDING,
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
