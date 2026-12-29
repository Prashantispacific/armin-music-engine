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
 * Armin dark palette:
 * - Deep cool obsidian-slate canvas (#101114) and layered slate surfaces (#17191E / #20232B)
 * - Crisp alabaster primary text (#F4F4F6) and cool gray secondary metadata (#A4A9B6)
 * - Warm coral-crimson primary accent (#EB5E55) paired with warm gold highlights (#E2A856)
 */
object MusicPalette {
    val Canvas = Color(0xFF101114)
    val SurfaceLow = Color(0xFF17191E)
    val Surface = Color(0xFF20232B)
    val SurfaceHigh = Color(0xFF2B2F3A)

    val TextPrimary = Color(0xFFF4F4F6)
    val TextSecondary = Color(0xFFA4A9B6)
    val TextMuted = Color(0xFF6E7485)

    val Accent = Color(0xFFEB5E55)
    val AccentGold = Color(0xFFE2A856)
    val HealthyGreen = Color(0xFF34C77B)
    val HealthyGreenMuted = Color(0xFF28965E)
    val AccentSoft = Color(0xFF2B1C1E)
    val AccentText = Color(0xFF120C0C)

    val LikedGradientStart = Color(0xFFB83B5E)
    val LikedGradientEnd = Color(0xFFF08A5D)

    val SubtleStroke = Color(0xFF2B2F3A)
    val ErrorSoft = Color(0xFFFF6B6B)
}

private val ArminMusicColorScheme = darkColorScheme(
    primary = MusicPalette.Accent,
    onPrimary = MusicPalette.AccentText,
    primaryContainer = MusicPalette.AccentSoft,
    onPrimaryContainer = MusicPalette.Accent,
    secondary = MusicPalette.TextPrimary,
    onSecondary = MusicPalette.Canvas,
    secondaryContainer = MusicPalette.Surface,
    onSecondaryContainer = MusicPalette.TextPrimary,
    background = MusicPalette.Canvas,
    onBackground = MusicPalette.TextPrimary,
    surface = MusicPalette.SurfaceLow,
    onSurface = MusicPalette.TextPrimary,
    surfaceVariant = MusicPalette.Surface,
    onSurfaceVariant = MusicPalette.TextSecondary,
    outline = MusicPalette.SubtleStroke,
    outlineVariant = MusicPalette.SubtleStroke,
    error = MusicPalette.ErrorSoft,
    onError = MusicPalette.Canvas,
)

private val ArminMusicShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

val ArminMusicTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 21.sp,
        lineHeight = 27.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontFeatureSettings = "tnum",
    ),
)

@Composable
fun ArminTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = ArminMusicColorScheme,
        shapes = ArminMusicShapes,
        typography = ArminMusicTypography,
        content = content,
    )
}
