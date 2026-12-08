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

private val ClaudeDarkColorScheme = darkColorScheme(
    primary = ClaudeTerracotta,
    onPrimary = Color(0xFF1A0F0B),
    primaryContainer = ClaudeTerracottaSoft,
    onPrimaryContainer = Color(0xFFF7D5C9),
    secondary = ToneSuccess,
    onSecondary = Color(0xFF0A2116),
    secondaryContainer = ToneSuccessContainer,
    onSecondaryContainer = Color(0xFFCFF4E2),
    tertiary = ToneWarning,
    error = ToneDanger,
    background = ClaudeBg,
    onBackground = ClaudeInk,
    surface = ClaudeSurface,
    onSurface = ClaudeInk,
    surfaceVariant = ClaudeSurfaceRaised,
    onSurfaceVariant = ClaudeMuted,
    surfaceContainerLowest = ClaudeCodeBg,
    surfaceContainerLow = ClaudeSurfaceLow,
    surfaceContainer = ClaudeSurface,
    surfaceContainerHigh = ClaudeSurfaceRaised,
    surfaceContainerHighest = ClaudeSurfaceHighest,
    outline = ClaudeBorder,
    outlineVariant = ClaudeBorder
)

private val ClaudeTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 28.sp,
        lineHeight = 35.sp,
        letterSpacing = (-0.25).sp,
        color = ClaudeInk
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 24.sp,
        lineHeight = 31.sp,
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
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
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
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        color = ClaudeMuted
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
