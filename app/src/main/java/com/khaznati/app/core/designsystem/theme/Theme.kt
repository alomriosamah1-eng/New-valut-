package com.khaznati.app.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.khaznati.app.data.local.prefs.ThemeMode

private val LightColors = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBE7FF),
    onPrimaryContainer = Color(0xFF0B2A6B),
    secondary = Color(0xFF0284C7),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCEFFF),
    onSecondaryContainer = Color(0xFF063A57),
    tertiary = Color(0xFF0D9488),
    onTertiary = Color.White,
    background = MistLight,
    onBackground = InkDark,
    surface = Color(0xF2FFFFFF),
    onSurface = InkDark,
    surfaceVariant = Color(0xFFE8EEFA),
    onSurfaceVariant = InkSoft,
    outline = Color(0xFFC3CEE3),
    error = Color(0xFFDC2626),
    onError = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = SkyAccent,
    onPrimary = Color(0xFF052033),
    primaryContainer = Color(0xFF164E63),
    onPrimaryContainer = Color(0xFFD9F2FF),
    secondary = SkySoft,
    onSecondary = Color(0xFF06283D),
    secondaryContainer = Color(0xFF1E3A5F),
    onSecondaryContainer = Color(0xFFDCEBFF),
    tertiary = TealAccent,
    onTertiary = Color(0xFF052E2B),
    background = NavyDeep,
    onBackground = Color(0xFFE6EDF7),
    surface = Color(0xFF101A30),
    onSurface = Color(0xFFE6EDF7),
    surfaceVariant = Color(0xFF1B2A4A),
    onSurfaceVariant = Color(0xFF9FB0CC),
    outline = Color(0xFF33456B),
    error = DangerRed,
    onError = Color(0xFF3B0A0A),
)

val KhaznatiShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Semantic extras that MaterialTheme does not model but the glass UI needs. */
data class GlassTokens(
    val isDark: Boolean,
    val success: Color,
    val warning: Color,
)

val LocalGlassTokens = staticCompositionLocalOf {
    GlassTokens(isDark = false, success = SuccessGreen, warning = WarnAmber)
}

@Composable
fun KhaznatiTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colorScheme = if (dark) DarkColors else LightColors
    CompositionLocalProvider(
        LocalGlassTokens provides GlassTokens(
            isDark = dark,
            success = if (dark) SuccessGreen else Color(0xFF059669),
            warning = if (dark) WarnAmber else Color(0xFFD97706),
        ),
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = KhaznatiTypography,
            shapes = KhaznatiShapes,
            content = content,
        )
    }
}
