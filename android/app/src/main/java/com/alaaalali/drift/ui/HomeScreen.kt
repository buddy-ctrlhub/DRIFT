package com.alaaalali.drift.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftAccentDim
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftSurface
import com.alaaalali.drift.ui.theme.DriftTextMuted

@Composable
fun HomeScreen(
    lastSummary: String?,
    onSleepClick: () -> Unit,
    onSettingsClick: () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(durationMillis = 140),
        label = "sleepPress"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DriftBg)
            .padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(36.dp))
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

        Spacer(Modifier.weight(1f))

        Box(
            modifier = Modifier
                .size(220.dp)
                .scale(scale)
                .semantics {
                    role = Role.Button
                    contentDescription = "Schlafen starten"
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            pressed = true
                            tryAwaitRelease()
                            pressed = false
                        },
                        onTap = { onSleepClick() }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(220.dp)
                    .background(
                        brush = Brush.radialGradient(listOf(DriftAccent.copy(alpha = 0.25f), DriftSurface)),
                        shape = CircleShape
                    )
            )
            Box(
                modifier = Modifier
                    .size(176.dp)
                    .background(color = DriftSurface, shape = CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Schlafen", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(6.dp))
                    Text("Tippen zum Start", style = MaterialTheme.typography.labelMedium, color = DriftTextMuted)
                }
            }
        }

        Spacer(Modifier.weight(1f))

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Letzte Nacht", style = MaterialTheme.typography.labelMedium, color = DriftTextMuted)
            Text(
                text = lastSummary ?: "Noch keine Nacht aufgenommen",
                style = MaterialTheme.typography.bodyMedium,
                color = if (lastSummary == null) DriftTextMuted else MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
        }

        Spacer(Modifier.height(18.dp))
        TextButton(onClick = onSettingsClick) {
            Text("Einstellungen", color = DriftAccentDim)
        }
        Spacer(Modifier.height(8.dp))
    }
}
