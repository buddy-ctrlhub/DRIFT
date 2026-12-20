package com.alaaalali.drift.ui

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
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alaaalali.drift.R
import com.alaaalali.drift.data.Alarm
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.data.UiNight
import com.alaaalali.drift.ui.theme.DriftDisplay
import com.alaaalali.drift.ui.theme.DriftMono
import com.alaaalali.drift.ui.theme.DriftSans
import com.alaaalali.drift.ui.theme.SpaltPalette
import com.alaaalali.drift.ui.theme.spaltPalette
import java.time.LocalTime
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
    onTrends: () -> Unit,
    onAlarm: () -> Unit,
    onSettings: () -> Unit,
) {
    val ctx = LocalContext.current
    val palette = com.alaaalali.drift.ui.theme.ActiveSpaltPalette
    var ambient by remember { mutableStateOf(true) }
    var alarm by remember { mutableStateOf<Alarm?>(null) }
    LaunchedEffect(Unit) {
        // Store reads can wait on the :whisper write lock: keep them off the main thread.
        withContext(Dispatchers.IO) {
            ambient = ambientFxEnabled(ctx)
            alarm = DriftStore.alarmsOrEmpty(ctx).firstOrNull { it.enabled }
        }
    }

    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalTime.now()
            delay(15_000)
        }
    }
    val clockText = "%02d:%02d".format(now.hour, now.minute)

    val batteryPct = remember {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val sc = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        if (lvl >= 0 && sc > 0) lvl * 100 / sc else null
    }

    val sans = DriftSans
    val mono = DriftMono

    // Ruhiges Atmen: CSS slitPulse 5.4s / glowPulse 6.4s, alternate, ease-in-out.
    // Bei „Ruhige Effekte“ aus bleibt das Licht statisch, ohne Glow-Radials.
    val breath by rememberInfiniteTransition(label = "breath").animateFloat(
        initialValue = 0.74f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(5400, easing = EaseInOut), RepeatMode.Reverse),
        label = "slitPulse",
    )
    val lightBreath = if (ambient) breath else 0.8f

    Box(Modifier.fillMaxSize().background(palette.bg)) {
        if (ambient) SpaltAmbient(palette = palette, breath = breath)
        SpaltLight(palette = palette, breath = lightBreath)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = (1.25f * EM).dp, end = (3.2f * EM).dp, top = (1.35f * EM).dp, bottom = (1.1f * EM).dp),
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
                PaneMeter(Modifier.padding(vertical = (0.5f * EM).dp))
                Text(
                    (alarm?.let { stringResource(R.string.home_alarm_window, it.windowMinutes) } ?: stringResource(R.string.home_no_alarm)).uppercase(),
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
                VoiceWave(palette = palette, active = recording)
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
                    onClick = if (recording) onStopRecording else onSleepClick,
                )
                if (errorText != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.home_error, errorText),
                        fontFamily = sans,
                        fontSize = (0.7f * EM).sp,
                        color = com.alaaalali.drift.ui.theme.DriftDanger,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height((1f * EM).dp))
                StatsRow(
                    palette = palette,
                    mono = mono,
                    sans = sans,
                    alarmValue = alarm?.takeIf { it.enabled }?.let { fmtMinuteOfDay(it.latestMinute) } ?: stringResource(R.string.common_off),
                    nightValue = lastNight?.let { fmtDurationShort(ctx, it.endedAtMs - it.startedAtMs) } ?: "–",
                    onAlarm = onAlarm,
                    onLastReport = onLastReport,
                )
            }

            // .nav
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                NavItem(stringResource(R.string.nav_home), palette, mono, on = true) {}
                NavItem(stringResource(R.string.nav_alarm), palette, mono) { onAlarm() }
                NavItem(stringResource(R.string.nav_trends), palette, mono) { onTrends() }
                NavItem(stringResource(R.string.nav_more), palette, mono) { onSettings() }
            }
        }
    }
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
 * weitere Amplitude während der Aufnahme (is-rec). Reduced motion hält sie still.
 */
@Composable
private fun VoiceWave(palette: SpaltPalette, active: Boolean = false) {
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
    val phase by rememberInfiniteTransition(label = "wave").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(if (active) 800 else 4200, easing = EaseInOut),
            RepeatMode.Reverse,
        ),
        label = "waveIdle",
    )
    val amp = when {
        motion <= 0f -> if (active) 0.9f else 0.96f
        active -> 0.55f + 0.55f * phase
        else -> 0.92f + 0.08f * phase
    }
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
                    val wobble = if (active && motion > 0f) 1f + 0.1f * kotlin.math.sin(i * 0.8f + phase * 6.283f) else 1f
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
            Spacer(Modifier.width((0.55f * EM).dp))
            Text(
                if (recording) stringResource(R.string.stop_button).uppercase() else stringResource(R.string.home_sleep_button),
                fontFamily = mono,
                fontSize = (0.74f * EM).sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (0.16f * EM * 0.74f).sp,
                color = if (recording) ink else palette.soft,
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
        Column {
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

@Composable
private fun NavItem(label: String, palette: SpaltPalette, mono: FontFamily, on: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .pressScale(interaction)
                .clickable(
                    interactionSource = interaction,
                    indication = LocalIndication.current,
                    role = Role.Button,
                    onClick = onClick,
                )
                // Minimum target inside the clickable node: the whole 48dp area reacts.
                .heightIn(min = 48.dp)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                fontFamily = mono,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = (0.14f * EM * 0.54f).sp,
                color = if (on) palette.clock else palette.nav,
            )
        }
        Box(
            Modifier
                .padding(top = (0.22f * EM).dp)
                .width((1.2f * EM).dp)
                .height((0.15f * EM).dp)
                .background(if (on) palette.navline else Color.Transparent)
        )
    }
}

/** m1 background + ::before: zwei weiche Radials, die mit der Spalte atmen. */
@Composable
private fun SpaltAmbient(palette: SpaltPalette, breath: Float) {
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val c = Offset(size.width - 1.92f * EM * density, size.height / 2)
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

/** Die Lichtspalte selbst (2.4em–4.2em wie im CSS), ruhig atmend, ohne Interaktion. */
@Composable
private fun SpaltLight(palette: SpaltPalette, breath: Float) {
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val em = EM * density
                val cx = size.width - 1.92f * em
                val top = 2.4f * em
                val bottom = size.height - 4.2f * em
                val alpha = 0.74f + 0.26f * breath
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, palette.rgb2.copy(alpha = 0.42f * alpha), Color.Transparent),
                        startX = cx - 1.5f * em,
                        endX = cx + 1.5f * em,
                    ),
                    topLeft = Offset(cx - 1.5f * em, top),
                    size = Size(3f * em, bottom - top),
                )
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, palette.rgb2.copy(alpha = 0.16f * alpha), Color.Transparent),
                        startX = cx - 5f * em,
                        endX = cx + 5f * em,
                    ),
                    topLeft = Offset(cx - 5f * em, top),
                    size = Size(10f * em, bottom - top),
                )
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0f to palette.rgb.copy(alpha = 0f),
                        0.16f to palette.rgb,
                        0.5f to palette.hot,
                        0.84f to palette.rgb,
                        1f to palette.rgb.copy(alpha = 0f),
                        startY = top,
                        endY = bottom,
                    ),
                    topLeft = Offset(cx - 0.34f * em / 2, top),
                    size = Size(0.34f * em, bottom - top),
                    cornerRadius = CornerRadius(0.34f * em / 2),
                )
            }
    )
}
