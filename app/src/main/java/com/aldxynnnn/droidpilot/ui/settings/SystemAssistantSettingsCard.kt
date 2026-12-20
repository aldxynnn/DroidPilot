package com.aldxynnnn.droidpilot.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.ui.components.SectionLabel
import com.aldxynnnn.droidpilot.ui.components.StatusPill
import com.aldxynnnn.droidpilot.ui.components.SurfaceGroup
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.DevicePermissionsState

@Composable
internal fun SystemAssistantSettingsSection(
    permissions: DevicePermissionsState,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenDefaultAssistant: () -> Unit,
    onTestOverlay: () -> Unit,
) {
    val colors = DroidPilotTheme.colors

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("System & Assistant")
        SurfaceGroup(modifier = Modifier.fillMaxWidth()) {
            SystemActionRow(
                title = "Accessibility Service",
                subtitle = "Reads UI tree and executes gestures",
                statusLabel = if (permissions.accessibilityEnabled) "On" else "Off",
                statusPositive = permissions.accessibilityEnabled,
                onClick = onOpenAccessibility,
            )
            HorizontalDivider(color = colors.hairline, modifier = Modifier.padding(horizontal = 16.dp))
            SystemActionRow(
                title = "Display Over Other Apps",
                subtitle = "Shows the Floating HUD and Stop button",
                statusLabel = if (permissions.overlayGranted) "On" else "Off",
                statusPositive = permissions.overlayGranted,
                onClick = onOpenOverlay,
            )
            HorizontalDivider(color = colors.hairline, modifier = Modifier.padding(horizontal = 16.dp))
            SystemActionRow(
                title = "Default Digital Assistant",
                subtitle = "Trigger from Home/Power hold or Quick Settings tile",
                statusLabel = if (permissions.isDefaultAssistant) "Active" else "Not set",
                statusPositive = permissions.isDefaultAssistant,
                onClick = onOpenDefaultAssistant,
            )
            HorizontalDivider(color = colors.hairline, modifier = Modifier.padding(horizontal = 16.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onTestOverlay)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Preview assistant overlay",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Open the quick voice & text command sheet",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun SystemActionRow(
    title: String,
    subtitle: String,
    statusLabel: String,
    statusPositive: Boolean,
    onClick: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        StatusPill(
            label = statusLabel,
            containerColor = if (statusPositive) colors.successSoft else colors.elevated,
            contentColor = if (statusPositive) colors.success else MaterialTheme.colorScheme.onSurfaceVariant,
            dotColor = if (statusPositive) colors.success else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}
