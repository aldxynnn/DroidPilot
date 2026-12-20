package com.aldxynnnn.droidpilot.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aldxynnnn.droidpilot.ui.theme.DroidPilotTheme
import com.aldxynnnn.droidpilot.ui.theme.MonoLabelMedium
import kotlin.math.roundToInt

/**
 * Full-screen atmospheric Spatial Glass backdrop (Pilot Cobalt):
 * - Dark: Deep carbon obsidian with subtle radial optical depth behind the centerpiece.
 * - Light: Crisp silver-alabaster vertical mist with gentle upper optical sheen.
 */
@Composable
fun SpatialBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = DroidPilotTheme.colors
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                if (colors.isDark) {
                    drawRect(color = colors.canvas)
                    drawRect(
                        brush = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to colors.canvasDepth,
                                0.55f to colors.canvasDepth.copy(alpha = 0.45f),
                                1.0f to Color.Transparent,
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.25f),
                            radius = size.maxDimension * 0.62f,
                        ),
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.accent.copy(alpha = 0.055f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.20f),
                            radius = size.width * 0.76f,
                        ),
                    )
                } else {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(colors.canvasTop, colors.canvasBottom),
                        ),
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.76f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.16f),
                            radius = size.width * 0.88f,
                        ),
                    )
                }
            },
        content = content,
    )
}

/**
 * Crisp 1dp top-to-bottom specular hairline border for Spatial Glass surfaces.
 */
@Composable
fun spatialSpecularBorder(
    tintOverride: Color? = null,
): BorderStroke {
    val colors = DroidPilotTheme.colors
    val brush = if (tintOverride != null) {
        Brush.verticalGradient(
            colors = listOf(
                tintOverride.copy(alpha = if (colors.isDark) 0.52f else 0.42f),
                tintOverride.copy(alpha = if (colors.isDark) 0.18f else 0.14f),
            ),
        )
    } else {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to colors.specularTop,
                0.45f to colors.specularMid,
                1.0f to colors.specularBottom,
            ),
        )
    }
    return BorderStroke(1.dp, brush)
}

/**
 * Refined Spatial Glass container with crisp 1dp specular hairline and ultra-soft elevation in Light mode.
 */
@Composable
fun SpatialGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    containerColor: Color = DroidPilotTheme.colors.surface,
    borderTint: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val shadowMod = if (!colors.isDark) {
        Modifier.shadow(
            elevation = 8.dp,
            shape = shape,
            ambientColor = colors.ambientShadow,
            spotColor = colors.ambientShadow,
            clip = false,
        )
    } else {
        Modifier
    }

    Surface(
        modifier = modifier
            .then(shadowMod)
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = containerColor,
        border = spatialSpecularBorder(borderTint),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(content = content)
    }
}

/**
 * Tactile circular glass button with crisp specular rim.
 */
@Composable
fun SpatialCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    enabled: Boolean = true,
    emphasized: Boolean = false,
    tintOverride: Color? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = DroidPilotTheme.colors
    val fill = when {
        !enabled -> colors.surface
        emphasized -> colors.accentSoft
        else -> colors.elevated
    }
    val borderColor = when {
        !enabled -> null
        tintOverride != null -> tintOverride
        emphasized -> colors.accent
        else -> null
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.size(size),
        shape = CircleShape,
        color = fill,
        border = spatialSpecularBorder(borderColor),
        tonalElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center, content = content)
    }
}

/**
 * Clean linear progress rail — used exclusively for genuine active task execution progress.
 */
@Composable
fun SpatialProgressTrack(
    progress: Float,
    modifier: Modifier = Modifier,
    activeColor: Color = DroidPilotTheme.colors.accent,
) {
    val colors = DroidPilotTheme.colors
    val clamped = progress.coerceIn(0f, 1f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(4.dp),
    ) {
        val radius = size.height * 0.5f
        drawRoundRect(
            color = if (colors.isDark) Color.White.copy(alpha = 0.10f) else Color(0xFF0F172A).copy(alpha = 0.10f),
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = CornerRadius(radius, radius),
        )
        if (clamped > 0f) {
            val fillWidth = (size.width * clamped).coerceAtLeast(size.height)
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(activeColor.copy(alpha = 0.72f), activeColor),
                ),
                topLeft = Offset.Zero,
                size = Size(fillWidth, size.height),
                cornerRadius = CornerRadius(radius, radius),
            )
        }
    }
}

/**
 * Clean precision slider for Settings.
 */
@Composable
fun SpatialSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    stepSize: Float = 1f,
) {
    val colors = DroidPilotTheme.colors
    val haptic = LocalHapticFeedback.current
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)

    fun updateFromX(x: Float) {
        val rawFraction = (x / trackWidthPx).coerceIn(0f, 1f)
        val rawValue = valueRange.start + rawFraction * span
        val snapped = if (stepSize > 0f) {
            ((rawValue - valueRange.start) / stepSize).roundToInt() * stepSize + valueRange.start
        } else {
            rawValue
        }.coerceIn(valueRange.start, valueRange.endInclusive)
        if (snapped != latestValue) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            latestOnValueChange(snapped)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(valueRange, stepSize) {
                detectTapGestures { offset -> updateFromX(offset.x) }
            }
            .pointerInput(valueRange, stepSize) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    updateFromX(change.position.x)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cy = size.height * 0.5f
            val thumbR = 9.dp.toPx()
            val trackStart = thumbR
            val trackEnd = (size.width - thumbR).coerceAtLeast(trackStart + 1f)
            val usableWidth = trackEnd - trackStart
            val thumbX = trackStart + usableWidth * fraction
            val trackH = 4.dp.toPx()
            val trackR = trackH * 0.5f

            drawRoundRect(
                color = if (colors.isDark) Color.White.copy(alpha = 0.11f) else Color(0xFF0F172A).copy(alpha = 0.11f),
                topLeft = Offset(trackStart, cy - trackR),
                size = Size(usableWidth, trackH),
                cornerRadius = CornerRadius(trackR, trackR),
            )

            val activeW = (thumbX - trackStart).coerceAtLeast(0f)
            if (activeW > 0f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(colors.accent.copy(alpha = 0.70f), colors.accent),
                        startX = trackStart,
                        endX = thumbX,
                    ),
                    topLeft = Offset(trackStart, cy - trackR),
                    size = Size(activeW, trackH),
                    cornerRadius = CornerRadius(trackR, trackR),
                )
            }

            drawCircle(
                color = Color.White,
                radius = thumbR,
                center = Offset(thumbX, cy),
            )
            drawCircle(
                color = colors.accent,
                radius = thumbR - 0.75.dp.toPx(),
                center = Offset(thumbX, cy),
                style = Stroke(width = 1.75.dp.toPx()),
            )
        }
    }
}

/**
 * Clean frosted segmented selector (Appearance, Language, Connection mode).
 */
@Composable
fun <T> SpatialSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DroidPilotTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(13.dp),
        color = colors.deepSurface,
        border = spatialSpecularBorder(),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                val bg by animateColorAsState(
                    targetValue = if (isSelected) colors.elevated else Color.Transparent,
                    label = "segmentBg",
                )
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) colors.inkPrimary else colors.inkSecondary,
                    label = "segmentText",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bg)
                        .then(
                            if (isSelected) {
                                Modifier.border(
                                    border = spatialSpecularBorder(colors.accent.copy(alpha = 0.50f)),
                                    shape = RoundedCornerShape(10.dp),
                                )
                            } else {
                                Modifier
                            },
                        )
                        .clickable { onSelect(value) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Clean grouped settings row — restrained monochrome icon (no rainbow pastel boxes),
 * crisp title/subtitle, optional right-aligned status text, and chevron.
 */
@Composable
fun SpatialDrillDownRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingText: String? = null,
    trailingTextColor: Color = DroidPilotTheme.colors.inkSecondary,
    iconTint: Color = DroidPilotTheme.colors.inkSecondary,
) {
    val colors = DroidPilotTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(20.dp),
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = colors.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = trailingTextColor,
                maxLines = 1,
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

/**
 * Quiet neutral monospace tag for parameters and technical metadata.
 */
@Composable
fun SpatialMonoChip(
    text: String,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
) {
    val colors = DroidPilotTheme.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(7.dp),
        color = if (accent) colors.accentSoft else colors.deepSurface,
        border = if (accent) spatialSpecularBorder(colors.accent.copy(alpha = 0.45f)) else null,
        tonalElevation = 0.dp,
    ) {
        Text(
            text = text,
            style = MonoLabelMedium,
            color = if (accent) colors.accent else colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

/**
 * Strips raw mustache parameter templates like ` ({{query}})` from skill titles.
 */
fun formatSkillDisplayTitle(rawName: String): String {
    val cleaned = rawName
        .replace(Regex("""\s*\(\s*\{\{[^}]+\}\}\s*\)"""), "")
        .replace(Regex("""\s*\{\{[^}]+\}\}"""), "")
        .trim()
    return cleaned.ifEmpty { rawName.trim() }
}
