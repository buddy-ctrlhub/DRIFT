package com.alaaalali.drift.ui

import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftDanger
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftSurface
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted
import com.alaaalali.drift.ui.theme.MonoLabel
import com.alaaalali.drift.ui.theme.MonoMicro

@Composable
fun RecordingScreen(
    elapsedLabel: String,
    onStop: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(durationMillis = 140, easing = EaseOut),
        label = "stopPress"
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
            text = "Aufnahme läuft lokal",
            style = MaterialTheme.typography.titleLarge,
            color = DriftText,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Mikrofon ist an. Audio bleibt nur auf diesem Gerät.",
            style = MaterialTheme.typography.bodyMedium,
            color = DriftTextMuted,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(24.dp))
        Surface(
            color = DriftSurface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, DriftAccent.copy(alpha = 0.24f)),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = elapsedLabel,
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (-0.04f).em,
                    ),
                    color = DriftAccent,
                )
                Spacer(Modifier.height(4.dp))
                Text(text = "LAUFENDE NACHT", style = MonoMicro, color = DriftTextMuted)
            }
        }

        Spacer(Modifier.weight(1f))

        Box(
            modifier = Modifier
                .size(180.dp)
                .scale(scale)
                .semantics {
                    role = Role.Button
                    contentDescription = "Aufnahme stoppen"
                }
                .clickable(interactionSource = interactionSource, indication = null, onClick = onStop),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(180.dp)
                    .background(color = DriftSurface, shape = CircleShape)
            )
            Box(
                modifier = Modifier
                    .size(136.dp)
                    .background(color = DriftDanger.copy(alpha = 0.16f), shape = CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("STOPP", style = MonoLabel, color = DriftDanger)
                    Spacer(Modifier.height(4.dp))
                    Text("AUFNAHME BEENDEN", style = MonoMicro, color = DriftTextMuted)
                }
            }
        }

        Spacer(Modifier.weight(1f))
        Text(
            text = "Wenn du stoppst, wird die Nacht gespeichert.",
            style = MaterialTheme.typography.bodyMedium,
            color = DriftTextMuted,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
    }
}
