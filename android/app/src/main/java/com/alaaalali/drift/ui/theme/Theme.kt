package com.alaaalali.drift.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.lerp

@Composable
fun DriftTheme(content: @Composable () -> Unit) {
    val p = ActiveSpaltPalette
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = p.rgb,
            onPrimary = p.on,
            secondary = p.muted,
            background = p.bg,
            onBackground = p.white,
            surface = p.ink,
            onSurface = p.white,
            surfaceVariant = lerp(p.ink, p.rgb, 0.12f),
            onSurfaceVariant = p.sub,
            error = DriftDanger,
            onError = p.bg,
        ),
        typography = DriftTypography,
        content = content,
    )
}
