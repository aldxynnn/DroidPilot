package com.aldxynnnn.droidpilot.util

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.aldxynnnn.droidpilot.core.accessibility.AccessibilityContract

data class DevicePermissionsState(
    val accessibilityEnabled: Boolean = false,
    val overlayGranted: Boolean = false,
) {
    val allGranted: Boolean
        get() = accessibilityEnabled && overlayGranted
}

object PermissionChecker {
    fun readState(context: Context): DevicePermissionsState {
        return DevicePermissionsState(
            accessibilityEnabled = isAccessibilityServiceEnabled(context),
            overlayGranted = isOverlayPermissionGranted(context),
        )
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getInt(
            context.contentResolver,
            Settings.Secure.ACCESSIBILITY_ENABLED,
            0,
        )
        if (enabled != 1) return false

        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false

        val expectedComponent = ComponentName(
            context.packageName,
            AccessibilityContract.SERVICE_CLASS_NAME,
        )
        val expectedShortName = AccessibilityContract.SERVICE_CLASS_NAME.substringAfterLast('.')

        return enabledServices
            .split(':')
            .any { flattened ->
                val component = ComponentName.unflattenFromString(flattened)
                component == expectedComponent ||
                    (component?.packageName == context.packageName &&
                        component.className.endsWith(expectedShortName))
            }
    }

    fun isOverlayPermissionGranted(context: Context): Boolean {
        return Settings.canDrawOverlays(context)
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        launchSettingsIntent(context, intent)
    }

    fun openOverlaySettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
        if (!launchSettingsIntent(context, intent)) {
            launchSettingsIntent(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
        }
    }

    private fun launchSettingsIntent(context: Context, intent: Intent): Boolean {
        return runCatching {
            if (context !is Activity) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.isSuccess
    }
}
