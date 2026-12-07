package com.aldxynnnn.droidpilot.core.model

import kotlinx.serialization.Serializable

/**
 * Satu penanda bernomor (*Set-of-Mark* `[1]`, `[2]`, ...) yang digambar di atas tangkapan layar
 * untuk membantu VLM menunjuk elemen visual pada WebView, Canvas, atau hierarki Accessibility minim.
 */
@Serializable
data class SetOfMarkItem(
    val markId: Int,
    val bounds: List<Int>,
    val label: String? = null,
    val sourceNodeId: Int? = null,
    val isSyntheticGrid: Boolean = false,
) {
    val hasValidBounds: Boolean
        get() = bounds.size == 4 && bounds[2] > bounds[0] && bounds[3] > bounds[1]

    val centerX: Int
        get() = if (hasValidBounds) (bounds[0] + bounds[2]) / 2 else 0

    val centerY: Int
        get() = if (hasValidBounds) (bounds[1] + bounds[3]) / 2 else 0
}

/**
 * Payload visual terkompresi (JPEG/WebP base64) beserta daftar penanda Set-of-Mark.
 */
@Serializable
data class VisionCapturePayload(
    val imageBase64: String,
    val mimeType: String = MIME_JPEG,
    val width: Int,
    val height: Int,
    val marks: List<SetOfMarkItem> = emptyList(),
    val reason: String = "",
) {
    companion object {
        const val MIME_JPEG = "image/jpeg"
        const val MIME_WEBP = "image/webp"
    }
}

/**
 * Hasil evaluasi apakah agen perlu masuk ke fase [AgentPhase.VISION_FALLBACK].
 */
data class VisionTriggerDecision(
    val shouldTrigger: Boolean,
    val reason: String = "",
)
