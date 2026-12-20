package com.nidan.app.ui.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    radius: Dp = NidanTokens.CardRadius,
    tintAlpha: Float = 0.09f,
    danger: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(radius)
    val bgBrush = if (danger) {
        Brush.linearGradient(listOf(NidanTokens.Danger.copy(alpha = 0.24f), NidanTokens.Danger.copy(alpha = 0.09f)))
    } else {
        Brush.linearGradient(listOf(Color.White.copy(alpha = tintAlpha + 0.05f), Color.White.copy(alpha = tintAlpha * 0.55f)))
    }
    val strokeBrush = Brush.linearGradient(
        if (danger) listOf(NidanTokens.Danger.copy(alpha = 0.65f), NidanTokens.Danger.copy(alpha = 0.18f))
        else listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = 0.14f))
    )

    Column(
        modifier = modifier
            .clip(shape)
            .background(bgBrush)
            .border(1.dp, strokeBrush, shape)
            .padding(16.dp),
        content = content
    )
}

@Composable
fun MeasurementScaleStrip(
    value: Float,
    min: Float,
    max: Float,
    modifier: Modifier = Modifier,
    isSeverity: Boolean = false
) {
    val ratio = ((value - min) / (max - min)).coerceIn(0f, 1f)
    val animatedRatio by animateFloatAsState(
        targetValue = ratio,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 300f),
        label = "scaleLens"
    )
    Canvas(modifier = modifier.fillMaxWidth().height(28.dp)) {
        val barY = size.height / 2f
        val barH = 8.dp.toPx()
        val colors = if (isSeverity) {
            listOf(NidanTokens.Success, NidanTokens.Warning, NidanTokens.Danger)
        } else {
            listOf(NidanTokens.Info, NidanTokens.Accent, NidanTokens.Success)
        }
        drawRoundRect(
            brush = Brush.horizontalGradient(colors),
            topLeft = Offset(0f, barY - barH / 2f),
            size = androidx.compose.ui.geometry.Size(size.width, barH),
            cornerRadius = CornerRadius(barH, barH)
        )
        for (i in 0..20) {
            val x = (size.width / 20f) * i
            val h = if (i % 5 == 0) 8.dp.toPx() else 4.dp.toPx()
            drawLine(
                color = Color.White.copy(alpha = 0.38f),
                start = Offset(x, size.height - h),
                end = Offset(x, size.height),
                strokeWidth = 1.dp.toPx()
            )
        }
        val lensX = size.width * animatedRatio
        drawCircle(color = Color.White.copy(alpha = 0.32f), radius = 10.dp.toPx(), center = Offset(lensX, barY))
        drawCircle(color = Color.White, radius = 4.dp.toPx(), center = Offset(lensX, barY))
    }
}

@Composable
fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) NidanTokens.Accent else Color.White.copy(alpha = 0.14f),
        label = "switchTrack"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "switchThumb"
    )
    Box(
        modifier = Modifier
            .size(width = 50.dp, height = 30.dp)
            .clip(CircleShape)
            .background(trackColor)
            .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
            .clickable { onCheckedChange(!checked) }
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset, y = 2.dp)
                .size(26.dp)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

data class NidanTabItem(val key: String, val label: String, val icon: ImageVector)

@Composable
fun FloatingNavPill(
    tabs: List<NidanTabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(NidanTokens.PillHeight)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.08f))))
            .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        tabs.forEachIndexed { idx, tab ->
            val active = idx == selectedIndex
            val scale by animateFloatAsState(if (active) 1.08f else 1f, label = "tabScale")
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .scale(scale)
                    .clip(CircleShape)
                    .background(if (active) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { onSelect(idx) },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = tab.icon,
                    contentDescription = tab.label,
                    tint = if (active) NidanTokens.Accent else NidanTokens.TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
                if (active) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = tab.label,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
