package com.nidan.app.ui.designsystem

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object NidanTokens {
    val Canvas = Color(0xFF000000)
    val MatteTop = Color(0xFF1B1B1F)
    val MatteBottom = Color(0xFF111114)

    val TextPrimary = Color(0xFFFFFFFF).copy(alpha = 0.94f)
    val TextSecondary = Color(0xFFFFFFFF).copy(alpha = 0.62f)
    val TextTertiary = Color(0xFFFFFFFF).copy(alpha = 0.38f)

    // Mutable accent & accessibility flags for live Settings switching
    var Accent by mutableStateOf(Color(0xFFFFD60A))
    var WarmAccent by mutableStateOf(Color(0xFFFF9F0A))
    var ReduceMotion by mutableStateOf(false)
    var ReduceTransparency by mutableStateOf(false)
    var ShowMarathi by mutableStateOf(true)

    val AccentSolar = Color(0xFFFFD60A)
    val AccentSolarWarm = Color(0xFFFF9F0A)
    val AccentMint = Color(0xFF30D158)
    val AccentIce = Color(0xFF64D2FF)
    val AccentMono = Color(0xFFE5E5E5)

    val Danger = Color(0xFFFF453A)
    val DangerRim = Color(0xFFFFA09A)
    val Warning = Color(0xFFFF9F0A)
    val Success = Color(0xFF30D158)
    val Info = Color(0xFF64D2FF)

    val ScreenGutter = 18.dp
    val HeroRadius = 32.dp
    val CardRadius = 26.dp
    val SheetTopRadius = 34.dp
    val InputRadius = 14.dp
    val TopBarHeight = 50.dp
    val ActionDockHeight = 44.dp
    val PillHeight = 64.dp
    val PillCompactHeight = 54.dp
    val PillMaxWidth = 356.dp

    fun monoStyle(
        size: TextUnit = 13.sp,
        weight: FontWeight = FontWeight.Medium,
        color: Color = TextPrimary
    ): TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = size,
        fontWeight = weight,
        color = color,
        fontFeatureSettings = "tnum"
    )
}
