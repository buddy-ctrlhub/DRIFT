package com.alaaalali.drift.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.alaaalali.drift.R
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftDanger
import com.alaaalali.drift.ui.theme.DriftSurface
import com.alaaalali.drift.ui.theme.DriftSurface2
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted
import com.alaaalali.drift.ui.theme.MonoLabel
import com.alaaalali.drift.ui.theme.MonoMicro

@Composable
fun SleepSetupScreen(
    onBack: () -> Unit,
    onStart: () -> Unit,
    micDenied: Boolean = false,
    startError: String? = null,
) {
    // One calm fade-in instead of a loop: a pulsing phone looks like an active recording.
    // animateFloatAsState follows the system motion duration scale (reduced motion snaps).
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val enter by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(durationMillis = 200, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)),
        label = "setupEnter",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DriftBg)
            // Landscape or large fonts must still reach the start button.
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(40.dp))
        DriftWordmark()
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.sleep_setup_title),
            style = MaterialTheme.typography.headlineMedium,
            color = DriftText,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.sleep_setup_place),
                style = MaterialTheme.typography.bodyMedium,
                color = DriftTextMuted,
            )
            Spacer(Modifier.width(6.dp))
            InfoDot(stringResource(R.string.sleep_setup_place_info))
        }

        Spacer(Modifier.height(36.dp))
        Box(
            modifier = Modifier
                .size(120.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(DriftSurface)
                .border(1.dp, DriftAccent.copy(alpha = 0.24f)),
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
                        .alpha(enter),
                )
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.sleep_setup_phone), style = MonoMicro, color = DriftTextMuted)
            }
        }

        Spacer(Modifier.height(32.dp))
        DriftPrimaryButton(
            text = stringResource(R.string.sleep_setup_start),
            onClick = onStart,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.sleep_setup_starts_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = DriftTextMuted,
            textAlign = TextAlign.Center,
        )
        if (micDenied) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.sleep_setup_mic_denied),
                style = MaterialTheme.typography.bodyMedium,
                color = DriftDanger,
            )
        }
        if (startError != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = startError,
                style = MaterialTheme.typography.bodyMedium,
                color = DriftDanger,
            )
        }
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onBack) {
            Text(stringResource(R.string.common_cancel).uppercase(), style = MonoLabel, color = DriftAccent)
        }
    }
}
