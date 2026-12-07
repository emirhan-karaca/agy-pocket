package dev.agypocket.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Authentic Claude Mobile Dark palette — warm charcoal, stone surfaces, parchment ink, terracotta accent
val ClaudeBg = Color(0xFF1F1E1D)
val ClaudeSurface = Color(0xFF2B2A27)
val ClaudeSurfaceRaised = Color(0xFF363531)
val ClaudeCodeBg = Color(0xFF161514)
val ClaudeBorder = Color(0xFF3E3C37)

val ClaudeInk = Color(0xFFECEAE4)
val ClaudeMuted = Color(0xFF9E9A90)
val ClaudeSubtle = Color(0xFF737068)

val ClaudeTerracotta = Color(0xFFD97757)
val ClaudeTerracottaSoft = Color(0xFF3A2821)

val ToneSuccess = Color(0xFF59B886)
val ToneWarning = Color(0xFFE0A458)
val ToneDanger = Color(0xFFE06C6C)

// Diff colors harmonized with warm charcoal
val DiffAddBg = Color(0xFF1B2B22)
val DiffAddFg = Color(0xFF8BE2B6)
val DiffDelBg = Color(0xFF321C1E)
val DiffDelFg = Color(0xFFF5A3AC)
val DiffHunkBg = Color(0xFF262420)
val DiffHunkFg = Color(0xFFE09F87)

private val ClaudeDarkColorScheme = darkColorScheme(
    primary = ClaudeTerracotta,
    onPrimary = Color(0xFF1A0F0B),
    primaryContainer = ClaudeTerracottaSoft,
    onPrimaryContainer = Color(0xFFF7D5C9),
    secondary = ToneSuccess,
    onSecondary = Color(0xFF0A2116),
    secondaryContainer = Color(0xFF1D3026),
    onSecondaryContainer = Color(0xFFCFF4E2),
    tertiary = ToneWarning,
    error = ToneDanger,
    background = ClaudeBg,
    onBackground = ClaudeInk,
    surface = ClaudeSurface,
    onSurface = ClaudeInk,
    surfaceVariant = ClaudeSurfaceRaised,
    onSurfaceVariant = ClaudeMuted,
    outline = ClaudeBorder,
    outlineVariant = ClaudeBorder
)

private val ClaudeTypography = Typography(
    // Warm editorial serif for Claude-style greeting & major titles
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 26.sp,
        lineHeight = 33.sp,
        letterSpacing = (-0.2).sp,
        color = ClaudeInk
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        color = ClaudeInk
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.5.sp,
        lineHeight = 21.sp,
        color = ClaudeInk
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.5.sp,
        lineHeight = 24.sp,
        color = ClaudeInk
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.5.sp,
        lineHeight = 22.sp,
        color = ClaudeInk
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
        color = ClaudeMuted
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        color = ClaudeInk
    )
)

@Composable
fun AgyPocketTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ClaudeDarkColorScheme,
        typography = ClaudeTypography,
        content = content
    )
}
