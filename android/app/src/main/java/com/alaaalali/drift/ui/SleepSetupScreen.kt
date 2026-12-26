package com.alaaalali.drift.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.alaaalali.drift.R
import com.alaaalali.drift.data.Alarm
import com.alaaalali.drift.data.Alarms
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.ui.theme.ActiveSpaltPalette
import com.alaaalali.drift.ui.theme.DriftDanger
import com.alaaalali.drift.ui.theme.DriftMono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val EM = 16f

@Composable
fun SleepSetupScreen(
    onBack: () -> Unit,
    onStart: () -> Unit,
    micDenied: Boolean = false,
    startError: String? = null,
) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val notifMissing = remember(resumeTick) {
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    }
    var alarm by remember { mutableStateOf<Alarm?>(null) }
    LaunchedEffect(resumeTick) {
        // Store reads can wait on the :whisper write lock: keep them off the main thread.
        alarm = withContext(Dispatchers.IO) {
            Alarms.nextAlarm(DriftStore.alarmsOrEmpty(ctx), System.currentTimeMillis())
        }
    }
    val p = ActiveSpaltPalette
    val next = alarm

    Column(
        modifier = Modifier
            .fillMaxSize()
            .paneBackground()
            // Landscape or large fonts must still reach the start button.
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        PaneKicker(stringResource(R.string.sleep_setup_title))
        Spacer(Modifier.height((0.08f * EM).dp))
        PaneHero(
            big = next?.let { fmtMinuteOfDay(it.latestMinute) } ?: "–",
            unit = if (next != null) stringResource(R.string.report_alarm_latest) else "",
        )
        Spacer(Modifier.height((0.26f * EM).dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PaneSub(stringResource(R.string.sleep_setup_place), Modifier.weight(1f))
            InfoDot(stringResource(R.string.sleep_setup_place_info))
        }
        Spacer(Modifier.height((0.5f * EM).dp))
        Text(
            text = stringResource(R.string.sleep_setup_intro),
            fontFamily = DriftMono,
            fontSize = (0.5f * EM).sp,
            lineHeight = (1.4f * 0.5f * EM).sp,
            color = p.muted,
        )
        Spacer(Modifier.height((0.85f * EM).dp))
        PaneFacts(
            listOf(
                (next?.let { fmtMinuteOfDay(it.latestMinute) } ?: "–") to stringResource(R.string.report_alarm_latest),
                (next?.let { stringResource(R.string.alarm_editor_window_value, it.windowMinutes) } ?: "–") to stringResource(R.string.alarm_editor_window),
            )
        )
        Spacer(Modifier.height((1f * EM).dp))
        PaneButton(stringResource(R.string.sleep_setup_start), onStart)
        Spacer(Modifier.height((0.5f * EM).dp))
        Text(
            text = stringResource(R.string.sleep_setup_starts_hint),
            fontFamily = DriftMono,
            fontSize = (0.5f * EM).sp,
            lineHeight = (1.4f * 0.5f * EM).sp,
            color = p.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (micDenied) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.sleep_setup_mic_denied),
                fontSize = (0.7f * EM).sp,
                color = DriftDanger,
            )
        }
        if (startError != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = friendlyError(ctx, startError),
                fontSize = (0.7f * EM).sp,
                color = DriftDanger,
            )
        }
        if (notifMissing) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.sleep_setup_notif_missing),
                fontSize = (0.68f * EM).sp,
                color = p.muted,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height((0.7f * EM).dp))
        PaneButton(stringResource(R.string.common_cancel), onBack, dot = false, ghost = true)
    }
}
