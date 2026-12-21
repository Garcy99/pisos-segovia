package com.garcy.pisossegovia.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Estilo A: limpio, blanco, acento coral
val Coral = Color(0xFFD85A30)
val CoralDark = Color(0xFF993C1D)
val CoralSoft = Color(0xFFFAECE7)
val Ink = Color(0xFF2C2C2A)
val InkSoft = Color(0xFF5F5E5A)
val InkMuted = Color(0xFF888780)
val Line = Color(0xFFEDEBE6)
val Green = Color(0xFF3B6D11)
val GreenSoft = Color(0xFFEAF3DE)

private val Light = lightColorScheme(
    primary = Coral,
    onPrimary = Color.White,
    primaryContainer = CoralSoft,
    onPrimaryContainer = CoralDark,
    secondary = Ink,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF1EFE8),
    onSecondaryContainer = Ink,
    tertiary = Green,
    tertiaryContainer = GreenSoft,
    onTertiaryContainer = Color(0xFF27500A),
    background = Color.White,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFF6F5F1),
    onSurfaceVariant = InkSoft,
    surfaceContainer = Color(0xFFF8F7F4),
    surfaceContainerHigh = Color(0xFFF3F2EE),
    surfaceContainerLow = Color(0xFFFBFAF8),
    outline = Color(0xFFD3D1C7),
    outlineVariant = Line,
)

private val Dark = darkColorScheme(
    primary = Color(0xFFF0997B),
    onPrimary = Color(0xFF4A1B0C),
    primaryContainer = Color(0xFF712B13),
    onPrimaryContainer = Color(0xFFFAECE7),
    secondary = Color(0xFFE8E6DF),
    onSecondary = Ink,
    secondaryContainer = Color(0xFF2E2D2A),
    onSecondaryContainer = Color(0xFFE8E6DF),
    tertiary = Color(0xFF97C459),
    tertiaryContainer = Color(0xFF27500A),
    onTertiaryContainer = Color(0xFFEAF3DE),
    background = Color(0xFF151413),
    onBackground = Color(0xFFEDEBE6),
    surface = Color(0xFF151413),
    onSurface = Color(0xFFEDEBE6),
    surfaceVariant = Color(0xFF22211F),
    onSurfaceVariant = Color(0xFFB4B2A9),
    surfaceContainer = Color(0xFF1D1C1A),
    surfaceContainerHigh = Color(0xFF262523),
    surfaceContainerLow = Color(0xFF191817),
    outline = Color(0xFF5F5E5A),
    outlineVariant = Color(0xFF33322F),
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun PisosTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
