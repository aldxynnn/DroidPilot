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
import com.aldxynnnn.droidpilot.ui.components.SpatialGlassSurface
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.util.DevicePermissionsState

@Composable
internal fun SystemAssistantSettingsSection(
    permissions: DevicePermissionsState,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenDefaultAssistant: () -> Unit,
    onTestOverlay: () -> Unit,
    onPreviewFloatingHud: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val strings = DroidPilotTheme.strings

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(strings.androidPermissionsSection)
        SpatialGlassSurface(modifier = Modifier.fillMaxWidth()) {
            SystemActionRow(
                title = strings.accessibilityServiceTitle,
                subtitle = strings.accessibilityServiceDesc,
                statusLabel = if (permissions.accessibilityEnabled) strings.onLabel else strings.offLabel,
                statusPositive = permissions.accessibilityEnabled,
                onClick = onOpenAccessibility,
            )
            HorizontalDivider(color = colors.hairline, modifier = Modifier.padding(horizontal = 16.dp))
            SystemActionRow(
                title = strings.overlayPermissionTitle,
                subtitle = strings.overlayPermissionDesc,
                statusLabel = if (permissions.overlayGranted) strings.onLabel else strings.offLabel,
                statusPositive = permissions.overlayGranted,
                onClick = onOpenOverlay,
            )
            HorizontalDivider(color = colors.hairline, modifier = Modifier.padding(horizontal = 16.dp))
            SystemActionRow(
                title = strings.defaultAssistantTitle,
                subtitle = strings.defaultAssistantDesc,
                statusLabel = if (permissions.isDefaultAssistant) strings.activeLabel else strings.notSetLabel,
                statusPositive = permissions.isDefaultAssistant,
                onClick = onOpenDefaultAssistant,
            )
            HorizontalDivider(color = colors.hairline, modifier = Modifier.padding(horizontal = 16.dp))
            SimpleChevronRow(
                title = strings.previewFloatingHudTitle,
                subtitle = strings.previewFloatingHudDesc,
                onClick = onPreviewFloatingHud,
            )
            HorizontalDivider(color = colors.hairline, modifier = Modifier.padding(horizontal = 16.dp))
            SimpleChevronRow(
                title = strings.previewOverlayTitle,
                subtitle = strings.previewOverlayDesc,
                onClick = onTestOverlay,
            )
        }
    }
}

@Composable
private fun SimpleChevronRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val colors = DroidPilotTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = colors.inkPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkSecondary,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.inkTertiary,
            modifier = Modifier.size(18.dp),
        )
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
                color = colors.inkPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkSecondary,
            )
        }
        Text(
            text = statusLabel,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = if (statusPositive) colors.success else colors.inkTertiary,
        )
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.inkTertiary,
            modifier = Modifier.size(18.dp),
        )
    }
}
