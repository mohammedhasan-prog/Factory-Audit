package com.factoryaudit.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Stitch Industrial Material 3 Palette
val SteelBlue = Color(0xFF1F3A5F)
val AmberAccent = Color(0xFFF5A623)
val StatusCompleted = Color(0xFF15803D)
val StatusInProgress = Color(0xFFD97706)
val StatusNotStarted = Color(0xFF575F6B)

val LightWarningContainer = Color(0xFFFEF3C7)
val LightOnWarningContainer = Color(0xFF451A03)

private val LightColors = lightColorScheme(
    primary = SteelBlue,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD5E3FF),
    onPrimaryContainer = Color(0xFF001C3B),
    secondary = Color(0xFF835500),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFEEDD),
    onSecondaryContainer = Color(0xFF452B00),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF690005),
    background = Color(0xFFF8F9FF),
    onBackground = Color(0xFF141C26),
    surface = Color(0xFFF8F9FF),
    onSurface = Color(0xFF141C26),
    surfaceVariant = Color(0xFFE7EEFD),
    onSurfaceVariant = Color(0xFF43474E),
    outline = Color(0xFF74777F),
    outlineVariant = Color(0xFFC4C6CF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFAEC8F4),
    onPrimary = Color(0xFF143155),
    primaryContainer = SteelBlue,
    onPrimaryContainer = Color(0xFFD5E3FF),
    secondary = Color(0xFFFFB955),
    onSecondary = Color(0xFF452B00),
    secondaryContainer = Color(0xFF633F00),
    onSecondaryContainer = Color(0xFFFFEEDD),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0C141E),
    onBackground = Color(0xFFDBE3F1),
    surface = Color(0xFF0C141E),
    onSurface = Color(0xFFDBE3F1),
    surfaceVariant = Color(0xFF18202A),
    onSurfaceVariant = Color(0xFFC4C6CF),
    outline = Color(0xFF8E9199),
    outlineVariant = Color(0xFF43474E),
)

private val IndustrialTypography = Typography(
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

@Composable
fun FactoryAuditTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = IndustrialTypography,
        content = content,
    )
}
