package com.specter.sls.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object SpecterColors {
    val ObsidianBg = Color(0xFF070A0D)
    val PanelDark = Color(0xFF0E141B)
    val PanelTranslucent = Color(0xCC0A1016)
    val PanelElevated = Color(0xFF151E28)
    val HairlineBorder = Color(0xFF22303D)
    val PhosphorGreen = Color(0xFF2AF598)
    val PhosphorDim = Color(0xFF167B4E)
    val PhosphorCore = Color(0xFFE9FFF4)
    val FallbackCyan = Color(0xFF5CE1FF)
    val AlertAmber = Color(0xFFFFB020)
    val InfraredCrimson = Color(0xFFFF4455)
    val TextPrimary = Color(0xFFE6F1EC)
    val TextSecondary = Color(0xFF8CA0AC)
    val TextMuted = Color(0xFF5B6E7A)
}

private val SpecterColorScheme = darkColorScheme(
    primary = SpecterColors.PhosphorGreen,
    onPrimary = Color(0xFF04140D),
    primaryContainer = Color(0xFF0D2E20),
    onPrimaryContainer = SpecterColors.PhosphorCore,
    secondary = SpecterColors.FallbackCyan,
    onSecondary = Color(0xFF041219),
    tertiary = SpecterColors.AlertAmber,
    onTertiary = Color(0xFF1C1000),
    background = SpecterColors.ObsidianBg,
    onBackground = SpecterColors.TextPrimary,
    surface = SpecterColors.PanelDark,
    onSurface = SpecterColors.TextPrimary,
    surfaceVariant = SpecterColors.PanelElevated,
    onSurfaceVariant = SpecterColors.TextSecondary,
    outline = SpecterColors.HairlineBorder,
    error = SpecterColors.InfraredCrimson,
    onError = Color.White
)

private val SpecterTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        letterSpacing = 0.8.sp,
        color = SpecterColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        letterSpacing = 0.6.sp,
        color = SpecterColors.TextPrimary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.9.sp,
        color = SpecterColors.TextSecondary
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 10.sp,
        letterSpacing = 0.7.sp,
        color = SpecterColors.TextMuted
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = SpecterColors.TextPrimary
    )
)

@Composable
fun SpecterSlsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SpecterColorScheme,
        typography = SpecterTypography,
        content = content
    )
}
