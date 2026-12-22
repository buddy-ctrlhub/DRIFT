package com.alaaalali.drift.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp


val DriftSnore = Color(0xFFF0B25E)
val DriftNoise = Color(0xFF5C6B7B)
val DriftPhaseLight = Color(0xFF4DD0B8)
val DriftPhaseDeep = Color(0xFF6E8BEF)
val DriftPhaseRem = Color(0xFFC79BF2)
val DriftPhaseAwake = Color(0xFFEF8080)

/**
 * 01 Spaltglut: one light colour. All tokens exactly from the m1 CSS in
 * drift-designs/mix.html (--p-*).
 */
data class SpaltPalette(
    val id: String,
    val name: String,
    val bg: Color,
    val rgb: Color,
    val rgb2: Color,
    val rgb3: Color,
    val hot: Color,
    val white: Color,
    val clock: Color,
    val soft: Color,
    val sub: Color,
    val kick: Color,
    val muted: Color,
    val dim: Color,
    val nav: Color,
    val navline: Color,
    val ink: Color,
    val on: Color,
)

val SpaltPalettes = listOf(
    SpaltPalette(
        "rot", "Rotglut", Color(0xFF050202),
        Color(0xFFFF7A63), Color(0xFFFF5A3C), Color(0xFFFF6E50), Color(0xFFFFD0B2), Color(0xFFFFF4EE),
        Color(0xFFFF9782), Color(0xFFFFB3A3), Color(0xFFD08B7A), Color(0xFFC06A58), Color(0xFFB76352),
        Color(0xFF9B6E63), Color(0xFFC66C5A), Color(0xFFE2523A), Color(0xFF1A0604), Color(0xFF140503),
    ),
    SpaltPalette(
        "bernstein", "Bernstein", Color(0xFF080502),
        Color(0xFFFFB25E), Color(0xFFFF8828), Color(0xFFFFA046), Color(0xFFFFE7C4), Color(0xFFFFF8EC),
        Color(0xFFFFC27A), Color(0xFFFFD9AD), Color(0xFFD6A273), Color(0xFFC28A4E), Color(0xFFB07A45),
        Color(0xFF98734C), Color(0xFFBD8A52), Color(0xFFE8952E), Color(0xFF1C1003), Color(0xFF170D02),
    ),
    SpaltPalette(
        "mond", "Mondblau", Color(0xFF03050A),
        Color(0xFF8FB8FF), Color(0xFF5E8CFF), Color(0xFF78A4FF), Color(0xFFD6E8FF), Color(0xFFF4F9FF),
        Color(0xFFA9C8FF), Color(0xFFC4DBFF), Color(0xFF93A9CF), Color(0xFF7F97C2), Color(0xFF6F89B5),
        Color(0xFF647BA0), Color(0xFF829AC4), Color(0xFF6FA2FF), Color(0xFF081021), Color(0xFF060C1A),
    ),
    SpaltPalette(
        "salbei", "Salbei", Color(0xFF030705),
        Color(0xFF8FD6A8), Color(0xFF48B27A), Color(0xFF64C490), Color(0xFFD0F6E0), Color(0xFFF2FFF8),
        Color(0xFFA8E6C0), Color(0xFFC8F2DC), Color(0xFF92B8A2), Color(0xFF79A88A), Color(0xFF6A9679),
        Color(0xFF5E826A), Color(0xFF7EA98F), Color(0xFF56C48D), Color(0xFF04120B), Color(0xFF030D08),
    ),
    SpaltPalette(
        "amethyst", "Amethyst", Color(0xFF06030A),
        Color(0xFFC59BFF), Color(0xFF9862FF), Color(0xFFAC7AFF), Color(0xFFE8D4FF), Color(0xFFFAF5FF),
        Color(0xFFD3B3FF), Color(0xFFE2CCFF), Color(0xFFB09AC9), Color(0xFF9C84B8), Color(0xFF8A74A6),
        Color(0xFF876FA2), Color(0xFFA48CC0), Color(0xFFA274FF), Color(0xFF10061E), Color(0xFF0B0416),
    ),
    SpaltPalette(
        "kerze", "Kerze", Color(0xFF080503),
        Color(0xFFFFD6A4), Color(0xFFFFB06C), Color(0xFFFFC28A), Color(0xFFFFF0DC), Color(0xFFFFFCF4),
        Color(0xFFFFE0B8), Color(0xFFFFECD6), Color(0xFFD4BAA0), Color(0xFFC2A27E), Color(0xFFB09472),
        Color(0xFF8C765C), Color(0xFFBFA07C), Color(0xFFFFC987), Color(0xFF1D1308), Color(0xFF160E05),
    ),
)

fun spaltPalette(id: String?): SpaltPalette =
    SpaltPalettes.firstOrNull { it.id == id } ?: SpaltPalettes.first { it.id == "mond" }

/** Aktive Lichtfarbe der ganzen App; Standard ist Mondblau, nicht Rotglut. */
var ActiveSpaltPalette by mutableStateOf(SpaltPalettes[2])

val DriftBg: Color get() = ActiveSpaltPalette.bg
val DriftSurface: Color get() = ActiveSpaltPalette.ink
val DriftSurface2: Color get() = lerp(ActiveSpaltPalette.ink, ActiveSpaltPalette.rgb, 0.12f)
val DriftAccent: Color get() = ActiveSpaltPalette.rgb
val DriftAccentDim: Color get() = ActiveSpaltPalette.muted
val DriftText: Color get() = ActiveSpaltPalette.white
val DriftTextMuted: Color get() = ActiveSpaltPalette.sub
val DriftDanger = Color(0xFFEF8080)
