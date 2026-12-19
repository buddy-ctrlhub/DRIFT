package com.alaaalali.drift.ui

import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alaaalali.drift.data.UiNight
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftSurface
import com.alaaalali.drift.ui.theme.DriftSurface2
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted

@Composable
fun HomeScreen(
    lastNight: UiNight?,
    nightsCount: Int,
    alarmSummary: String,
    errorText: String? = null,
    onSleepClick: () -> Unit,
    onLastReport: () -> Unit,
    onTrends: () -> Unit,
    onAlarm: () -> Unit,
    onSettings: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(durationMillis = 140, easing = EaseOut),
        label = "sleepPress"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DriftBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(24.dp))
        Text(
            text = "DRIFT",
            style = MaterialTheme.typography.labelLarge,
            color = DriftAccent,
            letterSpacing = MaterialTheme.typography.labelLarge.letterSpacing
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Schlaf ruhig aufnehmen.\nAlles bleibt auf deinem Gerät.",
            style = MaterialTheme.typography.bodyLarge,
            color = DriftTextMuted,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(26.dp))

        if (errorText != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = DriftSurface,
                shape = RoundedCornerShape(24.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, com.alaaalali.drift.ui.theme.DriftDanger),
            ) {
                Text(
                    "Fehler: $errorText",
                    modifier = Modifier.padding(14.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = com.alaaalali.drift.ui.theme.DriftDanger,
                )
            }
            Spacer(Modifier.height(12.dp))
        }

        Box(
            modifier = Modifier
                .size(204.dp)
                .scale(scale)
                .semantics {
                    role = Role.Button
                    contentDescription = "Schlafen starten"
                }
                .clickable(interactionSource = interactionSource, indication = null) { onSleepClick() },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(204.dp)
                    .background(
                        brush = Brush.radialGradient(listOf(DriftAccent.copy(alpha = 0.25f), DriftSurface)),
                        shape = CircleShape
                    )
            )
            Box(
                modifier = Modifier
                    .size(164.dp)
                    .background(color = DriftSurface, shape = CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Schlafen", style = MaterialTheme.typography.headlineMedium, color = DriftText)
                    Spacer(Modifier.height(6.dp))
                    Text("Tippen zum Start", style = MaterialTheme.typography.labelMedium, color = DriftTextMuted)
                }
            }
        }

        Spacer(Modifier.height(26.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = DriftSurface,
            shape = RoundedCornerShape(24.dp),
            onClick = onLastReport,
            enabled = lastNight != null,
        ) {
            Column(Modifier.padding(18.dp)) {
                Text("Letzte Nacht", style = MaterialTheme.typography.labelMedium, color = DriftTextMuted)
                Spacer(Modifier.height(6.dp))
                if (lastNight != null) {
                    Text(
                        "${fmtDate(lastNight.startedAtMs)} · ${fmtDurationMs(lastNight.endedAtMs - lastNight.startedAtMs)}",
                        style = MaterialTheme.typography.titleLarge,
                        color = DriftText
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${lastNight.snoreCount}× Schnarchen · ${lastNight.speechCount}× Sprechen · ${lastNight.noiseCount}× Geräusch",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted
                    )
                    if (lastNight.notes.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Notiz: ${lastNight.notes}",
                            style = MaterialTheme.typography.labelMedium,
                            color = DriftTextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Bericht ansehen ›", style = MaterialTheme.typography.labelLarge, color = DriftAccent)
                } else {
                    Text("Noch keine Nacht aufgenommen", style = MaterialTheme.typography.titleLarge, color = DriftText)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Tippe auf „Schlafen“, um die erste Nacht lokal aufzunehmen.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = DriftSurface,
            shape = RoundedCornerShape(24.dp),
            onClick = onAlarm,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Wecker", style = MaterialTheme.typography.labelMedium, color = DriftTextMuted)
                    Spacer(Modifier.height(4.dp))
                    Text(alarmSummary, style = MaterialTheme.typography.bodyLarge, color = DriftText)
                }
                Text("›", style = MaterialTheme.typography.titleLarge, color = DriftAccent)
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onTrends) {
                Text("Trends${if (nightsCount > 0) " ($nightsCount)" else ""}", color = DriftAccent, style = MaterialTheme.typography.labelLarge)
            }
            Box(Modifier.size(4.dp).background(DriftSurface2, CircleShape))
            TextButton(onClick = onAlarm) {
                Text("Wecker", color = DriftAccent, style = MaterialTheme.typography.labelLarge)
            }
            Box(Modifier.size(4.dp).background(DriftSurface2, CircleShape))
            TextButton(onClick = onSettings) {
                Text("Einstellungen", color = DriftAccent, style = MaterialTheme.typography.labelLarge)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
