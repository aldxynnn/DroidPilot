package com.aldxynnnn.droidpilot.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.model.AppLanguage
import com.aldxynnnn.droidpilot.core.model.TaskStatus
import com.aldxynnnn.droidpilot.ui.components.SectionLabel
import com.aldxynnnn.droidpilot.ui.components.SpatialGlassSurface
import com.aldxynnnn.droidpilot.ui.components.SpatialSegmentedControl
import com.aldxynnnn.droidpilot.ui.components.formatTaskGoalDisplay
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class HistoryFilter {
    ALL,
    COMPLETED,
    STOPPED_OR_FAILED,
}

@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel,
    onTaskClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val taskRuns by viewModel.taskRuns.collectAsStateWithLifecycle()
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings
    val isIndo = strings.language == AppLanguage.INDONESIAN

    var activeFilter by rememberSaveable { mutableStateOf(HistoryFilter.ALL) }

    val filteredRuns = remember(taskRuns, activeFilter) {
        when (activeFilter) {
            HistoryFilter.ALL -> taskRuns
            HistoryFilter.COMPLETED -> taskRuns.filter { it.status == TaskStatus.DONE }
            HistoryFilter.STOPPED_OR_FAILED -> taskRuns.filter {
                it.status == TaskStatus.CANCELLED ||
                    it.status == TaskStatus.FAILED ||
                    it.status == TaskStatus.BLOCKED_BY_SAFETY
            }
        }
    }

    val groupedByDay = remember(filteredRuns, isIndo) {
        groupRunsByDateLabel(filteredRuns, isIndo)
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 14.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = strings.historyTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.inkPrimary,
                )
                Text(
                    text = if (taskRuns.isEmpty()) {
                        strings.historyEmptySubtitle
                    } else {
                        strings.historyRunsCount(taskRuns.size)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary,
                )
            }

            if (taskRuns.isNotEmpty()) {
                SpatialSegmentedControl(
                    options = listOf(
                        HistoryFilter.ALL to if (isIndo) "Semua" else "All",
                        HistoryFilter.COMPLETED to strings.statusCompleted,
                        HistoryFilter.STOPPED_OR_FAILED to if (isIndo) "Terhenti" else "Stopped",
                    ),
                    selected = activeFilter,
                    onSelect = { activeFilter = it },
                )
            }
        }

        if (taskRuns.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                SpatialGlassSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(30.dp),
                        )
                        Text(
                            text = strings.historyEmptyTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.inkPrimary,
                        )
                        Text(
                            text = strings.historyEmptyBody,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.inkSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else if (filteredRuns.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (isIndo) "Tidak ada riwayat di kategori ini." else "No runs in this filter yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.inkSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                groupedByDay.forEach { (dateHeader, runsInDay) ->
                    item(key = "group_$dateHeader") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionLabel(dateHeader)
                            SpatialGlassSurface(modifier = Modifier.fillMaxWidth()) {
                                runsInDay.forEachIndexed { index, run ->
                                    HistoryRow(
                                        run = run,
                                        onClick = { onTaskClick(run.id) },
                                    )
                                    if (index < runsInDay.lastIndex) {
                                        HorizontalDivider(
                                            color = colors.hairline,
                                            modifier = Modifier.padding(start = 62.dp, end = 16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(
    run: TaskRunEntity,
    onClick: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings

    val (iconVector, iconBg, iconTint, statusText) = when (run.status) {
        TaskStatus.DONE -> Quad(Icons.Rounded.Check, colors.successSoft, colors.success, strings.statusCompleted)
        TaskStatus.RUNNING -> Quad(Icons.Rounded.PlayArrow, colors.accentSoft, colors.accent, strings.statusRunning)
        TaskStatus.CANCELLED -> Quad(Icons.Rounded.Stop, colors.warningSoft, colors.warning, strings.statusStopped)
        TaskStatus.FAILED -> Quad(Icons.Rounded.ErrorOutline, colors.dangerSoft, colors.danger, strings.statusFailed)
        TaskStatus.BLOCKED_BY_SAFETY -> Quad(Icons.Rounded.ErrorOutline, colors.dangerSoft, colors.danger, strings.statusBlocked)
    }

    val timeLabel = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(run.startedAt))
    val stepMeta = if (run.status == TaskStatus.DONE) {
        strings.stepsCount(run.stepCount)
    } else {
        strings.stepProgressShort(run.stepCount, run.maxSteps)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Calm circular status glyph — instantly scannable without noisy pill badges
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(iconBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = iconVector,
                contentDescription = statusText,
                tint = iconTint,
                modifier = Modifier.size(17.dp),
            )
        }

        // Strictly 2 clean lines: title + concise unified metadata
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = formatTaskGoalDisplay(run.goal),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "$statusText · $stepMeta · $timeLabel",
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = strings.viewTaskDetails,
            tint = colors.inkTertiary,
            modifier = Modifier.size(18.dp),
        )
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

private fun groupRunsByDateLabel(
    runs: List<TaskRunEntity>,
    isIndo: Boolean,
): List<Pair<String, List<TaskRunEntity>>> {
    if (runs.isEmpty()) return emptyList()
    val todayCal = Calendar.getInstance()
    val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    val locale = if (isIndo) Locale.forLanguageTag("id-ID") else Locale.US
    val dateFmt = SimpleDateFormat("d MMM yyyy", locale)

    val ordered = LinkedHashMap<String, MutableList<TaskRunEntity>>()
    for (run in runs) {
        val runCal = Calendar.getInstance().apply { timeInMillis = run.startedAt }
        val label = when {
            isSameDay(runCal, todayCal) -> if (isIndo) "Hari ini" else "Today"
            isSameDay(runCal, yesterdayCal) -> if (isIndo) "Kemarin" else "Yesterday"
            else -> dateFmt.format(Date(run.startedAt))
        }
        ordered.getOrPut(label) { mutableListOf() }.add(run)
    }
    return ordered.entries.map { it.key to it.value }
}

private fun isSameDay(a: Calendar, b: Calendar): Boolean =
    a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
        a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
