package com.alaaalali.drift.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

@Composable
fun DriftTheme(content: @Composable () -> Unit) {
    val p = ActiveSpaltPalette
    MaterialTheme(
        // Every role the app can touch comes from the palette; unfilled roles
        // would fall back to Material's purple baseline and leak into menus
        // and dialogs.
        colorScheme = darkColorScheme(
            primary = p.rgb,
            onPrimary = p.on,
            primaryContainer = lerp(p.ink, p.rgb, 0.25f),
            onPrimaryContainer = p.white,
            secondary = p.muted,
            onSecondary = p.on,
            secondaryContainer = lerp(p.ink, p.muted, 0.3f),
            onSecondaryContainer = p.white,
            tertiary = p.rgb3,
            onTertiary = p.on,
            background = p.bg,
            onBackground = p.white,
            surface = p.ink,
            onSurface = p.white,
            surfaceVariant = lerp(p.ink, p.rgb, 0.12f),
            onSurfaceVariant = p.sub,
            error = DriftDanger,
            onError = p.bg,
            outline = p.muted,
            outlineVariant = lerp(p.ink, p.muted, 0.4f),
            scrim = Color.Black,
            inverseSurface = p.white,
            inverseOnSurface = p.bg,
            inversePrimary = p.rgb2,
        ),
        typography = DriftTypography,
        content = content,
    )
}
