package com.aldxynnnn.droidpilot.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

enum class LivingCoreMode {
    STANDBY,
    SETUP_REQUIRED,
    LISTENING,
    RUNNING_LOCAL,
    RUNNING_AI,
    WARNING,
    SUCCESS,
    ERROR,
}

/**
 * Interactive sculptural optical glass ring centerpiece for DroidPilot.
 *
 * Uses Pilot Cobalt + Optical Ice refraction (zero purple gradients), continuous physical
 * specular light orbit across the frosted lens bevel, tactile spring press + ripple on tap,
 * and 60fps multi-layered silk wave ribbons during voice listening or live agent execution.
 */
@Composable
fun LivingGlassCore(
    mode: LivingCoreMode,
    amplitude: Float = 0f,
    onTap: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    height: Dp = 178.dp,
) {
    val colors = DroidPilotTheme.colors
    val isDark = colors.isDark
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var isPressed by remember { mutableStateOf(false) }
    val rippleProgress = remember { Animatable(1f) }

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "corePressScale",
    )

    val isWaveActive = mode == LivingCoreMode.LISTENING ||
        mode == LivingCoreMode.RUNNING_LOCAL ||
        mode == LivingCoreMode.RUNNING_AI

    val waveIntensity by animateFloatAsState(
        targetValue = if (isWaveActive) 1f else 0f,
        animationSpec = tween(durationMillis = 460, easing = FastOutSlowInEasing),
        label = "livingCoreWaveIntensity",
    )

    val smoothAmplitude by animateFloatAsState(
        targetValue = when (mode) {
            LivingCoreMode.LISTENING -> amplitude.coerceIn(0.22f, 1f)
            LivingCoreMode.RUNNING_AI -> 0.72f
            LivingCoreMode.RUNNING_LOCAL -> 0.52f
            else -> 0.08f
        },
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "livingCoreAmplitude",
    )

    val infiniteTransition = rememberInfiniteTransition(label = "livingCoreMotion")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "silkWavePhase",
    )
    // Smooth directional specular orbit catching the glass bevel like a real camera lens
    val orbitAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9_600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "opticalOrbitAngle",
    )
    val breathe by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3_800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "coreBreathe",
    )

    val targetPrimary = when (mode) {
        LivingCoreMode.WARNING -> colors.warning
        LivingCoreMode.ERROR -> colors.danger
        LivingCoreMode.SUCCESS, LivingCoreMode.RUNNING_LOCAL -> colors.success
        else -> colors.accent
    }
    val targetSecondary = when (mode) {
        LivingCoreMode.WARNING -> colors.warning.copy(alpha = 0.75f)
        LivingCoreMode.ERROR -> colors.danger.copy(alpha = 0.75f)
        LivingCoreMode.SUCCESS, LivingCoreMode.RUNNING_LOCAL -> colors.opticalIce
        else -> colors.opticalIce
    }

    val primaryGlow by animateColorAsState(
        targetValue = targetPrimary,
        animationSpec = tween(durationMillis = 360),
        label = "corePrimaryTone",
    )
    val secondaryGlow by animateColorAsState(
        targetValue = targetSecondary,
        animationSpec = tween(durationMillis = 360),
        label = "coreSecondaryTone",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .pointerInput(onTap) {
                if (onTap != null) {
                    detectTapGestures(
                        onPress = {
                            isPressed = true
                            val released = tryAwaitRelease()
                            isPressed = false
                            if (released) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                scope.launch {
                                    rippleProgress.snapTo(0f)
                                    rippleProgress.animateTo(
                                        targetValue = 1f,
                                        animationSpec = tween(durationMillis = 620, easing = FastOutSlowInEasing),
                                    )
                                }
                                onTap()
                            }
                        },
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                },
        ) {
            val center = Offset(size.width * 0.5f, size.height * 0.5f)
            val baseRadius = (size.minDimension * 0.34f).coerceIn(46.dp.toPx(), 60.dp.toPx())
            val breathScale = 1f + (breathe - 0.5f) * (0.022f + waveIntensity * 0.015f)
            val radius = baseRadius * breathScale
            val orbitRad = orbitAngle * (PI.toFloat() / 180f)

            // 1. Grounded ambient optical light / contact shadow
            drawAmbientOptics(
                center = center,
                radius = radius,
                isDark = isDark,
                primaryGlow = primaryGlow,
                secondaryGlow = secondaryGlow,
                waveIntensity = waveIntensity,
                breathe = breathe,
            )

            // 2. Expanding physical tap ripple ring
            val rp = rippleProgress.value
            if (rp < 0.99f) {
                val rippleRadius = radius * (1.15f + rp * 0.72f)
                drawCircle(
                    color = primaryGlow.copy(alpha = (1f - rp) * (if (isDark) 0.42f else 0.30f)),
                    radius = rippleRadius,
                    center = center,
                    style = Stroke(width = (2.2f - rp * 1.4f).dp.toPx()),
                )
            }

            // 3. Back harmonic silk wave envelopes (behind glass torus)
            if (waveIntensity > 0.01f) {
                drawHarmonicSilkWaves(
                    center = center,
                    radius = radius,
                    phase = wavePhase,
                    amplitude = smoothAmplitude,
                    intensity = waveIntensity,
                    isDark = isDark,
                    primary = primaryGlow,
                    secondary = secondaryGlow,
                    isForegroundPass = false,
                )
            }

            // 4. Sculptural Optical Glass Torus (Dark) or Crystal Pearl Lens Ring (Light)
            if (isDark) {
                drawDarkOpticalRing(
                    center = center,
                    radius = radius,
                    orbitRad = orbitRad,
                    primaryGlow = primaryGlow,
                    secondaryGlow = secondaryGlow,
                    waveIntensity = waveIntensity,
                    canvasBase = colors.canvas,
                )
            } else {
                drawLightCrystalRing(
                    center = center,
                    radius = radius,
                    orbitRad = orbitRad,
                    primaryGlow = primaryGlow,
                    secondaryGlow = secondaryGlow,
                    waveIntensity = waveIntensity,
                )
            }

            // 5. Rotating precision specular arc gliding across the outer glass bevel
            val outerR = radius * 1.17f
            val arcSweep = 56f + waveIntensity * 48f
            val arcSpeedAngle = if (isWaveActive) (orbitAngle * 2.4f) % 360f else orbitAngle
            drawArc(
                brush = Brush.sweepGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Transparent,
                        0.15f to primaryGlow.copy(alpha = if (isDark) 0.62f else 0.46f),
                        0.32f to Color.White.copy(alpha = if (isDark) 0.90f else 0.95f),
                        0.50f to secondaryGlow.copy(alpha = if (isDark) 0.55f else 0.40f),
                        0.68f to Color.Transparent,
                        1.0f to Color.Transparent,
                    ),
                    center = center,
                ),
                startAngle = arcSpeedAngle,
                sweepAngle = arcSweep,
                useCenter = false,
                topLeft = Offset(center.x - outerR, center.y - outerR),
                size = Size(outerR * 2f, outerR * 2f),
                style = Stroke(width = (1.6f + waveIntensity * 0.8f).dp.toPx(), cap = StrokeCap.Round),
            )

            // 6. Foreground luminous silk filaments weaving cleanly across the ring center
            if (waveIntensity > 0.01f) {
                drawHarmonicSilkWaves(
                    center = center,
                    radius = radius,
                    phase = wavePhase,
                    amplitude = smoothAmplitude,
                    intensity = waveIntensity,
                    isDark = isDark,
                    primary = primaryGlow,
                    secondary = secondaryGlow,
                    isForegroundPass = true,
                )
            }
        }
    }
}

private fun DrawScope.drawAmbientOptics(
    center: Offset,
    radius: Float,
    isDark: Boolean,
    primaryGlow: Color,
    secondaryGlow: Color,
    waveIntensity: Float,
    breathe: Float,
) {
    val haloRadius = radius * (2.15f + waveIntensity * 0.42f)
    if (isDark) {
        val coreAlpha = 0.14f + breathe * 0.04f + waveIntensity * 0.12f
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to primaryGlow.copy(alpha = coreAlpha),
                    0.42f to secondaryGlow.copy(alpha = coreAlpha * 0.48f),
                    0.78f to primaryGlow.copy(alpha = coreAlpha * 0.09f),
                    1.0f to Color.Transparent,
                ),
                center = center,
                radius = haloRadius,
            ),
            radius = haloRadius,
            center = center,
        )
    } else {
        // Grounded soft cool slate contact shadow beneath the crystal ring
        val shadowCenter = Offset(center.x, center.y + radius * 0.24f)
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to Color(0x240F172A),
                    0.56f to Color(0x0E0F172A),
                    1.0f to Color.Transparent,
                ),
                center = shadowCenter,
                radius = radius * 1.46f,
            ),
            radius = radius * 1.46f,
            center = shadowCenter,
        )
        // Subtle optical cobalt/ice aura
        val auraAlpha = 0.08f + breathe * 0.03f + waveIntensity * 0.12f
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to primaryGlow.copy(alpha = auraAlpha),
                    0.55f to secondaryGlow.copy(alpha = auraAlpha * 0.55f),
                    1.0f to Color.Transparent,
                ),
                center = center,
                radius = haloRadius * 0.92f,
            ),
            radius = haloRadius * 0.92f,
            center = center,
        )
    }
}

private fun DrawScope.drawDarkOpticalRing(
    center: Offset,
    radius: Float,
    orbitRad: Float,
    primaryGlow: Color,
    secondaryGlow: Color,
    waveIntensity: Float,
    canvasBase: Color,
) {
    val tubeWidth = radius * 0.34f
    val innerRadius = radius - tubeWidth * 0.5f
    val outerRadius = radius + tubeWidth * 0.5f
    val invOuter = 1f / outerRadius
    val innerStop = (innerRadius * invOuter).coerceIn(0.1f, 0.85f)
    val midStop = (radius * invOuter).coerceIn(innerStop + 0.05f, 0.94f)

    // Volumetric frosted glass torus cross-section
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to canvasBase.copy(alpha = 0.86f),
                (innerStop - 0.06f).coerceAtLeast(0.05f) to canvasBase.copy(alpha = 0.78f),
                innerStop to Color(0xFFE0F2FE).copy(alpha = 0.42f + waveIntensity * 0.14f),
                (innerStop + (midStop - innerStop) * 0.35f) to Color(0xFF93C5FD).copy(alpha = 0.24f + waveIntensity * 0.12f),
                midStop to primaryGlow.copy(alpha = 0.20f + waveIntensity * 0.22f),
                (midStop + (1f - midStop) * 0.55f) to Color(0xFFBAE6FD).copy(alpha = 0.28f + waveIntensity * 0.14f),
                0.965f to Color(0xFFF0F9FF).copy(alpha = 0.54f + waveIntensity * 0.16f),
                1.0f to Color.Transparent,
            ),
            center = center,
            radius = outerRadius,
        ),
        radius = outerRadius,
        center = center,
    )

    // Directional rotating specular sheen across the torus bevel
    val dirX = cos(orbitRad) * outerRadius * 0.95f
    val dirY = sin(orbitRad) * outerRadius * 0.95f
    drawCircle(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.38f),
                0.35f to primaryGlow.copy(alpha = 0.22f + waveIntensity * 0.24f),
                0.70f to secondaryGlow.copy(alpha = 0.16f + waveIntensity * 0.24f),
                1.0f to Color(0xFFCBD5E1).copy(alpha = 0.18f),
            ),
            start = Offset(center.x - dirX, center.y - dirY),
            end = Offset(center.x + dirX, center.y + dirY),
        ),
        radius = radius,
        center = center,
        style = Stroke(width = tubeWidth * 0.86f),
    )

    // Hollow obsidian inner aperture
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to canvasBase.copy(alpha = 0.95f),
                0.82f to canvasBase.copy(alpha = 0.84f),
                1.0f to Color.Transparent,
            ),
            center = center,
            radius = innerRadius * 0.98f,
        ),
        radius = innerRadius * 0.98f,
        center = center,
    )

    // Crisp outer optical rim
    drawCircle(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.72f),
                0.38f to primaryGlow.copy(alpha = 0.42f + waveIntensity * 0.30f),
                0.74f to secondaryGlow.copy(alpha = 0.30f + waveIntensity * 0.30f),
                1.0f to Color.White.copy(alpha = 0.34f),
            ),
            start = Offset(center.x - outerRadius, center.y - outerRadius),
            end = Offset(center.x + outerRadius, center.y + outerRadius),
        ),
        radius = outerRadius - 0.8.dp.toPx(),
        center = center,
        style = Stroke(width = 1.25.dp.toPx()),
    )

    // Delicate inner optical rim
    drawCircle(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.24f),
                0.50f to primaryGlow.copy(alpha = 0.26f + waveIntensity * 0.24f),
                1.0f to Color.White.copy(alpha = 0.56f),
            ),
            start = Offset(center.x - innerRadius, center.y - innerRadius),
            end = Offset(center.x + innerRadius, center.y + innerRadius),
        ),
        radius = innerRadius + 0.6.dp.toPx(),
        center = center,
        style = Stroke(width = 1.0.dp.toPx()),
    )
}

private fun DrawScope.drawLightCrystalRing(
    center: Offset,
    radius: Float,
    orbitRad: Float,
    primaryGlow: Color,
    secondaryGlow: Color,
    waveIntensity: Float,
) {
    val outerRadius = radius * 1.16f
    val dirX = cos(orbitRad) * outerRadius * 0.92f
    val dirY = sin(orbitRad) * outerRadius * 0.92f

    // Translucent pearl crystal lens sphere (zero purple/lavender)
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.97f),
                0.56f to Color(0xFFF3F7FD).copy(alpha = 0.90f),
                0.80f to Color(0xFFDBEAFE).copy(alpha = 0.72f),
                0.93f to Color(0xFFE0F2FE).copy(alpha = 0.76f),
                1.0f to Color.White.copy(alpha = 0.94f),
            ),
            center = Offset(center.x - outerRadius * 0.14f, center.y - outerRadius * 0.16f),
            radius = outerRadius * 1.18f,
        ),
        radius = outerRadius,
        center = center,
    )

    // Rotating Pilot Cobalt + Ice Cyan optical caustic refraction ring
    drawCircle(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.88f),
                0.32f to primaryGlow.copy(alpha = 0.22f + waveIntensity * 0.18f),
                0.68f to secondaryGlow.copy(alpha = 0.22f + waveIntensity * 0.18f),
                1.0f to Color(0xFFBAE6FD).copy(alpha = 0.48f),
            ),
            start = Offset(center.x - dirX, center.y - dirY),
            end = Offset(center.x + dirX, center.y + dirY),
        ),
        radius = outerRadius * 0.88f,
        center = center,
        style = Stroke(width = outerRadius * 0.24f),
    )

    // Luminous inner pearl dome
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.96f),
                0.72f to Color(0xFFF8FAFC).copy(alpha = 0.84f),
                1.0f to Color.Transparent,
            ),
            center = center,
            radius = outerRadius * 0.74f,
        ),
        radius = outerRadius * 0.74f,
        center = center,
    )

    // Top-left optical lens specular glint
    val glintCenter = Offset(center.x - outerRadius * 0.34f, center.y - outerRadius * 0.36f)
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.96f),
                0.55f to Color.White.copy(alpha = 0.42f),
                1.0f to Color.Transparent,
            ),
            center = glintCenter,
            radius = outerRadius * 0.42f,
        ),
        radius = outerRadius * 0.42f,
        center = glintCenter,
    )

    // Crisp crystal outer rim
    drawCircle(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to Color.White,
                0.45f to primaryGlow.copy(alpha = 0.38f + waveIntensity * 0.22f),
                0.78f to secondaryGlow.copy(alpha = 0.32f + waveIntensity * 0.22f),
                1.0f to Color(0x360F172A),
            ),
            start = Offset(center.x - outerRadius, center.y - outerRadius),
            end = Offset(center.x + outerRadius, center.y + outerRadius),
        ),
        radius = outerRadius - 0.75.dp.toPx(),
        center = center,
        style = Stroke(width = 1.5.dp.toPx()),
    )
}

private fun DrawScope.drawHarmonicSilkWaves(
    center: Offset,
    radius: Float,
    phase: Float,
    amplitude: Float,
    intensity: Float,
    isDark: Boolean,
    primary: Color,
    secondary: Color,
    isForegroundPass: Boolean,
) {
    val width = size.width
    val samples = 68
    val maxWaveHeight = radius * (0.48f + amplitude * 0.44f) * intensity
    val blend = if (isDark) BlendMode.Screen else BlendMode.SrcOver

    if (!isForegroundPass) {
        drawWaveEnvelope(
            center = center,
            width = width,
            samples = samples,
            maxWaveHeight = maxWaveHeight * 1.04f,
            phase = phase,
            frequency = 2.6f,
            phaseOffset = 0.0f,
            brush = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    0.18f to primary.copy(alpha = (if (isDark) 0.28f else 0.20f) * intensity),
                    0.50f to primary.copy(alpha = (if (isDark) 0.44f else 0.28f) * intensity),
                    0.82f to secondary.copy(alpha = (if (isDark) 0.34f else 0.22f) * intensity),
                    1.0f to Color.Transparent,
                ),
            ),
            blendMode = blend,
        )
        drawWaveEnvelope(
            center = center,
            width = width,
            samples = samples,
            maxWaveHeight = maxWaveHeight * 0.84f,
            phase = -phase * 1.25f,
            frequency = 3.2f,
            phaseOffset = 1.4f,
            brush = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    0.22f to secondary.copy(alpha = (if (isDark) 0.26f else 0.16f) * intensity),
                    0.50f to secondary.copy(alpha = (if (isDark) 0.36f else 0.24f) * intensity),
                    0.78f to primary.copy(alpha = (if (isDark) 0.24f else 0.16f) * intensity),
                    1.0f to Color.Transparent,
                ),
            ),
            blendMode = blend,
        )
    } else {
        drawWaveLine(
            center = center,
            width = width,
            samples = samples,
            maxWaveHeight = maxWaveHeight * 0.72f,
            phase = phase * 1.1f,
            frequency = 2.8f,
            phaseOffset = 0.35f,
            strokeWidth = 1.8.dp.toPx(),
            brush = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    0.16f to primary.copy(alpha = 0.74f * intensity),
                    0.50f to Color.White.copy(alpha = (if (isDark) 0.92f else 0.86f) * intensity),
                    0.84f to secondary.copy(alpha = 0.74f * intensity),
                    1.0f to Color.Transparent,
                ),
            ),
            blendMode = blend,
        )
        drawWaveLine(
            center = center,
            width = width,
            samples = samples,
            maxWaveHeight = maxWaveHeight * 0.46f,
            phase = -phase * 1.4f,
            frequency = 3.6f,
            phaseOffset = 2.1f,
            strokeWidth = 1.2.dp.toPx(),
            brush = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    0.24f to secondary.copy(alpha = 0.56f * intensity),
                    0.50f to primary.copy(alpha = 0.84f * intensity),
                    0.76f to primary.copy(alpha = 0.52f * intensity),
                    1.0f to Color.Transparent,
                ),
            ),
            blendMode = blend,
        )
    }
}

private fun DrawScope.drawWaveEnvelope(
    center: Offset,
    width: Float,
    samples: Int,
    maxWaveHeight: Float,
    phase: Float,
    frequency: Float,
    phaseOffset: Float,
    brush: Brush,
    blendMode: BlendMode,
) {
    val path = Path()
    for (i in 0..samples) {
        val t = i.toFloat() / samples.toFloat()
        val x = t * width
        val env = gaussianEnvelope(t)
        val yOffset = (
            sin(t * frequency * 2f * PI + phase + phaseOffset).toFloat() * 0.65f +
                sin(t * (frequency * 1.7f) * 2f * PI - phase * 0.8f).toFloat() * 0.35f
            ) * maxWaveHeight * env
        val topY = center.y - abs(yOffset) * 0.92f - maxWaveHeight * 0.14f * env
        if (i == 0) path.moveTo(x, topY) else path.lineTo(x, topY)
    }
    for (i in samples downTo 0) {
        val t = i.toFloat() / samples.toFloat()
        val x = t * width
        val env = gaussianEnvelope(t)
        val yOffset = (
            sin(t * frequency * 2f * PI + phase + phaseOffset + 0.6f).toFloat() * 0.65f +
                sin(t * (frequency * 1.7f) * 2f * PI - phase * 0.8f).toFloat() * 0.35f
            ) * maxWaveHeight * env
        val bottomY = center.y + abs(yOffset) * 0.92f + maxWaveHeight * 0.14f * env
        path.lineTo(x, bottomY)
    }
    path.close()
    drawPath(path = path, brush = brush, blendMode = blendMode)
}

private fun DrawScope.drawWaveLine(
    center: Offset,
    width: Float,
    samples: Int,
    maxWaveHeight: Float,
    phase: Float,
    frequency: Float,
    phaseOffset: Float,
    strokeWidth: Float,
    brush: Brush,
    blendMode: BlendMode,
) {
    val path = Path()
    for (i in 0..samples) {
        val t = i.toFloat() / samples.toFloat()
        val x = t * width
        val env = gaussianEnvelope(t)
        val y = center.y + (
            sin(t * frequency * 2f * PI + phase + phaseOffset).toFloat() * 0.7f +
                sin(t * (frequency * 1.9f) * 2f * PI - phase * 0.7f).toFloat() * 0.3f
            ) * maxWaveHeight * env
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(
        path = path,
        brush = brush,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        blendMode = blendMode,
    )
}

private fun gaussianEnvelope(t: Float): Float {
    val centered = (t - 0.5f) * 2f
    val edgeFade = (1f - centered.pow(4)).coerceIn(0f, 1f)
    val bell = exp(-1.6f * centered * centered)
    return (bell * edgeFade).coerceIn(0f, 1f)
}
