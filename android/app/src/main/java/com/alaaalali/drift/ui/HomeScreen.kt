package com.alaaalali.drift.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import com.alaaalali.drift.data.UiNight
import com.alaaalali.drift.ui.theme.DriftDisplay
import com.alaaalali.drift.ui.theme.DriftMono
import com.alaaalali.drift.ui.theme.DriftSans
import com.alaaalali.drift.ui.theme.SpaltPalette
import com.alaaalali.drift.ui.theme.spaltPalette
import java.time.LocalTime
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// 1em = 16 (CSS-Karte nutzt 10.2px, hier Handy-Maßstab; alle em-Werte unverändert übernommen).
private const val EM = 16f

@Composable
fun HomeScreen(
    lastNight: UiNight?,
    errorText: String? = null,
    recording: Boolean = false,
    elapsed: String = "00:00:00",
    onSleepClick: () -> Unit,
    onStopRecording: () -> Unit = {},
    onLastReport: () -> Unit,
    onAlarm: () -> Unit,
    onRetry: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val palette = com.alaaalali.drift.ui.theme.ActiveSpaltPalette
    // „Ruhige Effekte“ an: alle dekorativen Animationen (Rahmen, Ambient, Welle) stehen still.
    // Start from the last value read in this process, so the screen does not
    // flash the default for one frame before the store answers.
    var calm by remember { mutableStateOf(calmFxKnown()) }
    var alarm by remember { mutableStateOf<Alarm?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(resumeTick) {
        // Store reads can wait on the :whisper write lock: keep them off the main thread.
        val (c, a) = withContext(Dispatchers.IO) {
            calmFxEnabled(ctx) to Alarms.nextAlarm(DriftStore.alarmsOrEmpty(ctx), System.currentTimeMillis())
        }
        calm = c
        alarm = a
    }

    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            // Wake at the next minute edge: a 15 s tick showed a stale minute for up to 15 s.
            delay(60_000L - (System.currentTimeMillis() % 60_000L))
            now = LocalTime.now()
        }
    }
    val clockText = String.format(Locale.US, "%02d:%02d", now.hour, now.minute)
    // Convert nextWindow startMs using local calendar (never UTC modulo).
    val nextAlarmStart = remember(now, alarm) {
        alarm?.takeIf { it.enabled }?.let { a ->
            try {
                val cal = Calendar.getInstance().apply {
                    timeInMillis = Alarms.nextWindow(a, System.currentTimeMillis()).startMs
                }
                cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            } catch (_: Throwable) {
                a.startMinute
            }
        }
    }
    // A filled stop button must not end the night on an accidental tap.
    var confirmStop by remember { mutableStateOf(false) }

    // A real receiver instead of re-reading the sticky intent on every clock tick.
    var batteryPct by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(ctx) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val sc = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                batteryPct = if (lvl >= 0 && sc > 0) lvl * 100 / sc else null
            }
        }
        ContextCompat.registerReceiver(
            ctx, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { ctx.unregisterReceiver(receiver) }
    }

    val sans = DriftSans
    val mono = DriftMono

    val reducedMotion = remember(ctx) {
        try {
            android.provider.Settings.Global.getFloat(
                ctx.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) <= 0f
        } catch (_: Throwable) {
            false
        }
    }
    val animate = !calm && !reducedMotion
    // Ruhiges Atmen: CSS slitPulse 5.4s / glowPulse 6.4s, alternate, ease-in-out.
    val breath = rememberBreath(!animate)

    Box(Modifier.fillMaxSize().background(palette.bg)) {
        SpaltAmbient(palette = palette, breath = breath)
        SpaltLight(palette = palette, breath = breath, animate = animate)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = (1.25f * EM).dp, end = (1.25f * EM).dp, top = (1.35f * EM).dp, bottom = (1.1f * EM).dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // .top
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                DriftWordmark(color = palette.clock)
                TopLabel(batteryPct?.let { stringResource(R.string.home_battery_percent, it) } ?: stringResource(R.string.home_battery), mono, palette.kick)
            }

            // .main – scrolls when the screen is short (landscape) instead of clipping the CTA.
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(R.string.home_good_night).uppercase(),
                    fontFamily = sans,
                    fontSize = (0.6f * EM).sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (0.22f * EM * 0.6f).sp,
                    color = palette.kick,
                )
                Text(
                    clockText,
                    style = DriftDisplay.copy(
                        fontSize = (4f * EM).sp,
                        shadow = Shadow(palette.rgb2.copy(alpha = 0.3f), Offset(0f, 0f), 1.1f * EM),
                    ),
                    color = palette.clock,
                )
                Text(
                    (alarm?.let {
                        stringResource(
                            R.string.home_alarm_next,
                            nextAlarmStart?.let { m -> fmtMinuteOfDay(m) } ?: "–",
                            it.windowMinutes,
                        )
                    } ?: stringResource(R.string.home_no_alarm)).uppercase(),
                    fontFamily = mono,
                    fontSize = (0.5f * EM).sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = (0.18f * EM * 0.5f).sp,
                    color = palette.muted,
                )
                if (recording) {
                    Text(
                        elapsed,
                        // Tabular figures: the timer must not jitter while it counts.
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        fontFamily = mono,
                        fontSize = (0.62f * EM).sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (0.16f * EM * 0.62f).sp,
                        color = palette.muted,
                    )
                }
                VoiceWave(palette = palette, active = recording, animate = animate)
                Spacer(Modifier.height((0.8f * EM).dp))
                Text(
                    stringResource(R.string.home_tagline),
                    fontFamily = sans,
                    fontSize = (0.82f * EM).sp,
                    lineHeight = (1.55f * 0.82f * EM).sp,
                    color = palette.sub,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width((13f * EM).dp),
                )
                Spacer(Modifier.height((1f * EM).dp))
                TorchCta(
                    palette = palette,
                    mono = mono,
                    recording = recording,
                    onClick = if (recording) ({ confirmStop = true }) else onSleepClick,
                )
                if (errorText != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        friendlyError(ctx, errorText),
                        fontFamily = sans,
                        fontSize = (0.7f * EM).sp,
                        color = com.alaaalali.drift.ui.theme.DriftDanger,
                        textAlign = TextAlign.Center,
                    )
                    TextButton(onClick = onRetry) {
                        Text(
                            stringResource(R.string.retry),
                            fontFamily = sans,
                            fontSize = (0.72f * EM).sp,
                            color = palette.kick,
                        )
                    }
                }
                Spacer(Modifier.height((1f * EM).dp))
                StatsRow(
                    palette = palette,
                    mono = mono,
                    sans = sans,
                    alarmValue = alarm?.takeIf { it.enabled }?.let { fmtMinuteOfDay(it.latestMinute) } ?: stringResource(R.string.common_off),
                    nightValue = lastNight?.takeIf { it.status == "done" && it.endedAtMs > it.startedAtMs }
                        ?.let { fmtDurationShort(ctx, it.endedAtMs - it.startedAtMs) } ?: "–",
                    onAlarm = onAlarm,
                    onLastReport = onLastReport,
                )
            }
        }
    }
    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text(stringResource(R.string.stop_confirm_title)) },
            text = { Text(stringResource(R.string.stop_confirm_text)) },
            confirmButton = {
                TextButton(onClick = { confirmStop = false; onStopRecording() }) {
                    Text(stringResource(R.string.stop_confirm_yes))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmStop = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

/** The core reports English technical errors; the home screen shows the consequence and a next step. */
internal fun friendlyError(ctx: Context, raw: String): String = when {
    raw.contains("already recording", ignoreCase = true) -> ctx.getString(R.string.home_error_already)
    raw.contains("db", ignoreCase = true) || raw.contains("io", ignoreCase = true) ||
        raw.contains("storage", ignoreCase = true) || raw.contains("disk", ignoreCase = true) ->
        ctx.getString(R.string.home_error_storage)
    else -> ctx.getString(R.string.home_error_generic)
}

/** 5.4s breath between 0.74 and 1; a fixed value when calm, so no animation ticks. */
@Composable
private fun rememberBreath(calm: Boolean): Float {
    if (calm) return 0.8f
    val transition = rememberInfiniteTransition(label = "breath")
    val value by transition.animateFloat(
        initialValue = 0.74f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(5400, easing = EaseInOut), RepeatMode.Reverse),
        label = "slitPulse",
    )
    return value
}

@Composable
private fun TopLabel(text: String, font: FontFamily, color: Color) {
    Text(
        text,
        fontFamily = font,
        fontSize = (0.54f * EM).sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = (0.14f * EM * 0.54f).sp,
        color = color,
    )
}

// v-Werte der Voice-Welle aus Preview 2 (m2/markup, viewBox 0 0 380 100).
private val WAVE_BARS = floatArrayOf(
    8f, 14f, 10f, 22f, 34f, 26f, 18f, 30f, 44f, 36f, 24f, 38f, 52f, 42f, 30f, 46f,
    60f, 48f, 36f, 56f, 68f, 54f, 40f, 62f, 74f, 58f, 44f, 64f, 50f, 38f, 28f, 42f,
    54f, 46f, 34f, 24f, 32f, 22f, 16f, 24f, 18f, 12f, 16f, 10f, 14f, 8f, 6f,
)

/**
 * Voice-Welle aus Preview 2 (Nachtstimme): ruhiges Atmen im Idle (4.2s), schnellere und
 * weitere Amplitude während der Aufnahme (is-rec). Reduced motion und „Ruhige Effekte“
 * halten sie still.
 */
@Composable
private fun VoiceWave(palette: SpaltPalette, active: Boolean = false, animate: Boolean = true) {
    // Same signal Compose uses for reduced motion; the API to read it as a local is not in this version.
    val ctx = LocalContext.current
    val motion = remember(ctx) {
        try {
            android.provider.Settings.Global.getFloat(
                ctx.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        } catch (_: Throwable) {
            1f
        }
    }
    // No ticker at all in calm mode: the wave is really still, not just visually frozen.
    val phaseState: State<Float> = if (animate) {
        rememberInfiniteTransition(label = "wave").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(if (active) 800 else 4200, easing = EaseInOut),
                RepeatMode.Reverse,
            ),
            label = "waveIdle",
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    val phase = phaseState.value
    val amp = waveAmplitude(calm = !animate, active = active, phase = phase, reducedMotion = motion <= 0f)
    Box(
        Modifier
            .fillMaxWidth()
            .height((4.3f * EM).dp)
            .drawBehind {
                val n = WAVE_BARS.size
                val gap = size.width / n
                val cy = size.height / 2
                val scale = size.height / 100f
                for (i in 0 until n) {
                    val x = (i + 0.5f) * gap
                    // Ein gemeinsamer Atem für alle Balken; bei Aufnahme läuft eine Welle durch.
                    val wobble = if (active && animate && motion > 0f) 1f + 0.1f * kotlin.math.sin(i * 0.8f + phase * 6.283f) else 1f
                    val half = WAVE_BARS[i] * scale * amp * wobble / 2
                    // Echo hinten (wie der zweite, gedimmte Pfad im HTML), leicht versetzt.
                    drawLine(
                        color = palette.rgb.copy(alpha = 0.26f),
                        start = Offset(x, cy - half + 9f * scale),
                        end = Offset(x, cy + half + 9f * scale),
                        strokeWidth = gap * 0.34f,
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    )
                    drawLine(
                        color = palette.rgb,
                        start = Offset(x, cy - half),
                        end = Offset(x, cy + half),
                        strokeWidth = gap * 0.55f,
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    )
                }
            }
    )
}

@Composable
private fun TorchCta(palette: SpaltPalette, mono: FontFamily, recording: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    // While recording the CTA is a filled stop button, not the outlined sleep button.
    val ink = palette.ink
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = Modifier.fillMaxWidth().heightIn(min = (3f * EM).dp).pressScale(interaction),
        shape = RoundedCornerShape(percent = 50),
        color = if (recording) palette.rgb else palette.rgb.copy(alpha = 0.05f),
        border = if (recording) null else BorderStroke(1.dp, palette.rgb.copy(alpha = 0.42f)),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = EM.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size((0.44f * EM).dp)
                    .background(if (recording) ink else palette.rgb, CircleShape)
                    .drawBehind {
                        drawCircle((if (recording) ink else palette.rgb).copy(alpha = 0.4f), radius = size.minDimension * 1.4f)
                    }
            )
            Spacer(Modifier.width(8.dp))
            Text(
                if (recording) stringResource(R.string.stop_button).uppercase() else stringResource(R.string.home_sleep_button),
                fontFamily = mono,
                fontSize = (0.74f * EM).sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (0.16f * EM * 0.74f).sp,
                color = if (recording) ink else palette.soft,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun StatsRow(
    palette: SpaltPalette,
    mono: FontFamily,
    sans: FontFamily,
    alarmValue: String,
    nightValue: String,
    onAlarm: () -> Unit,
    onLastReport: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.rgb.copy(alpha = 0.24f)))
        Spacer(Modifier.height((0.75f * EM).dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((0.8f * EM).dp)) {
            Stat(alarmValue, stringResource(R.string.home_stat_alarm), palette, sans, mono, Modifier.weight(1f), onAlarm)
            Stat(nightValue, stringResource(R.string.home_stat_last_night), palette, sans, mono, Modifier.weight(1f), onLastReport)
        }
    }
}

@Composable
private fun Stat(
    value: String,
    label: String,
    palette: SpaltPalette,
    sans: FontFamily,
    mono: FontFamily,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(onClick = onClick, modifier = modifier.heightIn(min = 48.dp), color = Color.Transparent) {
        Column(verticalArrangement = Arrangement.Center) {
            Text(value, fontFamily = sans, fontSize = EM.sp, color = palette.soft)
            Text(
                label,
                fontFamily = mono,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = (0.16f * EM * 0.5f).sp,
                color = palette.muted,
            )
        }
    }
}

/** m1 background + ::before: zwei weiche Radials in der Screen-Mitte, die mit dem Rahmen atmen. */
@Composable
private fun SpaltAmbient(palette: SpaltPalette, breath: Float) {
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val c = Offset(size.width / 2, size.height / 2)
                drawRect(
                    Brush.radialGradient(
                        listOf(palette.rgb2.copy(alpha = 0.13f), Color.Transparent),
                        center = c,
                        radius = size.width * 0.6f,
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        listOf(palette.rgb3.copy(alpha = 0.16f * breath), Color.Transparent),
                        center = c,
                        radius = size.width * 0.4f,
                    )
                )
            }
    )
}

/**
 * Leuchtender Rahmen um die ganze App im Aurora-Charakter: geschichtete, weiche
 * Strokes und ein langsamer Farbwander entlang der Kante. Nur Farben und Alpha
 * animieren, die Geometrie bleibt still.
 */
@Composable
private fun SpaltLight(palette: SpaltPalette, breath: Float, animate: Boolean) {
    // Calm mode creates no transition at all; full effects wander the colors over 12s.
    val drift = if (animate) {
        val transition = rememberInfiniteTransition(label = "aurora")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(12000, easing = EaseInOut), RepeatMode.Reverse),
            label = "auroraDrift",
        )
        value
    } else {
        0f
    }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val inset = 6.dp.toPx()
                val topLeft = Offset(inset, inset)
                val frame = Size(size.width - inset * 2, size.height - inset * 2)
                val radius = CornerRadius(24.dp.toPx())
                // Ohne volle Effekte hält die Aurora ihre Farbe statt zu wandern.
                val w = drift
                // Start- und Endfarbe wandern zwischen den Lichtfarben; erster und
                // letzter Stop sind gleich, damit der Sweep keine Naht hat.
                val a = lerp(palette.rgb3, palette.hot, w)
                val b = lerp(palette.hot, palette.rgb, w)
                val c = lerp(palette.rgb, palette.rgb3, w)
                val brush = Brush.sweepGradient(
                    listOf(a, b, c, b, a),
                    center = Offset(size.width / 2, size.height / 2),
                )
                // Außen weit und leise, innen schmal und hell: Leuchten hinter Glas.
                drawRoundRect(brush, topLeft, frame, radius, alpha = 0.05f, style = Stroke(8.dp.toPx()))
                drawRoundRect(brush, topLeft, frame, radius, alpha = 0.10f, style = Stroke(5.dp.toPx()))
                drawRoundRect(brush, topLeft, frame, radius, alpha = 0.18f, style = Stroke(3.dp.toPx()))
                drawRoundRect(brush, topLeft, frame, radius, alpha = 0.55f + 0.15f * breath, style = Stroke(1.2f.dp.toPx()))
            }
    )
}
