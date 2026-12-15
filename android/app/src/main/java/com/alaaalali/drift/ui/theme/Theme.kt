package com.alaaalali.drift.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DriftColors = darkColorScheme(
    primary = DriftAccent,
    onPrimary = ColorDark,
    secondary = DriftAccentDim,
    background = DriftBg,
    onBackground = DriftText,
    surface = DriftSurface,
    onSurface = DriftText,
    surfaceVariant = DriftSurface2,
    onSurfaceVariant = DriftTextMuted,
    error = DriftDanger,
    onError = ColorDark,
)

private val ColorDark = androidx.compose.ui.graphics.Color(0xFF0B0F14)

@Composable
fun DriftTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DriftColors,
        typography = DriftTypography,
        content = content
    )
}
