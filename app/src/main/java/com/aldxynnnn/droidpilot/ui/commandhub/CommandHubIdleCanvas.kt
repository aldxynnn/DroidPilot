package com.aldxynnnn.droidpilot.ui.commandhub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.TaskStatus
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme

internal data class StarterSuggestion(
    val label: String,
    val prompt: String,
)

internal val DEFAULT_STARTER_SUGGESTIONS = listOf(
    StarterSuggestion(
        label = "Check battery usage",
        prompt = "Open Settings, check battery level and usage, and report a short summary.",
    ),
    StarterSuggestion(
        label = "Turn on Do Not Disturb",
        prompt = "Open Settings and turn on Do Not Disturb mode.",
    ),
    StarterSuggestion(
        label = "Open Settings & check storage",
        prompt = "Open Settings, check available internal storage, and report the summary.",
    ),
    StarterSuggestion(
        label = "Search USD exchange rate",
        prompt = "Open Chrome, search today's USD to IDR exchange rate, and summarize it.",
    ),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HubIdleCanvas(
    mode: LlmMode,
    modelName: String,
    useMockAiInDebug: Boolean,
    remainingDailyQuota: Int?,
    latestTask: TaskRunEntity?,
    onSelectSuggestion: (String) -> Unit,
    onEngineClick: () -> Unit,
    onOpenTaskDetail: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DroidPilotTheme.colors
    val engineLabel = when {
        useMockAiInDebug -> "Debug Mock AI · Offline"
        mode == LlmMode.MANAGED_PROXY -> {
            val quota = remainingDailyQuota?.let { "$it left today" } ?: "50/day"
            "Managed Proxy · $quota"
        }
        else -> "BYOK · $modelName"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Spacer(modifier = Modifier.height(32.dp))

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "What should I handle on your phone?",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Surface(
                onClick = onEngineClick,
                shape = CircleShape,
                color = colors.elevated,
                border = BorderStroke(1.dp, colors.hairline),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(colors.accent),
                    )
                    Text(
                        text = engineLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "SUGGESTIONS",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DEFAULT_STARTER_SUGGESTIONS.forEach { item ->
                    Surface(
                        onClick = { onSelectSuggestion(item.prompt) },
                        shape = CircleShape,
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.hairline),
                    ) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        )
                    }
                }
            }
        }

        if (latestTask != null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HorizontalDivider(color = colors.hairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onOpenTaskDetail(latestTask.id) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val dotColor = when (latestTask.status) {
                        TaskStatus.DONE -> colors.success
                        TaskStatus.RUNNING -> colors.accent
                        TaskStatus.CANCELLED -> colors.warning
                        else -> colors.danger
                    }
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Last run · ${latestTask.stepCount} ${if (latestTask.stepCount == 1) "step" else "steps"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = latestTask.goal,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "Open run details",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
