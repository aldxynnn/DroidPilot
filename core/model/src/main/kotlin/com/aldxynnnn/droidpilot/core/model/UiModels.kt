package com.aldxynnnn.droidpilot.core.model

import kotlinx.serialization.Serializable

/**
 * Representasi ringkas satu node UI yang diekstrak oleh UiTreeCompressor.
 */
@Serializable
data class UiNode(
    val id: Int,
    val role: String,
    val text: String? = null,
    val desc: String? = null,
    val resourceId: String? = null,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val checkable: Boolean = false,
    val bounds: List<Int> = emptyList(),
)

/**
 * Snapshot layar terkompresi yang dikirim ke LLM dan dipakai oleh SafetyGuard.
 */
@Serializable
data class CompressedScreen(
    val packageName: String,
    val timestamp: Long,
    val screenHash: String,
    val nodes: List<UiNode> = emptyList(),
)
