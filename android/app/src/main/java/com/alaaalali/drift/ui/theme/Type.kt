package com.alaaalali.drift.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.alaaalali.drift.R

/** Die Designsprache der App: Instrument Sans als Grundschrift. */
val DriftSans = FontFamily(Font(R.font.instrument_sans))
val DriftMono = FontFamily(Font(R.font.ibm_plex_mono))

/** Hierarchy: Display (Medium, tight) > Titel (SemiBold) > Body (Sans) > Mono-Mikro. */
val DriftDisplay = TextStyle(
    fontFamily = DriftSans,
    fontWeight = FontWeight.Medium,
    fontSize = 44.sp,
    letterSpacing = (-0.03f).em,
)

val DriftTitle = TextStyle(
    fontFamily = DriftSans,
    fontWeight = FontWeight.SemiBold,
    fontSize = 26.sp,
    lineHeight = 32.sp,
    letterSpacing = (-0.02f).em,
)

val DriftTypography = Typography(
    headlineLarge = TextStyle(fontFamily = DriftSans, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 40.sp, letterSpacing = (-0.03f).em),
    headlineMedium = DriftTitle,
    titleLarge = TextStyle(fontFamily = DriftSans, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 26.sp),
    bodyLarge = TextStyle(fontFamily = DriftSans, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = DriftSans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = DriftSans, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = DriftMono, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
)

// Mono only for micro labels and numbers: uppercase, wide tracking.
// The bundled Plex Mono has one static face, so requesting Medium would be synthesized.
val MonoLabel = TextStyle(fontFamily = DriftMono, fontWeight = FontWeight.Normal, fontSize = 11.sp, letterSpacing = 0.14f.em)
val MonoMicro = TextStyle(fontFamily = DriftMono, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.14f.em)
