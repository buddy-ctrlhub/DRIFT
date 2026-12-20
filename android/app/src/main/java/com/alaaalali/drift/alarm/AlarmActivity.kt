package com.alaaalali.drift.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.ui.fmtMinuteOfDay
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftSurface
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted
import com.alaaalali.drift.ui.theme.DriftTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AlarmActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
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
        val reason = intent.getStringExtra(AlarmController.EXTRA_REASON) ?: "Wecker"
        startSound()
        setContent {
            DriftTheme {
                BackHandler { snooze(); finish() }
                AlarmRingScreen(
                    reason = reason,
                    latestLabel = fmtMinuteOfDay(DriftStore.alarmConfig(this).latestMinute),
                    onSnooze = { snooze(); finish() },
                    onWake = {
                        stopAll()
                        AlarmScheduler.scheduleNext(this)
                        finish()
                    },
                )
            }
        }
    }

    private fun startSound() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "drift:alarm").apply {
            setReferenceCounted(false)
            acquire(15 * 60 * 1000L)
        }
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        try {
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

    private fun snooze() {
        stopAll()
        AlarmScheduler.scheduleRingAt(this, System.currentTimeMillis() + 10 * 60_000L, "Schlummern · 10 Min")
    }

    private fun stopAll() {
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
        AlarmController.cancelNotification(this)
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        stopAll()
        scope.cancel()
        super.onDestroy()
    }
}

@Composable
private fun AlarmRingScreen(reason: String, latestLabel: String, onSnooze: () -> Unit, onWake: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(DriftBg)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 28.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("Wecker", style = MaterialTheme.typography.labelLarge, color = DriftAccent)
            Spacer(Modifier.height(14.dp))
            Text(
                "Guten Morgen",
                style = MaterialTheme.typography.headlineLarge,
                color = DriftText,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Text(reason, style = MaterialTheme.typography.bodyLarge, color = DriftTextMuted, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text("Spätestens-Zeit: $latestLabel", style = MaterialTheme.typography.labelMedium, color = DriftTextMuted)
            Spacer(Modifier.height(56.dp))
            Button(
                onClick = onWake,
                modifier = Modifier.fillMaxWidth().height(68.dp),
                shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.buttonColors(containerColor = DriftAccent),
            ) {
                Text("Ich bin wach", style = MaterialTheme.typography.titleLarge, color = DriftBg)
            }
            Spacer(Modifier.height(14.dp))
            OutlinedButton(
                onClick = onSnooze,
                modifier = Modifier.fillMaxWidth().height(64.dp),
                shape = RoundedCornerShape(20.dp),
            ) {
                Text("Schlummern · 10 Min", style = MaterialTheme.typography.bodyLarge, color = DriftText)
            }
            Spacer(Modifier.height(28.dp))
            Text(
                "Alles bleibt auf diesem Gerät.",
                style = MaterialTheme.typography.labelMedium,
                color = DriftTextMuted,
            )
        }
    }
}
