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
import com.aldxynnnn.droidpilot.core.model.AppLanguage
import com.aldxynnnn.droidpilot.core.model.ThemeMode

@Immutable
data class DroidPilotExtendedColors(
    val isDark: Boolean,
    val canvas: Color,
    val canvasTop: Color,
    val canvasBottom: Color,
    val canvasDepth: Color,
    val surface: Color,
    val surfaceOpaque: Color,
    val elevated: Color,
    val elevatedOpaque: Color,
    val deepSurface: Color,
    val specularTop: Color,
    val specularMid: Color,
    val specularBottom: Color,
    val ambientShadow: Color,
    val hairline: Color,
    val borderStrong: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkTertiary: Color,
    val accent: Color,
    val brandBadge: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val accentBorder: Color,
    val opticalIce: Color,
    val opticalIceSoft: Color,
    val success: Color,
    val successSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val dangerBorder: Color,
)

private val DarkExtendedColors = DroidPilotExtendedColors(
    isDark = true,
    canvas = DarkCanvas,
    canvasTop = DarkCanvas,
    canvasBottom = DarkCanvas,
    canvasDepth = DarkCanvasDepth,
    surface = DarkGlassFill,
    surfaceOpaque = DarkSurfaceOpaque,
    elevated = DarkGlassElevated,
    elevatedOpaque = DarkElevatedOpaque,
    deepSurface = DarkGlassRecessed,
    specularTop = DarkSpecularTop,
    specularMid = DarkSpecularMid,
    specularBottom = DarkSpecularBottom,
    ambientShadow = Color(0x55000000),
    hairline = DarkHairline,
    borderStrong = DarkBorderStrong,
    inkPrimary = DarkInkPrimary,
    inkSecondary = DarkInkSecondary,
    inkTertiary = DarkInkTertiary,
    accent = PilotCobaltDark,
    brandBadge = PilotCobaltBadgeDark,
    onAccent = PilotCobaltDarkOnAccent,
    accentSoft = PilotCobaltDarkSoft,
    accentBorder = PilotCobaltDarkBorder,
    opticalIce = OpticalIceDark,
    opticalIceSoft = OpticalIceDarkSoft,
    success = SemanticSuccessDark,
    successSoft = SemanticSuccessDarkSoft,
    warning = SemanticWarnDark,
    warningSoft = SemanticWarnDarkSoft,
    danger = SemanticDangerDark,
    dangerSoft = SemanticDangerDarkSoft,
    dangerBorder = SemanticDangerDarkBorder,
)

private val LightExtendedColors = DroidPilotExtendedColors(
    isDark = false,
    canvas = LightCanvasBottom,
    canvasTop = LightCanvasTop,
    canvasBottom = LightCanvasBottom,
    canvasDepth = Color.White,
    surface = LightGlassFill,
    surfaceOpaque = LightSurfaceOpaque,
    elevated = LightGlassElevated,
    elevatedOpaque = LightElevatedOpaque,
    deepSurface = LightGlassRecessed,
    specularTop = LightSpecularTop,
    specularMid = LightSpecularMid,
    specularBottom = LightSpecularBottom,
    ambientShadow = LightAmbientShadow,
    hairline = LightHairline,
    borderStrong = LightBorderStrong,
    inkPrimary = LightInkPrimary,
    inkSecondary = LightInkSecondary,
    inkTertiary = LightInkTertiary,
    accent = PilotCobaltLight,
    brandBadge = PilotCobaltBadgeLight,
    onAccent = PilotCobaltLightOnAccent,
    accentSoft = PilotCobaltLightSoft,
    accentBorder = PilotCobaltLightBorder,
    opticalIce = OpticalIceLight,
    opticalIceSoft = OpticalIceLightSoft,
    success = SemanticSuccessLight,
    successSoft = SemanticSuccessLightSoft,
    warning = SemanticWarnLight,
    warningSoft = SemanticWarnLightSoft,
    danger = SemanticDangerLight,
    dangerSoft = SemanticDangerLightSoft,
    dangerBorder = SemanticDangerLightBorder,
)

val LocalDroidPilotColors = staticCompositionLocalOf { DarkExtendedColors }

private val DarkColorScheme = darkColorScheme(
    primary = PilotCobaltDark,
    onPrimary = PilotCobaltDarkOnAccent,
    primaryContainer = PilotCobaltDarkSoft,
    onPrimaryContainer = PilotCobaltDark,
    secondary = OpticalIceDark,
    onSecondary = DarkCanvas,
    secondaryContainer = DarkElevatedOpaque,
    onSecondaryContainer = DarkInkPrimary,
    tertiary = SemanticSuccessDark,
    onTertiary = DarkCanvas,
    background = DarkCanvas,
    onBackground = DarkInkPrimary,
    surface = DarkSurfaceOpaque,
    onSurface = DarkInkPrimary,
    surfaceVariant = DarkElevatedOpaque,
    onSurfaceVariant = DarkInkSecondary,
    surfaceContainerLowest = DarkRecessedOpaque,
    surfaceContainerLow = DarkSurfaceOpaque,
    surfaceContainer = DarkSurfaceOpaque,
    surfaceContainerHigh = DarkElevatedOpaque,
    surfaceContainerHighest = DarkElevatedOpaque,
    outline = DarkBorderStrong,
    outlineVariant = DarkHairline,
    error = SemanticDangerDark,
    onError = Color.White,
    errorContainer = SemanticDangerDarkSoft,
    onErrorContainer = SemanticDangerDark,
)

private val LightColorScheme = lightColorScheme(
    primary = PilotCobaltLight,
    onPrimary = PilotCobaltLightOnAccent,
    primaryContainer = PilotCobaltLightSoft,
    onPrimaryContainer = PilotCobaltLight,
    secondary = OpticalIceLight,
    onSecondary = Color.White,
    secondaryContainer = LightElevatedOpaque,
    onSecondaryContainer = LightInkPrimary,
    tertiary = SemanticSuccessLight,
    onTertiary = Color.White,
    background = LightCanvasBottom,
    onBackground = LightInkPrimary,
    surface = LightSurfaceOpaque,
    onSurface = LightInkPrimary,
    surfaceVariant = LightElevatedOpaque,
    onSurfaceVariant = LightInkSecondary,
    surfaceContainerLowest = LightSurfaceOpaque,
    surfaceContainerLow = LightSurfaceOpaque,
    surfaceContainer = LightElevatedOpaque,
    surfaceContainerHigh = LightElevatedOpaque,
    surfaceContainerHighest = LightRecessedOpaque,
    outline = LightBorderStrong,
    outlineVariant = LightHairline,
    error = SemanticDangerLight,
    onError = Color.White,
    errorContainer = SemanticDangerLightSoft,
    onErrorContainer = SemanticDangerLight,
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

    val strings: AppStrings
        @Composable
        get() = LocalAppStrings.current
}

@Composable
fun resolveDarkTheme(themeMode: ThemeMode): Boolean = when (themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
}

@Composable
fun DroidPilotTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    language: AppLanguage = AppLanguage.INDONESIAN,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors
    val strings = resolveStrings(language)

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

    CompositionLocalProvider(
        LocalDroidPilotColors provides extendedColors,
        LocalAppStrings provides strings,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = DroidPilotShapes,
            content = content,
        )
    }
}
