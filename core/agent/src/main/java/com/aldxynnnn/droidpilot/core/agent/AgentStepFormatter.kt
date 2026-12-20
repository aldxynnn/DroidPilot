package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.AgentAction
import com.aldxynnnn.droidpilot.core.model.AgentActionType
import com.aldxynnnn.droidpilot.core.model.CompressedScreen

internal fun resolveTargetLabel(screen: CompressedScreen, targetNodeId: Int?): String? {
    if (targetNodeId == null) return null
    val node = screen.nodes.firstOrNull { it.id == targetNodeId } ?: return null
    return node.text?.takeIf { it.isNotBlank() }
        ?: node.desc?.takeIf { it.isNotBlank() }
        ?: node.role
}

internal fun formatActionSummary(action: AgentAction, targetLabel: String?): String {
    val fallbackTarget = targetLabel
        ?: action.targetMarkId?.let { "Marker [$it]" }
        ?: action.targetNodeId?.let { "#$it" }
        ?: if (action.tapX != null && action.tapY != null) "(${action.tapX},${action.tapY})" else "target"
    return when (action.action) {
        AgentActionType.OPEN_APP -> "OPEN_APP ${action.text.orEmpty()}".trim()
        AgentActionType.CLICK -> "CLICK $fallbackTarget"
        AgentActionType.TYPE -> "TYPE '${action.text.orEmpty()}' ke $fallbackTarget"
        AgentActionType.SCROLL_DOWN -> "SCROLL_DOWN"
        AgentActionType.SCROLL_UP -> "SCROLL_UP"
        AgentActionType.BACK -> "BACK"
        AgentActionType.HOME -> "HOME"
        AgentActionType.WAIT -> "WAIT"
        AgentActionType.ASK_CONFIRMATION -> "ASK_CONFIRMATION"
        AgentActionType.DONE -> "DONE"
        AgentActionType.FAIL -> "FAIL"
    }
}
