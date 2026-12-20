package com.aldxynnnn.droidpilot.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Immutable
data class DroidPilotExtendedColors(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val elevated: Color,
    val deepSurface: Color,
    val hairline: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val success: Color,
    val successSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
)

private val DarkExtendedColors = DroidPilotExtendedColors(
    isDark = true,
    canvas = DarkCanvas,
    surface = DarkSurface,
    elevated = DarkElevated,
    deepSurface = DarkDeep,
    hairline = DarkHairline,
    accent = TerracottaDark,
    onAccent = TerracottaDarkOnAccent,
    accentSoft = TerracottaDarkSoft,
    success = ReadyDark,
    successSoft = ReadyDarkSoft,
    warning = WarnDark,
    warningSoft = WarnDarkSoft,
    danger = DangerDark,
    dangerSoft = DangerDarkSoft,
)

private val LightExtendedColors = DroidPilotExtendedColors(
    isDark = false,
    canvas = LightCanvas,
    surface = LightSurface,
    elevated = LightElevated,
    deepSurface = LightDeep,
    hairline = LightHairline,
    accent = TerracottaLight,
    onAccent = TerracottaLightOnAccent,
    accentSoft = TerracottaLightSoft,
    success = ReadyLight,
    successSoft = ReadyLightSoft,
    warning = WarnLight,
    warningSoft = WarnLightSoft,
    danger = DangerLight,
    dangerSoft = DangerLightSoft,
)

val LocalDroidPilotColors = staticCompositionLocalOf { DarkExtendedColors }

private val DarkColorScheme = darkColorScheme(
    primary = TerracottaDark,
    onPrimary = TerracottaDarkOnAccent,
    primaryContainer = TerracottaDarkSoft,
    onPrimaryContainer = TerracottaDark,
    secondary = DarkInkSecondary,
    onSecondary = DarkCanvas,
    secondaryContainer = DarkElevated,
    onSecondaryContainer = DarkInkPrimary,
    tertiary = ReadyDark,
    onTertiary = DarkCanvas,
    background = DarkCanvas,
    onBackground = DarkInkPrimary,
    surface = DarkSurface,
    onSurface = DarkInkPrimary,
    surfaceVariant = DarkElevated,
    onSurfaceVariant = DarkInkSecondary,
    surfaceContainerLowest = DarkDeep,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = DarkElevated,
    surfaceContainerHighest = DarkElevated,
    outline = DarkHairline,
    outlineVariant = DarkHairline,
    error = DangerDark,
    onError = Color.White,
    errorContainer = DangerDarkSoft,
    onErrorContainer = DangerDark,
)

private val LightColorScheme = lightColorScheme(
    primary = TerracottaLight,
    onPrimary = TerracottaLightOnAccent,
    primaryContainer = TerracottaLightSoft,
    onPrimaryContainer = TerracottaLight,
    secondary = LightInkSecondary,
    onSecondary = Color.White,
    secondaryContainer = LightElevated,
    onSecondaryContainer = LightInkPrimary,
    tertiary = ReadyLight,
    onTertiary = Color.White,
    background = LightCanvas,
    onBackground = LightInkPrimary,
    surface = LightSurface,
    onSurface = LightInkPrimary,
    surfaceVariant = LightElevated,
    onSurfaceVariant = LightInkSecondary,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightSurface,
    surfaceContainer = LightElevated,
    surfaceContainerHigh = LightElevated,
    surfaceContainerHighest = LightDeep,
    outline = LightHairline,
    outlineVariant = LightHairline,
    error = DangerLight,
    onError = Color.White,
    errorContainer = DangerLightSoft,
    onErrorContainer = DangerLight,
)

val DroidPilotShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

object DroidPilotTheme {
    val colors: DroidPilotExtendedColors
        @Composable
        get() = LocalDroidPilotColors.current
}

@Composable
fun DroidPilotTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalDroidPilotColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = DroidPilotShapes,
            content = content,
        )
    }
}
