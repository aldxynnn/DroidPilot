package com.aldxynnnn.droidpilot.ui.commandhub

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.ui.components.DroidPilotCard
import com.aldxynnnn.droidpilot.ui.components.StatusPill
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CommandHubHeader(
    mode: LlmMode,
    modelName: String,
    useMockAiInDebug: Boolean,
    remainingDailyQuota: Int?,
    accessibilityEnabled: Boolean,
    overlayGranted: Boolean,
    onBadgeClick: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenInspector: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val allPermissionsReady = accessibilityEnabled && overlayGranted
    var expandPermissions by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.runningContainer,
                    border = BorderStroke(1.dp, colors.accentCyan.copy(alpha = 0.35f)),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = colors.accentCyan,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column {
                    Text(
                        text = "DroidPilot",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Agen Eksekusi UI Android",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                onClick = onOpenInspector,
                modifier = Modifier.size(40.dp),
                shape = RoundedCornerShape(12.dp),
                color = colors.cardSurface,
                border = BorderStroke(1.dp, colors.cardBorder),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.BugReport,
                        contentDescription = "Live UI Tree Inspector",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val quotaLabel = when {
                useMockAiInDebug -> "Mock AI • Offline Debug"
                mode == LlmMode.MANAGED_PROXY -> {
                    val q = remainingDailyQuota?.let { "$it/${maxOf(50, it)}" } ?: "50/hari"
                    "Proxy • Sisa $q"
                }
                else -> "BYOK • $modelName"
            }

            Surface(
                onClick = onBadgeClick,
                shape = CircleShape,
                color = colors.cardSurface,
                border = BorderStroke(1.dp, colors.cardBorder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.accentCyan),
                    )
                    Text(
                        text = quotaLabel,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (allPermissionsReady) {
                Surface(
                    onClick = { expandPermissions = !expandPermissions },
                    shape = CircleShape,
                    color = colors.successContainer,
                    contentColor = colors.success,
                    border = BorderStroke(1.dp, colors.success.copy(alpha = 0.3f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Sistem Siap",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Icon(
                            imageVector = if (expandPermissions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = !allPermissionsReady || expandPermissions) {
            PermissionsActionCard(
                accessibilityEnabled = accessibilityEnabled,
                overlayGranted = overlayGranted,
                onOpenAccessibility = onOpenAccessibility,
                onOpenOverlay = onOpenOverlay,
            )
        }
    }
}

@Composable
private fun PermissionsActionCard(
    accessibilityEnabled: Boolean,
    overlayGranted: Boolean,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val allReady = accessibilityEnabled && overlayGranted
    val borderColor = if (allReady) colors.cardBorder else colors.warning.copy(alpha = 0.55f)

    DroidPilotCard(
        modifier = Modifier.fillMaxWidth(),
        borderColor = borderColor,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!allReady) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = colors.warning,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Aktifkan izin sistem agar DroidPilot dapat berjalan",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.warning,
                    )
                }
            }

            CompactPermissionRow(
                icon = Icons.Rounded.AccessibilityNew,
                title = "Accessibility Service",
                granted = accessibilityEnabled,
                onActionClick = onOpenAccessibility,
            )
            HorizontalDivider(color = colors.cardBorder)
            CompactPermissionRow(
                icon = Icons.Rounded.Layers,
                title = "Display Over Other Apps",
                granted = overlayGranted,
                onActionClick = onOpenOverlay,
            )
        }
    }
}

@Composable
private fun CompactPermissionRow(
    icon: ImageVector,
    title: String,
    granted: Boolean,
    onActionClick: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (granted) colors.success else colors.warning,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        StatusPill(
            label = if (granted) "Aktif" else "Belum Aktif",
            containerColor = if (granted) colors.successContainer else colors.warningContainer,
            contentColor = if (granted) colors.success else colors.warning,
        )
        Surface(
            onClick = onActionClick,
            shape = RoundedCornerShape(10.dp),
            color = if (granted) colors.elevatedSurface else colors.accentCyan.copy(alpha = 0.15f),
            border = BorderStroke(
                1.dp,
                if (granted) colors.cardBorder else colors.accentCyan.copy(alpha = 0.4f),
            ),
        ) {
            Text(
                text = if (granted) "Atur" else "Aktifkan",
                style = MaterialTheme.typography.labelSmall,
                color = if (granted) MaterialTheme.colorScheme.onSurfaceVariant else colors.accentCyan,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}
