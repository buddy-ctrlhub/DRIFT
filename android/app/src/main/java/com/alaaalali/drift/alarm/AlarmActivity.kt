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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.core.view.WindowCompat
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alaaalali.drift.R
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.ui.PaneButton
import com.alaaalali.drift.ui.PaneHero
import com.alaaalali.drift.ui.PaneKicker
import com.alaaalali.drift.ui.PaneSub
import com.alaaalali.drift.ui.fmtMinuteOfDay
import com.alaaalali.drift.ui.paneBackground
import com.alaaalali.drift.ui.theme.ActiveSpaltPalette
import com.alaaalali.drift.ui.theme.DriftMono
import com.alaaalali.drift.ui.theme.DriftTheme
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
    @Volatile private var dismissed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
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
            if (!dismissed && !isFinishing && !isDestroyed) startSound(tone)
        }
        setContent {
            DriftTheme {
                val reason = reasonState.value
                val alarmId = alarmIdState.value
                BackHandler { snooze(alarmId); finish() }
                AlarmRingScreen(
                    reason = reason,
                    latestLabel = latestLabelState.value,
                    onSnooze = { dismissed = true; snooze(alarmId); finish() },
                    onWake = {
                        dismissed = true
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
        dismissed = false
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
            if (!dismissed && !isFinishing && !isDestroyed) startSound(tone)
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
            p.setVolume(0.12f, 0.12f)
            // prepareAsync: decoding the ringtone on the main thread can ANR the ringing screen.
            p.setOnPreparedListener { mp ->
                // Stopped or replaced while preparing: the callback must not restart it.
                if (player !== mp) return@setOnPreparedListener
                mp.start()
                rampJob = scope.launch {
                    var v = 0.12f
                    while (isActive && v < 1.0f) {
                        delay(1500)
                        v = (v + 0.06f).coerceAtMost(1.0f)
                        try {
                            mp.setVolume(v, v)
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
            p.setOnErrorListener { mp, _, _ ->
                if (player === mp) stopSound()
                true
            }
            player = p
            p.prepareAsync()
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
            vib.vibrate(VibrationEffect.createWaveform(pattern, 0))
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
        player?.setOnPreparedListener(null)
        player?.setOnErrorListener(null)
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
            .paneBackground()
            .windowInsetsPadding(WindowInsets.systemBars)
            .padding(horizontal = 24.dp, vertical = 40.dp)
            // Landscape or large fonts must still reach snooze and wake.
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        PaneKicker("${stringResource(R.string.alarm_ring_label)} · ${stringResource(R.string.alarm_ring_morning)}")
        Spacer(Modifier.height(2.dp))
        PaneHero(latestLabel, "")
        Spacer(Modifier.height(4.dp))
        PaneSub(reason, Modifier.fillMaxWidth())
        Spacer(Modifier.height(40.dp))
        PaneButton(stringResource(R.string.alarm_ring_wake), onWake, filled = true)
        Spacer(Modifier.height(10.dp))
        PaneButton(stringResource(R.string.alarm_ring_snooze), onSnooze, dot = false, ghost = true)
        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.alarm_ring_local),
            fontFamily = DriftMono,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            color = ActiveSpaltPalette.muted,
        )
    }
}
