package com.khaznati.app.core.designsystem.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Brand palette — deep navy "vault" tones with a sky/cyan accent.
val NavyDeep = Color(0xFF0B1220)
val NavyMid = Color(0xFF101A30)
val NavySoft = Color(0xFF1B2A4A)
val SkyAccent = Color(0xFF38BDF8)
val SkySoft = Color(0xFF7DD3FC)
val TealAccent = Color(0xFF2DD4BF)
val VioletAccent = Color(0xFF818CF8)
val DangerRed = Color(0xFFF87171)
val WarnAmber = Color(0xFFFBBF24)
val SuccessGreen = Color(0xFF34D399)

val MistLight = Color(0xFFF4F6FB)
val MistLight2 = Color(0xFFE7EDF9)
val InkDark = Color(0xFF16203A)
val InkSoft = Color(0xFF5A6B8C)

/** Static gradient brushes (no runtime blur → cheap on low-end GPUs). */
object KhaznatiBrushes {
    val lightBackground: Brush
        get() = Brush.linearGradient(
            colors = listOf(Color(0xFFF7FAFF), MistLight, Color(0xFFE3EBFA), Color(0xFFEDEFFB)),
        )
    val darkBackground: Brush
        get() = Brush.linearGradient(
            colors = listOf(Color(0xFF070D18), Color(0xFF0D1730), Color(0xFF142442), Color(0xFF080F1E)),
        )
    val lightCard: Brush
        get() = Brush.linearGradient(
            colors = listOf(Color(0xE6FFFFFF), Color(0xCCF3F7FF), Color(0xB3E8F0FE)),
        )
    val darkCard: Brush
        get() = Brush.linearGradient(
            colors = listOf(Color(0xFF1B2A45), Color(0xFF16243C), Color(0xFF122039)),
        )
    val lightBorder: Brush
        get() = Brush.linearGradient(
            colors = listOf(Color(0x99FFFFFF), Color(0x33FFFFFF), Color(0x66FFFFFF)),
        )
    val darkBorder: Brush
        get() = Brush.linearGradient(
            colors = listOf(Color(0xFF5C76A6), Color(0xFF3F5885), Color(0xFF4B6798)),
        )
    val accent: Brush
        get() = Brush.linearGradient(colors = listOf(SkyAccent, VioletAccent))
}
