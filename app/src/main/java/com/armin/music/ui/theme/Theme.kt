package com.armin.music.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Editorial Terminal Dark palette tuned for an analog-console local music player.
 */
object ArminColors {
    val BgRoot = Color(0xFF0A0A0A)
    val BgCanvas = Color(0xFF090909)
    val BgSurface = Color(0xFF131211)
    val BgSurfaceElevated = Color(0xFF1A1817)

    val BorderSubtle = Color(0xFF262626)
    val BorderStrong = Color(0xFF454545)

    val AccentPrimary = Color(0xFFDC1F3A)
    val AccentBright = Color(0xFFFF4258)
    val TextOnAccent = Color(0xFF0A0A0A)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextHeading = Color(0xFFF2F2F2)
    val TextButton = Color(0xFFEEEEEE)
    val TextBody = Color(0xFFA2A2A2)
    val TextSecondary = Color(0xFF8A8A8A)
    val TextMuted = Color(0xFF7A7A7A)
    val TextSand = Color(0xFFD1BC8C) // Durations, timecodes, telemetry values
    val TextTaupe = Color(0xFFA8A195) // Secondary technical tags
}

private val ArminDarkColorScheme = darkColorScheme(
    primary = ArminColors.AccentPrimary,
    onPrimary = ArminColors.TextPrimary,
    primaryContainer = ArminColors.BgSurface,
    onPrimaryContainer = ArminColors.AccentBright,
    secondary = ArminColors.TextSand,
    onSecondary = ArminColors.TextOnAccent,
    secondaryContainer = ArminColors.BgSurface,
    onSecondaryContainer = ArminColors.TextHeading,
    tertiary = ArminColors.TextTaupe,
    onTertiary = ArminColors.TextOnAccent,
    background = ArminColors.BgCanvas,
    onBackground = ArminColors.TextPrimary,
    surface = ArminColors.BgCanvas,
    onSurface = ArminColors.TextPrimary,
    surfaceVariant = ArminColors.BgSurface,
    onSurfaceVariant = ArminColors.TextSecondary,
    outline = ArminColors.BorderSubtle,
    outlineVariant = ArminColors.BorderSubtle,
    error = ArminColors.AccentBright,
    onError = ArminColors.TextOnAccent,
)

private val SharpZeroShape = RoundedCornerShape(0.dp)

private val ArminShapes = Shapes(
    extraSmall = SharpZeroShape,
    small = SharpZeroShape,
    medium = SharpZeroShape,
    large = SharpZeroShape,
    extraLarge = SharpZeroShape,
)

val ArminTypography = Typography(
    // Condensed-feel display wordmark & spotlight
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Black,
        fontSize = 28.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.8).sp,
    ),
    // Track spotlight in Now Playing
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp,
    ),
    // Section uppercase monospace headers
    titleMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 1.2.sp,
    ),
    // Track titles in lists & mini-player (high-legibility sans)
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
    ),
    // Body / artist metadata
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    // Monospace uppercase tabs & buttons
    labelLarge = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.9.sp,
    ),
    // Monospace metadata & tabular counters
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.4.sp,
        fontFeatureSettings = "tnum",
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.3.sp,
        fontFeatureSettings = "tnum",
    ),
)

@Composable
fun ArminTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = ArminDarkColorScheme,
        shapes = ArminShapes,
        typography = ArminTypography,
        content = content,
    )
}
