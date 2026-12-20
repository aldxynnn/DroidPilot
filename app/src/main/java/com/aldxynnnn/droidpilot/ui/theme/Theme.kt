package com.aldxynnnn.droidpilot.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Immutable
data class DroidPilotExtendedColors(
    val isDark: Boolean,
    val cardSurface: Color,
    val elevatedSurface: Color,
    val deepSurface: Color,
    val cardBorder: Color,
    val accentCyan: Color,
    val accentSecondary: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val runningContainer: Color,
)

private val DarkExtendedColors = DroidPilotExtendedColors(
    isDark = true,
    cardSurface = DarkCardSurface,
    elevatedSurface = DarkElevatedSurface,
    deepSurface = DarkDeepSurface,
    cardBorder = DarkCardBorder,
    accentCyan = ElectricCyan,
    accentSecondary = SecondarySky,
    success = EmeraldDark,
    successContainer = EmeraldDarkContainer,
    warning = AmberDark,
    warningContainer = AmberDarkContainer,
    danger = RoseDark,
    dangerContainer = RoseDarkContainer,
    runningContainer = CyanDarkContainer,
)

private val LightExtendedColors = DroidPilotExtendedColors(
    isDark = false,
    cardSurface = LightCardSurface,
    elevatedSurface = LightElevatedSurface,
    deepSurface = LightDeepSurface,
    cardBorder = LightCardBorder,
    accentCyan = ElectricCyanLight,
    accentSecondary = SecondarySkyLight,
    success = EmeraldLight,
    successContainer = EmeraldLightContainer,
    warning = AmberLight,
    warningContainer = AmberLightContainer,
    danger = RoseLight,
    dangerContainer = RoseLightContainer,
    runningContainer = CyanLightContainer,
)

val LocalDroidPilotColors = staticCompositionLocalOf { DarkExtendedColors }

private val DarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = Color(0xFF042F49),
    primaryContainer = CyanDarkContainer,
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = SecondarySky,
    onSecondary = Color(0xFF042F49),
    secondaryContainer = Color(0xFF0C2D48),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = EmeraldDark,
    onTertiary = Color(0xFF022C22),
    background = DarkBackground,
    onBackground = DarkTextPrimary,
    surface = DarkBackground,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkElevatedSurface,
    onSurfaceVariant = DarkTextSecondary,
    surfaceContainerLowest = DarkDeepSurface,
    surfaceContainerLow = DarkCardSurface,
    surfaceContainer = DarkCardSurface,
    surfaceContainerHigh = DarkElevatedSurface,
    surfaceContainerHighest = DarkElevatedSurface,
    outline = DarkCardBorder,
    outlineVariant = DarkCardBorder,
    error = RoseDark,
    onError = Color.White,
    errorContainer = RoseDarkContainer,
    onErrorContainer = Color(0xFFFECDD3),
)

private val LightColorScheme = lightColorScheme(
    primary = ElectricCyanLight,
    onPrimary = Color.White,
    primaryContainer = CyanLightContainer,
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = SecondarySkyLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF075985),
    tertiary = EmeraldLight,
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightBackground,
    onSurface = LightTextPrimary,
    surfaceVariant = LightElevatedSurface,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = LightCardSurface,
    surfaceContainerLow = LightCardSurface,
    surfaceContainer = LightElevatedSurface,
    surfaceContainerHigh = LightElevatedSurface,
    surfaceContainerHighest = LightDeepSurface,
    outline = LightCardBorder,
    outlineVariant = LightCardBorder,
    error = RoseLight,
    onError = Color.White,
    errorContainer = RoseLightContainer,
    onErrorContainer = Color(0xFF881337),
)

val DroidPilotShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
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
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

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
