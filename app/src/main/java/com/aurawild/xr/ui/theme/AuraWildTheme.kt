package com.aurawild.xr.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object AuraColors {
    val DeepObsidian = Color(0xEB080E1B)
    val CardSurface = Color(0xF0111B2E)
    val CardElevated = Color(0xF5192742)
    val CyanPrimary = Color(0xFF38BDF8)
    val EmeraldAccent = Color(0xFF34D399)
    val AmberHighlight = Color(0xFFFBBF24)
    val CoralDanger = Color(0xFFFB7185)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFFCBD5E1)
    val BorderGlow = Color(0x6638BDF8)
    val BorderSubtle = Color(0x3D94A3B8)
}

private val AuraDarkColorScheme = darkColorScheme(
    primary = AuraColors.CyanPrimary,
    onPrimary = Color(0xFF04131E),
    secondary = AuraColors.EmeraldAccent,
    onSecondary = Color(0xFF042117),
    tertiary = AuraColors.AmberHighlight,
    background = Color(0xFF060B16),
    onBackground = AuraColors.TextPrimary,
    surface = AuraColors.DeepObsidian,
    onSurface = AuraColors.TextPrimary,
    surfaceVariant = AuraColors.CardSurface,
    onSurfaceVariant = AuraColors.TextSecondary,
    error = AuraColors.CoralDanger,
    outline = AuraColors.BorderGlow
)

// Minimum 14sp body sizing for crisp XREAL AURA Micro-OLED angular resolution (PPD)
private val AuraTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 28.sp,
        color = AuraColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 22.sp,
        color = AuraColors.TextPrimary
    ),
    titleSmall = TextStyle(
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 20.sp,
        color = AuraColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 20.sp,
        color = AuraColors.TextSecondary
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 17.sp
    )
)

@Composable
fun AuraWildTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AuraDarkColorScheme,
        typography = AuraTypography,
        content = content
    )
}
