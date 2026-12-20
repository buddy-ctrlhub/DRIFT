package com.alaaalali.drift.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftSurface
import com.alaaalali.drift.ui.theme.DriftSurface2
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted

@Composable
fun SleepSetupScreen(
    onBack: () -> Unit,
    onStart: () -> Unit,
) {
    val pulse by rememberInfiniteTransition(label = "sleepPulse").animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1400), RepeatMode.Reverse),
        label = "sleepPulseAlpha",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DriftBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(40.dp))
        Text(
            text = "Nacht vorbereiten",
            style = MaterialTheme.typography.headlineMedium,
            color = DriftText,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Leg das Handy flach auf den Tisch oder die Nachttischkante.",
            style = MaterialTheme.typography.bodyMedium,
            color = DriftTextMuted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Am besten an das Ladekabel hängen.",
            style = MaterialTheme.typography.bodyMedium,
            color = DriftTextMuted,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(36.dp))
        Box(
            modifier = Modifier
                .size(120.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(DriftSurface)
                .border(1.dp, DriftSurface2),
        ) {
            Column(
                modifier = Modifier
                    .padding(12.dp)
                    .align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(DriftSurface2)
                        .alpha(pulse),
                )
                Spacer(Modifier.height(6.dp))
                Text("Handy", style = MaterialTheme.typography.labelMedium, color = DriftTextMuted)
            }
        }

        Spacer(Modifier.height(32.dp))
        DriftPrimaryButton(
            text = "Aufnahme starten",
            onClick = onStart,
        )
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onBack) {
            Text("Abbrechen", color = DriftAccent, style = MaterialTheme.typography.labelLarge)
        }
    }
}
