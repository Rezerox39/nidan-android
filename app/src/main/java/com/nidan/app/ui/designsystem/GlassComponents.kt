package com.nidan.app.ui.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlin.random.Random

enum class GlassTier { THIN, REGULAR, THICK, STATIC, DANGER }

enum class ScaleMode { PROBABILITY, SEVERITY, VITAL }

enum class TriState { UNKNOWN, YES, NO }

@Composable
fun AmbientOrbBackground(
    selectedTab: Int,
    modifier: Modifier = Modifier
) {
    val reduceMotion = NidanTokens.ReduceMotion
    val tabOffset by animateFloatAsState(
        targetValue = selectedTab - 2f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 180f),
        label = "tabParallax"
    )

    val driftProgressA: Float
    val driftProgressB: Float
    val driftProgressC: Float

    if (reduceMotion) {
        driftProgressA = 0f
        driftProgressB = 0f
        driftProgressC = 0f
    } else {
        val inf = rememberInfiniteTransition(label = "orbDrift")
        driftProgressA = inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(22000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "orbA"
        ).value
        driftProgressB = inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(28000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "orbB"
        ).value
        driftProgressC = inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(34000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "orbC"
        ).value
    }

    // Precompute deterministic subtle film grain points (3.5% opacity)
    val grainOffsets = remember {
        val rng = Random(42)
        List(320) { Triple(rng.nextFloat(), rng.nextFloat(), rng.nextFloat()) }
    }

    val accent = NidanTokens.Accent
    val warm = NidanTokens.WarmAccent

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(NidanTokens.Canvas)
    ) {
        if (!NidanTokens.ReduceTransparency) {
            // Orb A: top-left, accent @24%
            val centerA = Offset(
                x = size.width * 0.14f + (driftProgressA * 28.dp.toPx()) + (tabOffset * -18.dp.toPx()),
                y = size.height * 0.12f + (driftProgressA * 34.dp.toPx())
            )
            val radiusA = 230.dp.toPx() * (1f + 0.08f * driftProgressA)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.24f), Color.Transparent),
                    center = centerA,
                    radius = radiusA
                ),
                radius = radiusA,
                center = centerA
            )

            // Orb B: mid-right, warm accent @14%
            val centerB = Offset(
                x = size.width * 0.88f + (driftProgressB * -32.dp.toPx()) + (tabOffset * 14.dp.toPx()),
                y = size.height * 0.48f + (driftProgressB * -22.dp.toPx())
            )
            val radiusB = 210.dp.toPx() * (1f + 0.05f * driftProgressB)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(warm.copy(alpha = 0.14f), Color.Transparent),
                    center = centerB,
                    radius = radiusB
                ),
                radius = radiusB,
                center = centerB
            )

            // Orb C: bottom-left, white @8%
            val centerC = Offset(
                x = size.width * 0.18f + (driftProgressC * 18.dp.toPx()),
                y = size.height * 0.88f + (driftProgressC * -28.dp.toPx())
            )
            val radiusC = 180.dp.toPx() * (1f + 0.10f * driftProgressC)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.08f), Color.Transparent),
                    center = centerC,
                    radius = radiusC
                ),
                radius = radiusC,
                center = centerC
            )
        }

        // Subtle tiled film grain (3.5% opacity)
        grainOffsets.forEach { (gx, gy, ga) ->
            drawCircle(
                color = Color.White.copy(alpha = 0.035f * (0.4f + ga * 0.6f)),
                radius = 0.8.dp.toPx(),
                center = Offset(gx * size.width, gy * size.height)
            )
        }
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    tier: GlassTier = GlassTier.STATIC,
    radius: Dp = if (tier == GlassTier.THICK) NidanTokens.HeroRadius else NidanTokens.CardRadius,
    padding: PaddingValues = PaddingValues(14.dp),
    borderAccent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape: Shape = RoundedCornerShape(radius)
    val reduceTransparency = NidanTokens.ReduceTransparency

    val bgBrush = when {
        tier == GlassTier.DANGER -> Brush.linearGradient(
            listOf(NidanTokens.Danger.copy(alpha = 0.22f), NidanTokens.Danger.copy(alpha = 0.10f))
        )
        reduceTransparency -> Brush.linearGradient(
            listOf(NidanTokens.MatteTop, NidanTokens.MatteBottom)
        )
        tier == GlassTier.THIN -> Brush.linearGradient(
            listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.04f), Color.White.copy(alpha = 0.06f))
        )
        tier == GlassTier.REGULAR -> Brush.linearGradient(
            listOf(Color.White.copy(alpha = 0.13f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.09f))
        )
        tier == GlassTier.THICK -> Brush.linearGradient(
            listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.09f), Color.White.copy(alpha = 0.12f))
        )
        else -> Brush.linearGradient(
            listOf(Color(28, 28, 32, 224), Color(16, 16, 19, 235))
        )
    }

    val topRimColor = when {
        tier == GlassTier.DANGER -> NidanTokens.DangerRim.copy(alpha = 0.35f)
        borderAccent -> NidanTokens.Accent.copy(alpha = 0.55f)
        tier == GlassTier.THICK -> Color.White.copy(alpha = 0.38f)
        tier == GlassTier.REGULAR -> Color.White.copy(alpha = 0.30f)
        tier == GlassTier.THIN -> Color.White.copy(alpha = 0.24f)
        else -> Color.White.copy(alpha = 0.18f)
    }

    val baseBorder = when {
        tier == GlassTier.DANGER -> NidanTokens.Danger.copy(alpha = 0.45f)
        borderAccent -> NidanTokens.Accent.copy(alpha = 0.38f)
        tier == GlassTier.THICK -> Color.White.copy(alpha = 0.24f)
        tier == GlassTier.REGULAR -> Color.White.copy(alpha = 0.18f)
        else -> Color.White.copy(alpha = 0.14f)
    }

    val bottomRimColor = when {
        tier == GlassTier.DANGER -> NidanTokens.Danger.copy(alpha = 0.18f)
        tier == GlassTier.THICK -> NidanTokens.Accent.copy(alpha = 0.12f)
        tier == GlassTier.REGULAR -> NidanTokens.Accent.copy(alpha = 0.08f)
        tier == GlassTier.THIN -> NidanTokens.Accent.copy(alpha = 0.06f)
        else -> Color.White.copy(alpha = 0.04f)
    }

    val strokeBrush = Brush.verticalGradient(listOf(topRimColor, baseBorder, bottomRimColor))
    val shadowElev = when (tier) {
        GlassTier.THICK -> 16.dp
        GlassTier.REGULAR -> 12.dp
        GlassTier.THIN -> 8.dp
        GlassTier.DANGER -> 10.dp
        GlassTier.STATIC -> 6.dp
    }

    Column(
        modifier = modifier
            .shadow(
                elevation = shadowElev,
                shape = shape,
                ambientColor = if (tier == GlassTier.DANGER) NidanTokens.Danger.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.55f),
                spotColor = if (tier == GlassTier.DANGER) NidanTokens.Danger.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.55f)
            )
            .clip(shape)
            .background(bgBrush)
            .drawBehind {
                if (!reduceTransparency) {
                    // Top-left radial specular sheen
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = 0.12f), Color.Transparent),
                            center = Offset(size.width * 0.18f, size.height * 0.08f),
                            radius = maxOf(size.width, size.height) * 0.58f
                        )
                    )
                }
            }
            .border(1.dp, strokeBrush, shape)
            .padding(padding),
        content = content
    )
}

@Composable
fun HeroTalkButton(
    isRecording: Boolean,
    elapsedSeconds: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reduceMotion = NidanTokens.ReduceMotion
    val accent = NidanTokens.Accent

    val idleGlowAlpha: Float
    val ring1: Float
    val ring2: Float
    val ring3: Float

    if (reduceMotion) {
        idleGlowAlpha = 0.22f
        ring1 = 0f
        ring2 = 0f
        ring3 = 0f
    } else {
        val inf = rememberInfiniteTransition(label = "heroMic")
        idleGlowAlpha = inf.animateFloat(
            initialValue = 0.14f,
            targetValue = 0.30f,
            animationSpec = infiniteRepeatable(tween(3600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "idleBreath"
        ).value
        ring1 = inf.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearOutSlowInEasing), RepeatMode.Restart),
            label = "r1"
        ).value
        ring2 = inf.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearOutSlowInEasing), RepeatMode.Restart, StartOffset(550)),
            label = "r2"
        ).value
        ring3 = inf.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearOutSlowInEasing), RepeatMode.Restart, StartOffset(1100)),
            label = "r3"
        ).value
    }

    val mins = elapsedSeconds / 60
    val secs = elapsedSeconds % 60
    val timerText = "%02d:%02d".format(mins, secs)

    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier.size(112.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val c = center
                val baseR = 42.dp.toPx()
                if (isRecording && !reduceMotion) {
                    listOf(ring1, ring2, ring3).forEach { p ->
                        val r = baseR * (1f + 0.55f * p)
                        drawCircle(
                            color = accent.copy(alpha = (1f - p) * 0.45f),
                            radius = r,
                            center = c,
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                } else {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = idleGlowAlpha), Color.Transparent),
                            center = c,
                            radius = 56.dp.toPx()
                        ),
                        radius = 56.dp.toPx(),
                        center = c
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(84.dp)
                    .shadow(18.dp, CircleShape, spotColor = accent.copy(alpha = 0.35f))
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = 0.18f),
                                accent.copy(alpha = if (isRecording) 0.28f else 0.12f),
                                Color.White.copy(alpha = 0.10f)
                            )
                        )
                    )
                    .border(
                        1.dp,
                        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.42f), accent.copy(alpha = 0.45f))),
                        CircleShape
                    )
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = if (isRecording) "Stop recording" else "Start voice intake",
                    tint = if (isRecording) Color.White else accent,
                    modifier = Modifier.size(32.dp)
                )
            }
        }
        if (isRecording) {
            Text(timerText, style = NidanTokens.monoStyle(12.sp, FontWeight.SemiBold, accent))
        }
    }
}

@Composable
fun MeasurementScaleStrip(
    value: Float,
    min: Float,
    max: Float,
    modifier: Modifier = Modifier,
    mode: ScaleMode = ScaleMode.PROBABILITY,
    compact: Boolean = false
) {
    val ratio = ((value - min) / (max - min)).coerceIn(0f, 1f)
    val animatedRatio by animateFloatAsState(
        targetValue = ratio,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 280f),
        label = "scaleLens"
    )
    val trackHeight = if (compact) 6.dp else 8.dp
    val tickCount = if (compact) 11 else 21
    val heightDp = if (compact) 22.dp else 28.dp

    Canvas(modifier = modifier.fillMaxWidth().height(heightDp)) {
        val barY = size.height / 2f
        val barH = trackHeight.toPx()
        val colors = when (mode) {
            ScaleMode.PROBABILITY -> listOf(NidanTokens.Info, NidanTokens.Accent, NidanTokens.Success)
            ScaleMode.SEVERITY -> listOf(NidanTokens.Success, NidanTokens.Warning, NidanTokens.Danger)
            ScaleMode.VITAL -> listOf(NidanTokens.Danger, NidanTokens.Success, NidanTokens.Success, NidanTokens.Danger)
        }
        drawRoundRect(
            brush = Brush.horizontalGradient(colors),
            topLeft = Offset(0f, barY - barH / 2f),
            size = Size(size.width, barH),
            cornerRadius = CornerRadius(barH, barH)
        )
        for (i in 0 until tickCount) {
            val x = (size.width / (tickCount - 1)) * i
            val major = i % 5 == 0
            val h = if (major) 7.dp.toPx() else 3.5.dp.toPx()
            drawLine(
                color = Color.White.copy(alpha = if (major) 0.50f else 0.28f),
                start = Offset(x, size.height - h),
                end = Offset(x, size.height),
                strokeWidth = 1.dp.toPx()
            )
        }
        // Spring-animated frosted glass lens marker (14x20dp)
        val lensW = if (compact) 10.dp.toPx() else 14.dp.toPx()
        val lensH = if (compact) 15.dp.toPx() else 20.dp.toPx()
        val lensX = (size.width * animatedRatio).coerceIn(lensW / 2f, size.width - lensW / 2f)
        // Outer white glow
        drawRoundRect(
            color = Color.White.copy(alpha = 0.28f),
            topLeft = Offset(lensX - lensW / 2f - 2.dp.toPx(), barY - lensH / 2f - 2.dp.toPx()),
            size = Size(lensW + 4.dp.toPx(), lensH + 4.dp.toPx()),
            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.90f),
            topLeft = Offset(lensX - lensW / 2f, barY - lensH / 2f),
            size = Size(lensW, lensH),
            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            style = Stroke(width = 1.5.dp.toPx())
        )
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.35f),
            topLeft = Offset(lensX - lensW / 2f + 1.5.dp.toPx(), barY - lensH / 2f + 1.5.dp.toPx()),
            size = Size(lensW - 3.dp.toPx(), lensH - 3.dp.toPx()),
            cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
        )
    }
}

@Composable
fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) NidanTokens.Accent else Color.White.copy(alpha = 0.12f),
        label = "switchTrack"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 23.dp else 3.dp,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "switchThumb"
    )
    Box(
        modifier = modifier
            .size(width = 48.dp, height = 28.dp)
            .clip(CircleShape)
            .background(trackColor)
            .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
            .clickable { onCheckedChange(!checked) }
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset, y = 3.dp)
                .size(22.dp)
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

@Composable
fun TriStateGlassSwitch(
    state: TriState,
    onStateChange: (TriState) -> Unit,
    modifier: Modifier = Modifier
) {
    val items = listOf(
        Triple(TriState.YES, "Yes", NidanTokens.Success),
        Triple(TriState.UNKNOWN, "?", NidanTokens.Accent),
        Triple(TriState.NO, "No", NidanTokens.Danger)
    )
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { (itemState, label, color) ->
            val active = state == itemState
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (active) color.copy(alpha = 0.85f) else Color.Transparent)
                    .clickable { onStateChange(itemState) }
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    color = if (active) Color.Black else NidanTokens.TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

data class NidanTabItem(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val hasBadgeDot: Boolean = false,
    val badgeColor: Color = NidanTokens.Success
)

/**
 * SwiftUI `GlassEffectContainer(spacing: ...)` equivalent for Jetpack Compose.
 */
@Composable
fun LiquidGlassContainer(
    modifier: Modifier = Modifier,
    spacing: Dp = 12.dp,
    horizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(spacing),
        horizontalAlignment = horizontalAlignment,
        content = content
    )
}

/**
 * SwiftUI `.glassEffect(.regular.tint(tint).interactive(), in: .capsule)` equivalent.
 */
@Composable
fun LiquidGlassCapsule(
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    tintAlpha: Float = 0.14f,
    interactive: Boolean = true,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (interactive && pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 480f),
        label = "glassCapsuleScale"
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (interactive && pressed) 0.34f else 0.18f,
        label = "glassCapsuleGlow"
    )
    val clickMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
    } else Modifier

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(14.dp, CircleShape, spotColor = tint.copy(alpha = glowAlpha), ambientColor = Color.Black.copy(alpha = 0.55f))
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.24f),
                        tint.copy(alpha = tintAlpha + 0.06f),
                        tint.copy(alpha = tintAlpha * 0.55f)
                    )
                )
            )
            .drawBehind {
                // Glossy top-edge refraction highlight band
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.32f), Color.Transparent),
                        startY = 0f,
                        endY = size.height * 0.52f
                    ),
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                )
            }
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.48f),
                        tint.copy(alpha = 0.28f),
                        Color.White.copy(alpha = 0.12f)
                    )
                ),
                shape = CircleShape
            )
            .then(clickMod)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        content = content
    )
}

/**
 * SwiftUI `Button(...) {}.buttonStyle(.glass)` equivalent.
 */
@Composable
fun LiquidGlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    contentColor: Color = NidanTokens.TextPrimary,
    tint: Color = Color.White,
    height: Dp = 44.dp
) {
    LiquidGlassCapsule(
        modifier = modifier.height(height),
        tint = tint,
        tintAlpha = 0.11f,
        interactive = true,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 16.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = contentColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * SwiftUI `Button(...) {}.buttonStyle(.glassProminent)` equivalent.
 */
@Composable
fun LiquidGlassProminentButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tint: Color = NidanTokens.Accent,
    contentColor: Color = Color.Black,
    height: Dp = 44.dp,
    trailingContent: (@Composable RowScope.() -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.70f, stiffness = 500f),
        label = "prominentScale"
    )
    Row(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(18.dp, CircleShape, spotColor = tint.copy(alpha = 0.45f), ambientColor = tint.copy(alpha = 0.25f))
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.42f),
                        tint.copy(alpha = 0.96f),
                        tint.copy(alpha = 0.86f)
                    )
                )
            )
            .drawBehind {
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.40f), Color.Transparent),
                        startY = 0f,
                        endY = size.height * 0.48f
                    ),
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                )
            }
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.72f), tint.copy(alpha = 0.6f), Color.Black.copy(alpha = 0.14f))
                ),
                shape = CircleShape
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(text, color = contentColor, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        if (trailingContent != null) {
            Spacer(Modifier.width(6.dp))
            trailingContent()
        }
    }
}

@Composable
fun FloatingNavPill(
    tabs: List<NidanTabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val pillHeight by animateDpAsState(
        targetValue = if (compact) NidanTokens.PillCompactHeight else NidanTokens.PillHeight,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 260f),
        label = "pillHeight"
    )
    var dragAccum by remember { mutableFloatStateOf(0f) }

    Row(
        modifier = modifier
            .widthIn(max = NidanTokens.PillMaxWidth)
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(pillHeight)
            .shadow(20.dp, CircleShape, spotColor = NidanTokens.Accent.copy(alpha = 0.16f), ambientColor = Color.Black.copy(alpha = 0.75f))
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.12f))
                )
            )
            .drawBehind {
                // Liquid glass top refraction sheen
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.26f), Color.Transparent),
                        startY = 0f,
                        endY = size.height * 0.48f
                    ),
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                )
            }
            .border(
                1.dp,
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.46f), Color.White.copy(alpha = 0.18f), NidanTokens.Accent.copy(alpha = 0.18f))),
                CircleShape
            )
            .pointerInput(tabs.size, selectedIndex) {
                detectHorizontalDragGestures(
                    onDragStart = { dragAccum = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        dragAccum += dragAmount
                        val threshold = size.width / (tabs.size * 1.15f)
                        if (dragAccum > threshold && selectedIndex < tabs.lastIndex) {
                            dragAccum = 0f
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(selectedIndex + 1)
                        } else if (dragAccum < -threshold && selectedIndex > 0) {
                            dragAccum = 0f
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(selectedIndex - 1)
                        }
                    }
                )
            }
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        tabs.forEachIndexed { idx, tab ->
            val active = idx == selectedIndex
            val scale by animateFloatAsState(
                targetValue = if (active) 1.06f else 1f,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f),
                label = "tabLensScale"
            )
            Box(
                modifier = Modifier
                    .weight(if (active) 1.48f else 1f)
                    .height(if (compact) 42.dp else 50.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(CircleShape)
                    .background(
                        if (active) Brush.verticalGradient(
                            listOf(NidanTokens.Accent.copy(alpha = 0.28f), NidanTokens.WarmAccent.copy(alpha = 0.14f))
                        ) else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                    )
                    .border(
                        width = if (active) 1.dp else 0.dp,
                        color = if (active) Color.White.copy(alpha = 0.42f) else Color.Transparent,
                        shape = CircleShape
                    )
                    .clickable {
                        if (!active) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(idx)
                    },
                contentAlignment = Alignment.Center
            ) {
                Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = if (active) NidanTokens.Accent else NidanTokens.TextSecondary,
                            modifier = Modifier.size(if (compact) 18.dp else 20.dp)
                        )
                        if (tab.hasBadgeDot && !active) {
                            Box(
                                Modifier
                                    .size(6.dp)
                                    .align(Alignment.TopEnd)
                                    .offset(x = 2.dp, y = (-2).dp)
                                    .clip(CircleShape)
                                    .background(tab.badgeColor)
                            )
                        }
                    }
                    if (active && !compact) {
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = tab.label,
                            color = NidanTokens.TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
