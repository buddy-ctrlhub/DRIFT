package com.alaaalali.drift.alarm

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.alaaalali.drift.R
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.ui.fmtMinuteOfDay
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted
import com.alaaalali.drift.ui.theme.DriftTheme
import com.alaaalali.drift.ui.theme.MonoLabel
import com.alaaalali.drift.ui.theme.MonoMicro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AlarmActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val reasonState = mutableStateOf("")
    private val alarmIdState = mutableStateOf<String?>(null)
    private val latestLabelState = mutableStateOf("–")
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var rampJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
        reasonState.value = intent.getStringExtra(AlarmController.EXTRA_REASON) ?: getString(R.string.alarm_reason_default)
        alarmIdState.value = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID)
        // A cold-started alarm process has no palette in memory; restore the saved
        // light colour. Store reads can wait on the :whisper lock, so off the main thread.
        scope.launch {
            val (latest, tone) = withContext(Dispatchers.IO) {
                com.alaaalali.drift.ui.theme.ActiveSpaltPalette =
                    com.alaaalali.drift.ui.theme.spaltPalette(DriftStore.palette(this@AlarmActivity))
                val a = DriftStore.alarmsOrEmpty(this@AlarmActivity).firstOrNull { it.id == alarmIdState.value }
                (a?.let { fmtMinuteOfDay(it.latestMinute) } ?: "–") to a?.tone
            }
            latestLabelState.value = latest
            startSound(tone)
        }
        setContent {
            DriftTheme {
                val reason = reasonState.value
                val alarmId = alarmIdState.value
                BackHandler { snooze(alarmId); finish() }
                AlarmRingScreen(
                    reason = reason,
                    latestLabel = latestLabelState.value,
                    onSnooze = { snooze(alarmId); finish() },
                    onWake = {
                        stopAll()
                        // App-level scope: a rotation mid re-arm must not leave all alarms cancelled.
                        AlarmScheduler.scheduleNextAsync(this@AlarmActivity, skipAlarmId = alarmId)
                        finish()
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        reasonState.value = intent.getStringExtra(AlarmController.EXTRA_REASON) ?: getString(R.string.alarm_reason_default)
        alarmIdState.value = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID)
        // A second alarm while this screen is open keeps ringing, but with its own tone.
        stopSound()
        scope.launch {
            val (latest, tone) = withContext(Dispatchers.IO) {
                val a = DriftStore.alarmsOrEmpty(this@AlarmActivity).firstOrNull { it.id == alarmIdState.value }
                (a?.let { fmtMinuteOfDay(it.latestMinute) } ?: "–") to a?.tone
            }
            latestLabelState.value = latest
            startSound(tone)
        }
    }

    /** Maps the stored tone key to a system ringtone, falling back to the alarm tone. */
    private fun toneUri(tone: String?): Uri? {
        val type = when (tone) {
            "bell" -> RingtoneManager.TYPE_RINGTONE
            "chime" -> RingtoneManager.TYPE_NOTIFICATION
            else -> RingtoneManager.TYPE_ALARM
        }
        return RingtoneManager.getDefaultUri(type)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    }

    private fun startSound(tone: String?) {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (wakeLock?.isHeld != true) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "drift:alarm").apply {
                setReferenceCounted(false)
                acquire(15 * 60 * 1000L)
            }
        }
        val uri = toneUri(tone)
        if (uri != null) try {
            val p = MediaPlayer()
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            p.setDataSource(this, uri)
            p.isLooping = true
            p.prepare()
            p.setVolume(0.12f, 0.12f)
            p.start()
            player = p
            rampJob = scope.launch {
                var v = 0.12f
                while (isActive && v < 1.0f) {
                    delay(1500)
                    v = (v + 0.06f).coerceAtMost(1.0f)
                    try {
                        p.setVolume(v, v)
                    } catch (_: Throwable) {
                    }
                }
            }
        } catch (_: Throwable) {
        }
        try {
            val vib = if (Build.VERSION.SDK_INT >= 31) {
                (getSystemService(VibratorManager::class.java)).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            val pattern = longArrayOf(0, 800, 800)
            if (Build.VERSION.SDK_INT >= 26) {
                vib.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(pattern, 0)
            }
            vibrator = vib
        } catch (_: Throwable) {
        }
    }

    private fun snooze(alarmId: String?) {
        stopAll()
        AlarmScheduler.scheduleSnoozeAt(this, System.currentTimeMillis() + 10 * 60_000L, alarmId)
    }

    /** Stops tone, ramp and vibration but keeps the notification and wake lock. */
    private fun stopSound() {
        rampJob?.cancel()
        rampJob = null
        try {
            player?.stop()
        } catch (_: Throwable) {
        }
        try {
            player?.release()
        } catch (_: Throwable) {
        }
        player = null
        try {
            vibrator?.cancel()
        } catch (_: Throwable) {
        }
        vibrator = null
    }

    private fun stopAll(keepNotification: Boolean = false) {
        stopSound()
        if (!keepNotification) AlarmController.cancelNotification(this)
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        // A rotation destroys the activity while the alarm keeps ringing: keep the
        // notification as the backup surface. Only snooze/wake remove it.
        stopAll(keepNotification = true)
        scope.cancel()
        super.onDestroy()
    }
}

@Composable
private fun AlarmRingScreen(reason: String, latestLabel: String, onSnooze: () -> Unit, onWake: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DriftBg)
            .padding(horizontal = 28.dp, vertical = 48.dp)
            // Landscape or large fonts must still reach snooze and wake.
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(stringResource(R.string.alarm_ring_label), style = MonoLabel, color = DriftAccent)
        Spacer(Modifier.height(14.dp))
        Text(
            stringResource(R.string.alarm_ring_morning),
            style = MaterialTheme.typography.headlineLarge.copy(letterSpacing = (-0.04f).em),
            color = DriftText,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(reason, style = MaterialTheme.typography.bodyLarge, color = DriftTextMuted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.alarm_ring_latest, latestLabel), style = MonoMicro, color = DriftTextMuted)
        Spacer(Modifier.height(56.dp))
        Button(
            onClick = onWake,
            modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp),
            shape = RoundedCornerShape(percent = 50),
            colors = ButtonDefaults.buttonColors(containerColor = DriftAccent),
        ) {
            Text(stringResource(R.string.alarm_ring_wake), style = MonoLabel, color = DriftBg)
        }
        Spacer(Modifier.height(14.dp))
        OutlinedButton(
            onClick = onSnooze,
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            shape = RoundedCornerShape(percent = 50),
            border = BorderStroke(1.dp, DriftAccent.copy(alpha = 0.24f)),
        ) {
            Text(stringResource(R.string.alarm_ring_snooze), style = MonoLabel, color = DriftText)
        }
        Spacer(Modifier.height(28.dp))
        Text(
            stringResource(R.string.alarm_ring_local),
            style = MonoMicro,
            color = DriftTextMuted,
        )
    }
}
