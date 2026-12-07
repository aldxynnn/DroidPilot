package com.aldxynnnn.droidpilot.ui.history

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aldxynnnn.droidpilot.core.data.local.entity.ActionStepEntity
import com.aldxynnnn.droidpilot.core.data.local.entity.TaskRunEntity
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.ui.components.DroidPilotCard
import com.aldxynnnn.droidpilot.ui.components.TaskStatusBadge
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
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
    val colors = DroidPilotTheme.colors

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = "Detail & Replay Tugas",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Kembali",
                            )
                        }
                    },
                )
                HorizontalDivider(color = colors.cardBorder)
            }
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
                    CircularProgressIndicator(color = colors.accentCyan)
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
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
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
                                    runCatching {
                                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                                        clipboard?.setPrimaryClip(
                                            ClipData.newPlainText("DroidPilot Result", finalResultText),
                                        )
                                    }
                                    onShowMessage("Hasil akhir disalin ke clipboard.")
                                },
                            )
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Timeline Langkah (${state.steps.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskSummaryCard(run: TaskRunEntity) {
    val formattedStart = DateFormat.getDateTimeInstance(
        DateFormat.SHORT,
        DateFormat.SHORT,
    ).format(Date(run.startedAt))

    val durationText = run.finishedAt?.let { finished ->
        formatDuration((finished - run.startedAt).coerceAtLeast(0L))
    } ?: "Berjalan"

    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                fontWeight = FontWeight.Bold,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DetailStatChip(text = "${run.stepCount}/${run.maxSteps} langkah")
                DetailStatChip(text = durationText)
                DetailStatChip(text = formatLlmModeLabel(run.modeUsed))
            }
        }
    }
}

@Composable
private fun DetailStatChip(text: String) {
    Surface(
        color = DroidPilotTheme.colors.elevatedSurface,
        shape = RoundedCornerShape(8.dp),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FinalResultCard(
    isError: Boolean,
    text: String,
    onCopyClick: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val accent = if (isError) colors.danger else colors.success
    val container = if (isError) colors.dangerContainer else colors.successContainer

    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = container.copy(alpha = 0.45f),
        borderColor = accent.copy(alpha = 0.45f),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (isError) "Catatan / Alasan Berhenti" else "Hasil Akhir",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = accent,
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(
                onClick = onCopyClick,
                border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                modifier = Modifier.align(Alignment.End),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = accent,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Salin Hasil", color = accent)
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
    val colors = DroidPilotTheme.colors
    val dotBg = if (step.succeeded) colors.successContainer else colors.dangerContainer
    val dotFg = if (step.succeeded) colors.success else colors.danger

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
            Surface(
                modifier = Modifier.size(30.dp),
                shape = CircleShape,
                color = dotBg,
                border = BorderStroke(1.dp, dotFg.copy(alpha = 0.45f)),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "${step.stepNumber}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = dotFg,
                    )
                }
            }
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .weight(1f)
                        .padding(vertical = 4.dp)
                        .clip(CircleShape)
                        .background(colors.cardBorder),
                )
            }
        }

        DroidPilotCard(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (isLast) 0.dp else 6.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Surface(
                        color = colors.runningContainer,
                        contentColor = colors.accentCyan,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = step.actionType.name,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Surface(
                        color = colors.elevatedSurface,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = "${step.durationMs} ms",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (step.safetyStatus != "ALLOWED") {
                        Surface(
                            color = colors.warningContainer,
                            contentColor = colors.warning,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = formatSafetyStatusLabel(step.safetyStatus),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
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
                    Surface(
                        color = colors.deepSurface,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = "Input: $input",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.accentCyan,
                        )
                    }
                }

                Text(
                    text = step.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                step.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                    Surface(
                        color = colors.dangerContainer.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Kendala: $err",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.danger,
                        )
                    }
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

private fun formatLlmModeLabel(mode: LlmMode): String = when (mode) {
    LlmMode.MANAGED_PROXY -> "Managed Proxy"
    LlmMode.BYOK_GEMINI -> "BYOK Gemini"
    LlmMode.BYOK_OPENAI_COMPATIBLE -> "BYOK OpenAI"
}

private fun formatSafetyStatusLabel(status: String): String = when (status) {
    "CONFIRMED_BY_USER" -> "Dikonfirmasi"
    "CONFIRMED_KEYWORD_GATE" -> "Safety Gate OK"
    "FAST_LOCAL_NORMALIZER" -> "Fast Local • Launch"
    "FAST_LOCAL_POPUP" -> "Fast Local • Pop-up"
    "COPILOT_GUIDE" -> "Co-Pilot AR"
    "BLOCKED", "BLOCKED_APP", "BLOCKED_BY_SAFETY" -> "Diblokir"
    "BLOCKED_STUCK" -> "Stuck Guard"
    "NEEDS_CONFIRMATION" -> "Perlu Konfirmasi"
    else -> status
}
