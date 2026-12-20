package com.alaaalali.drift.ui

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.alaaalali.drift.alarm.AlarmScheduler
import com.alaaalali.drift.data.AlarmConfig
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.health.HealthReader
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftSurface2
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted

@Composable
fun AlarmScreen(
    onBack: () -> Unit,
    onRequestHealth: () -> Unit,
    healthRefreshKey: Int,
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

    var cfg by remember { mutableStateOf(DriftStore.alarmConfig(ctx)) }

    fun apply(next: AlarmConfig) {
        cfg = next
        DriftStore.saveAlarmConfig(ctx, next)
        AlarmScheduler.scheduleNext(ctx)
    }

    val hcAvailable = remember(resumeTick) { HealthReader.available(ctx) }
    val smartCapable = remember(resumeTick, healthRefreshKey) { AlarmScheduler.smartCapable(ctx) }
    val exactOk = remember(resumeTick) {
        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (Build.VERSION.SDK_INT >= 31) am.canScheduleExactAlarms() else true
        } catch (_: Throwable) {
            true
        }
    }
    val batteryOk = remember(resumeTick) {
        try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(ctx.packageName)
        } catch (_: Throwable) {
            true
        }
    }

    val window = cfg.windowMinutes
    val start = cfg.startMinute
    val latest = ((start + window) % 1440 + 1440) % 1440
    val now = System.currentTimeMillis()

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(DriftBg),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column {
                BackRow(onBack = onBack)
                Spacer(Modifier.height(4.dp))
                DriftScreenTitle("Wecker", "Smart im Weckfenster – oder ehrlich zur Spätestens-Zeit")
            }
        }

        item {
            SectionCard(title = "Wecker") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Wecker aktiv", style = MaterialTheme.typography.titleLarge, color = DriftText)
                        Text(
                            if (cfg.enabled) "Weckfenster ${fmtMinuteOfDay(start)} – ${fmtMinuteOfDay(latest)}" else "Kein Alarm gestellt",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                        )
                    }
                    Switch(
                        checked = cfg.enabled,
                        onCheckedChange = { apply(cfg.copy(enabled = it)) },
                        modifier = Modifier.semantics { contentDescription = "Wecker aktiv" },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = DriftBg,
                            checkedTrackColor = DriftAccent,
                            uncheckedThumbColor = DriftTextMuted,
                            uncheckedTrackColor = DriftSurface2,
                        ),
                    )
                }
                Spacer(Modifier.height(10.dp))
                StepperRow(
                    label = "Fensterbeginn",
                    value = fmtMinuteOfDay(start),
                    onMinus = { apply(cfg.copy(startMinute = (start - 5 + 1440) % 1440)) },
                    onPlus = { apply(cfg.copy(startMinute = (start + 5) % 1440)) },
                    minusEnabled = window < 1435,
                    plusEnabled = window > 5,
                )
                StepperRow(
                    label = "Spätestens",
                    value = fmtMinuteOfDay(latest),
                    onMinus = { apply(cfg.copy(latestMinute = (latest - 5 + 1440) % 1440)) },
                    onPlus = { apply(cfg.copy(latestMinute = (latest + 5) % 1440)) },
                    minusEnabled = window > 5,
                    plusEnabled = window < 1435,
                )
                Text(
                    "Weckfenster: ${fmtDurationMs(window * 60_000L)} · Zeiten in 5-Minuten-Schritten",
                    style = MaterialTheme.typography.labelMedium,
                    color = DriftTextMuted,
                )
            }
        }

        item {
            SectionCard(title = "Smart wecken") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Leichtschlaf im Fenster", style = MaterialTheme.typography.titleLarge, color = DriftText)
                        Text(
                            when {
                                !cfg.smart -> "Aus: Der Wecker klingelt immer zur Spätestens-Zeit."
                                smartCapable -> "An: klingelt im Leichtschlaf zwischen ${fmtMinuteOfDay(start)} und ${fmtMinuteOfDay(latest)}. Bei Tiefschlaf wird in 10-Minuten-Schritten gewartet, spätestens zur Endzeit."
                                else -> "An, aber ohne Health-Connect-Signal nicht wirksam: Der Wecker klingelt zur Spätestens-Zeit."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                        )
                    }
                    Switch(
                        checked = cfg.smart,
                        onCheckedChange = { apply(cfg.copy(smart = it)) },
                        modifier = Modifier.semantics { contentDescription = "Smart wecken" },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = DriftBg,
                            checkedTrackColor = DriftAccent,
                            uncheckedThumbColor = DriftTextMuted,
                            uncheckedTrackColor = DriftSurface2,
                        ),
                    )
                }
                Spacer(Modifier.height(10.dp))
                when {
                    !hcAvailable -> Text(
                        "Health Connect ist auf diesem Gerät nicht verfügbar. Schlafphasen können nicht gelesen werden – es wird nichts geschätzt.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                    )
                    !smartCapable -> {
                        Text(
                            "Health Connect ist installiert, aber DRIFT darf keine Schlafdaten lesen. Ohne Lesezugriff nutzt der Wecker den ehrlichen Fallback zur Spätestens-Zeit.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                        )
                        Spacer(Modifier.height(8.dp))
                        DriftSecondaryButton("Health Connect verbinden", onRequestHealth)
                    }
                    else -> Text(
                        "Health Connect verbunden: DRIFT liest die letzte Schlafphase (nur lesen, bleibt lokal). Ohne frisches Signal oder bei Tiefschlaf gilt der Fallback zur Spätestens-Zeit.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                    )
                }
            }
        }

        item {
            SectionCard(title = "Nächster Alarm") {
                if (!cfg.enabled) {
                    Text("Wecker ist aus.", style = MaterialTheme.typography.titleLarge, color = DriftText)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Schalte den Wecker ein, damit DRIFT den exakten Alarm stellt – auch bei geschlossenem Prozess und im Standby.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                    )
                } else {
                    val trigger = AlarmScheduler.nextTriggerMs(ctx, cfg, now)
                    val isSmart = cfg.smart && smartCapable
                    Text(
                        if (trigger <= now) "Alarm wird jetzt geprüft (Fenster läuft)" else "Nächster Alarm: ${fmtDateTime(trigger)}",
                        style = MaterialTheme.typography.titleLarge,
                        color = DriftText,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (isSmart) "Modus: Smart (Health Connect) – Fenster ${fmtMinuteOfDay(start)} bis ${fmtMinuteOfDay(latest)}"
                        else "Modus: Spätestens-Zeit ${fmtMinuteOfDay(latest)}${if (cfg.smart) " (ehrlicher Fallback ohne Health-Connect-Daten)" else ""}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                    )
                }
            }
        }

        if (!exactOk) {
            item {
                SectionCard(title = "Exakte Alarme") {
                    Text(
                        "Android erlaubt DRIFT derzeit keine exakten Alarme. Der Wecker könnte sich dadurch verzögern.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                    )
                    Spacer(Modifier.height(10.dp))
                    DriftSecondaryButton(
                        "Exakte Alarme erlauben",
                        onClick = {
                            try {
                                ctx.startActivity(
                                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            } catch (_: Throwable) {
                            }
                        },
                    )
                }
            }
        }

        if (!batteryOk) {
            item {
                SectionCard(title = "Akku-Optimierung") {
                    Text(
                        "Android kann DRIFT im Hintergrund einschränken (Doze). Für zuverlässige Wecker und Nachtaufnahmen sollte die Akku-Optimierung für DRIFT ausgesetzt sein.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                    )
                    Spacer(Modifier.height(10.dp))
                    DriftSecondaryButton(
                        "Akku-Optimierung aussetzen",
                        onClick = {
                            try {
                                ctx.startActivity(
                                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            } catch (_: Throwable) {
                            }
                        },
                    )
                }
            }
        }

        item {
            SectionCard(title = "Klingelton & Ablauf") {
                Text(
                    "Klingelton: System-Wecker. Die Lautstärke steigt langsam an (Rampe über ca. 25 Sekunden), dazu Vibrieren im gleichen Rhythmus. „Schlummern“ verschiebt den Alarm um 10 Minuten, „Ich bin wach“ beendet ihn. Der Weckbildschirm erscheint über dem Sperrbildschirm.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriftTextMuted,
                )
            }
        }
    }
}
