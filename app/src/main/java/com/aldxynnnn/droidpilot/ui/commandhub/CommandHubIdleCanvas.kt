package com.aldxynnnn.droidpilot.ui.commandhub

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.data.local.dao.SkillWithSteps
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.ui.components.SectionLabel
import com.aldxynnnn.droidpilot.ui.components.SpatialCircleButton
import com.aldxynnnn.droidpilot.ui.components.SpatialGlassSurface
import com.aldxynnnn.droidpilot.ui.components.SpatialMonoChip
import com.aldxynnnn.droidpilot.ui.components.TaskStatusBadge
import com.aldxynnnn.droidpilot.ui.components.formatSkillDisplayTitle
import com.aldxynnnn.droidpilot.ui.components.formatTaskGoalDisplay
import com.aldxynnnn.droidpilot.ui.components.spatialSpecularBorder
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.ui.theme.MonoCaption

internal data class StarterSuggestion(
    val label: String,
    val prompt: String,
)

@Composable
internal fun HubIdleCanvas(
    skills: List<SkillWithSteps>,
    latestTask: TaskRunEntity?,
    onRunSkill: (SkillWithSteps) -> Unit,
    onOpenSkills: () -> Unit,
    onSelectSuggestion: (String) -> Unit,
    onOpenTaskDetail: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings

    val starterSuggestions = listOf(
        StarterSuggestion(strings.suggestionBatteryLabel, strings.suggestionBatteryPrompt),
        StarterSuggestion(strings.suggestionDndLabel, strings.suggestionDndPrompt),
        StarterSuggestion(strings.suggestionStorageLabel, strings.suggestionStoragePrompt),
        StarterSuggestion(strings.suggestionUsdLabel, strings.suggestionUsdPrompt),
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (skills.isNotEmpty()) {
            val previewSkills = skills.take(2)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionLabel(strings.savedSkillsTitle)
                    if (skills.size > 2) {
                        TextButton(
                            onClick = onOpenSkills,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text = strings.seeAll,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.accent,
                            )
                        }
                    }
                }

                SpatialGlassSurface(modifier = Modifier.fillMaxWidth()) {
                    previewSkills.forEachIndexed { index, skillWithSteps ->
                        val displayName = formatSkillDisplayTitle(skillWithSteps.skill.name)
                        val stepCount = skillWithSteps.orderedSteps.size
                        val appLabel = skillWithSteps.skill.targetPackage
                            .substringAfterLast('.')
                            .replaceFirstChar { it.uppercase() }
                            .ifBlank { "Multi-app" }
                        val paramKeys = skillWithSteps.parameterKeys

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onRunSkill(skillWithSteps) }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = displayName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "$appLabel · ${strings.stepsCount(stepCount)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.inkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (paramKeys.isNotEmpty()) {
                                        SpatialMonoChip(
                                            text = paramKeys.joinToString(", "),
                                            accent = true,
                                        )
                                    }
                                }
                            }

                            SpatialCircleButton(
                                onClick = { onRunSkill(skillWithSteps) },
                                size = 38.dp,
                                emphasized = true,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "${strings.run} $displayName",
                                    tint = colors.accent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        if (index < previewSkills.lastIndex) {
                            HorizontalDivider(
                                color = colors.hairline,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel(strings.tryAskingTitle)
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(starterSuggestions) { item ->
                    Surface(
                        onClick = { onSelectSuggestion(item.prompt) },
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surface,
                        border = spatialSpecularBorder(),
                        tonalElevation = 0.dp,
                    ) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = colors.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }

        if (latestTask != null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(strings.recentTitle)
                SpatialGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onOpenTaskDetail(latestTask.id) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = formatTaskGoalDisplay(latestTask.goal),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = colors.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TaskStatusBadge(status = latestTask.status)
                                Text(
                                    text = "· ${strings.stepProgressShort(latestTask.stepCount, latestTask.maxSteps)}",
                                    style = MonoCaption,
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = strings.viewTaskDetails,
                            tint = colors.inkTertiary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
