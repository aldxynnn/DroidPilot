package com.aldxynnnn.droidpilot.ui.history

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.ui.theme.StatusDanger
import com.aldxynnnn.droidpilot.ui.theme.StatusDangerContainer
import com.aldxynnnn.droidpilot.ui.theme.StatusSuccess
import com.aldxynnnn.droidpilot.ui.theme.StatusSuccessContainer
import com.aldxynnnn.droidpilot.ui.theme.StatusWarning
import com.aldxynnnn.droidpilot.ui.theme.StatusWarningContainer
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailScreen(
    viewModel: TaskDetailViewModel,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Detail & Replay Tugas") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Kembali",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        when {
            state.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            state.taskRun == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Riwayat tugas tidak ditemukan.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }

            else -> {
                val run = state.taskRun!!
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        TaskSummaryCard(run = run)
                    }

                    val finalResultText = run.summary?.takeIf { it.isNotBlank() }
                        ?: run.errorMessage?.takeIf { it.isNotBlank() }

                    if (finalResultText != null) {
                        item {
                            FinalResultCard(
                                isError = run.summary.isNullOrBlank(),
                                text = finalResultText,
                                onCopyClick = {
                                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                                    clipboard?.setPrimaryClip(
                                        ClipData.newPlainText("DroidPilot Result", finalResultText),
                                    )
                                    onShowMessage("Hasil akhir disalin ke clipboard.")
                                },
                            )
                        }
                    }

                    item {
                        Text(
                            text = "Timeline Langkah (${state.steps.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    if (state.steps.isEmpty()) {
                        item {
                            Text(
                                text = "Belum ada langkah yang tercatat untuk tugas ini.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = state.steps,
                            key = { _, step -> step.id },
                        ) { index, step ->
                            StepTimelineRow(
                                step = step,
                                isLast = index == state.steps.lastIndex,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskSummaryCard(run: TaskRunEntity) {
    val formattedStart = DateFormat.getDateTimeInstance(
        DateFormat.SHORT,
        DateFormat.SHORT,
    ).format(Date(run.startedAt))

    val durationText = run.finishedAt?.let { finished ->
        formatDuration((finished - run.startedAt).coerceAtLeast(0L))
    } ?: "Berjalan"

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TaskStatusBadge(status = run.status)
                Text(
                    text = formattedStart,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = run.goal,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Langkah: ${run.stepCount}/${run.maxSteps} • Durasi: $durationText • Mode: ${run.modeUsed.name}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FinalResultCard(
    isError: Boolean,
    text: String,
    onCopyClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isError) {
                StatusDangerContainer.copy(alpha = 0.65f)
            } else {
                StatusSuccessContainer.copy(alpha = 0.65f)
            },
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (isError) "Catatan / Alasan Berhenti" else "Hasil Akhir",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (isError) StatusDanger else StatusSuccess,
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(
                onClick = onCopyClick,
                modifier = Modifier.align(Alignment.End),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Salin Hasil")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepTimelineRow(
    step: ActionStepEntity,
    isLast: Boolean,
) {
    val dotBg = if (step.succeeded) StatusSuccessContainer else StatusDangerContainer
    val dotFg = if (step.succeeded) StatusSuccess else StatusDanger

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxHeight(),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(dotBg),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${step.stepNumber}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = dotFg,
                )
            }
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .weight(1f)
                        .padding(vertical = 4.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }
        }

        Card(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (isLast) 0.dp else 4.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            text = step.actionType.name,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            text = "${step.durationMs} ms",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    if (step.safetyStatus != "ALLOWED") {
                        Surface(
                            color = StatusWarningContainer,
                            contentColor = StatusWarning,
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Text(
                                text = step.safetyStatus,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                if (step.thought.isNotBlank()) {
                    Text(
                        text = step.thought,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                val targetInfo = buildString {
                    step.targetLabel?.takeIf { it.isNotBlank() }?.let { append("Target: $it") }
                    step.targetNodeId?.let {
                        if (isNotEmpty()) append(" ")
                        append("(#$it)")
                    }
                }
                if (targetInfo.isNotEmpty()) {
                    Text(
                        text = targetInfo,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                step.inputText?.takeIf { it.isNotBlank() }?.let { input ->
                    Text(
                        text = "Teks: $input",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                Text(
                    text = step.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                step.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                    Text(
                        text = "Error: $err",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusDanger,
                    )
                }
            }
        }
    }
}

private fun formatDuration(durationMs: Long): String {
    return if (durationMs < 1_000L) {
        "$durationMs ms"
    } else {
        val seconds = durationMs / 1_000.0
        String.format("%.1f dtk", seconds)
    }
}
