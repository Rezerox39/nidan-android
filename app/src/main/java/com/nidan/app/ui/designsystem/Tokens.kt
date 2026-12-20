package com.nidan.app.ui.designsystem

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object NidanTokens {
    val Canvas = Color(0xFF000000)
    val TextPrimary = Color(0xFFFFFFFF).copy(alpha = 0.94f)
    val TextSecondary = Color(0xFFFFFFFF).copy(alpha = 0.62f)
    val TextTertiary = Color(0xFFFFFFFF).copy(alpha = 0.38f)

    // Accent chosen in NIDAN Wireframe Studio (mutable for live Settings switcher)
    var Accent by mutableStateOf(Color(0xFFFFD60A))
    val AccentSolar = Color(0xFFFFD60A)
    val AccentMint = Color(0xFF30D158)
    val AccentIce = Color(0xFF64D2FF)
    val AccentMono = Color(0xFFE5E5E5)

    val Danger = Color(0xFFFF453A)
    val Warning = Color(0xFFFF9F0A)
    val Success = Color(0xFF30D158)
    val Info = Color(0xFF64D2FF)

    val ScreenGutter = 20.dp
    val HeroRadius = 32.dp
    val CardRadius = 28.dp
    val SheetTopRadius = 36.dp
    val PillHeight = 68.dp
    val PillCompactHeight = 56.dp
}
