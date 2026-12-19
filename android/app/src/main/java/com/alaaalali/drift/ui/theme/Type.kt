package com.alaaalali.drift.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.alaaalali.drift.R

/** Die Designsprache der App: Instrument Sans als Grundschrift. */
val DriftSans = FontFamily(Font(R.font.instrument_sans))
val DriftMono = FontFamily(Font(R.font.ibm_plex_mono))

val DriftTypography = Typography(
    headlineLarge = TextStyle(fontFamily = DriftSans, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 40.sp),
    headlineMedium = TextStyle(fontFamily = DriftSans, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 34.sp),
    titleLarge = TextStyle(fontFamily = DriftSans, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 26.sp),
    bodyLarge = TextStyle(fontFamily = DriftSans, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = DriftSans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = DriftSans, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = DriftMono, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
)

// Kleine Mono-Labels wie im m1-Design (em-basiert auf 16).
val MonoLabel = TextStyle(fontFamily = DriftMono, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 1.5.sp)
val MonoMicro = TextStyle(fontFamily = DriftMono, fontWeight = FontWeight.Medium, fontSize = 9.sp, letterSpacing = 1.3.sp)
