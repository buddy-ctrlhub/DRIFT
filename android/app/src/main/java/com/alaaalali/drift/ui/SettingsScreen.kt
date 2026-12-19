package com.alaaalali.drift.ui

import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.alaaalali.drift.BuildConfig
import com.alaaalali.drift.data.DriftRepository
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.health.HealthReader
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftAccentDim
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftDanger
import com.alaaalali.drift.ui.theme.DriftSurface
import com.alaaalali.drift.ui.theme.DriftSurface2
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted
import com.alaaalali.drift.ui.theme.SpaltPalettes
import kotlinx.coroutines.launch

private val RETENTION_PRESETS = listOf(7, 14, 30, 90)

@Composable
fun SettingsScreen(
    repo: DriftRepository,
    onBack: () -> Unit,
    onRequestHealth: () -> Unit,
    healthRefreshKey: Int,
    onDataDeleted: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val hcAvailable = remember(resumeTick) { HealthReader.available(ctx) }
    var hcGranted by remember { mutableStateOf(false) }
    LaunchedEffect(healthRefreshKey, resumeTick) {
        hcGranted = hcAvailable && HealthReader.hasPermissions(ctx)
    }

    var retention by remember { mutableStateOf(DriftStore.retentionDays(ctx)) }
    var palette by remember { mutableStateOf(DriftStore.palette(ctx)) }
    var cleanupMsg by remember { mutableStateOf<String?>(null) }
    var cleanupBusy by remember { mutableStateOf(false) }
    var showDeleteAll by remember { mutableStateOf(false) }
    var deleteAllBusy by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val modelReady = remember(resumeTick) { repo.modelReady() }
    val batteryOk = remember(resumeTick) {
        try {
            (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
        } catch (_: Throwable) {
            true
        }
    }

    fun chooseRetention(days: Int) {
        retention = days
        DriftStore.setRetentionDays(ctx, days)
        cleanupMsg = null
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(DriftBg),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column {
                BackRow(onBack = onBack)
                Spacer(Modifier.height(4.dp))
                DriftScreenTitle("Einstellungen", "Privatsphäre, Health Connect, Aufbewahrung")
            }
        }

        item {
            SectionCard(title = "Licht") {
                Text(
                    "Welche Farbe soll dein Licht haben?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriftText,
                )
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (row in SpaltPalettes.chunked(2)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (p in row) {
                                val selected = palette == p.id
                                Surface(
                                    onClick = {
                                        palette = p.id
                                        DriftStore.setPalette(ctx, p.id)
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    color = if (selected) p.rgb.copy(alpha = 0.16f) else DriftSurface2,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, if (selected) p.rgb else DriftSurface2),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(Modifier.size(14.dp).background(p.rgb, CircleShape))
                                        Spacer(Modifier.width(8.dp))
                                        Text(p.name, style = MaterialTheme.typography.labelLarge, color = DriftText)
                                    }
                                }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "Privatsphäre") {
                Text(
                    "Alles bleibt auf diesem Gerät. Kein Konto, keine Cloud, kein Upload – weder von Audio noch von Gesundheitsdaten.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = DriftText,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Aufgenommen wird nur, solange du „Schlafen“ aktiv hast. Statt stundenlanger Rohaufnahmen speichert DRIFT nur kurze Event-Clips (Schnarchen, Sprache, Geräusche), Transkripte und Zusammenfassungen. Teilen findet nur statt, wenn du im Bericht auf „Bericht teilen“ tippst.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriftTextMuted,
                )
            }
        }

        item {
            SectionCard(title = "Health Connect") {
                when {
                    !hcAvailable -> {
                        Text("Nicht verfügbar auf diesem Gerät", style = MaterialTheme.typography.titleLarge, color = DriftText)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Health Connect ist nicht installiert. Schlafphasen, Puls, SpO₂ und Atemrate können nicht gelesen werden; der Smart-Wecker nutzt dann ehrlich die Spätestens-Zeit.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                        )
                    }
                    hcGranted -> {
                        Text("Verbunden – nur Lesen", style = MaterialTheme.typography.titleLarge, color = DriftText)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "DRIFT liest Schlafphasen, Herzfrequenz, Sauerstoffsättigung und Atemfrequenz für den Bericht und die letzte Schlafphase für den Smart-Wecker. Es werden keine Daten in Health Connect geschrieben und nichts hochgeladen.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                        )
                        Spacer(Modifier.height(10.dp))
                        DriftSecondaryButton("Berechtigungen ändern", onRequestHealth)
                    }
                    else -> {
                        Text("Lesezugriff nicht erteilt", style = MaterialTheme.typography.titleLarge, color = DriftText)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Health Connect ist installiert. Erlaube DRIFT den Lesezugriff, damit Schlafphasen und Vitalwerte im Bericht erscheinen und der Smart-Wecker den Leichtschlaf nutzen kann. Es wird nur gelesen.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                        )
                        Spacer(Modifier.height(10.dp))
                        DriftSecondaryButton("Health Connect verbinden", onRequestHealth)
                    }
                }
            }
        }

        item {
            SectionCard(title = "Aufbewahrung") {
                Text(
                    "Aufnahmen automatisch löschen nach",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriftText,
                )
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (d in RETENTION_PRESETS) {
                        val selected = retention == d
                        Surface(
                            onClick = { chooseRetention(d) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            color = if (selected) DriftAccent else DriftSurface2,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    "$d",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) DriftBg else DriftText,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    "Tage",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) DriftBg else DriftTextMuted,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Nächte, die älter als $retention Tage sind, werden beim App-Start und auf Knopfdruck mit Clips, Transkripten und Notizen gelöscht.",
                    style = MaterialTheme.typography.labelMedium,
                    color = DriftTextMuted,
                )
                Spacer(Modifier.height(10.dp))
                DriftSecondaryButton(
                    text = if (cleanupBusy) "Räumt auf …" else "Jetzt aufräumen",
                    onClick = {
                        cleanupBusy = true
                        cleanupMsg = null
                        scope.launch {
                            repo.enforceRetention(retention)
                                .onSuccess { deleted ->
                                    cleanupMsg = if (deleted > 0) "$deleted ältere ${if (deleted == 1) "Nacht" else "Nächte"} gelöscht."
                                    else "Nichts zu löschen – alle Nächte sind innerhalb von $retention Tagen."
                                }
                                .onFailure { cleanupMsg = "Aufräumen fehlgeschlagen: ${it.message ?: "unbekannter Fehler"}" }
                            cleanupBusy = false
                        }
                    },
                    enabled = !cleanupBusy,
                )
                if (cleanupMsg != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(cleanupMsg.orEmpty(), style = MaterialTheme.typography.labelMedium, color = DriftTextMuted)
                }
            }
        }

        item {
            SectionCard(title = "Sprachmodell") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(if (modelReady) DriftAccent else DriftDanger, size = 10)
                    Spacer(Modifier.height(0.dp))
                    Text(
                        if (modelReady) "  Modell bereit · Transkription lokal" else "  Modell fehlt · Transkription nicht verfügbar",
                        style = MaterialTheme.typography.titleLarge,
                        color = DriftText,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Whisper base (q5_1, ca. 60 MB), Deutsch zuerst, läuft nur auf Sprach-Clips direkt auf dem Gerät. Das Modell ist austauschbar (${DriftRepository.MODEL_FILE}); Transkripte sind Best-Effort und werden bei Unsicherheit als „unklar“ angezeigt.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriftTextMuted,
                )
            }
        }

        if (!batteryOk) {
            item {
                SectionCard(title = "Akku-Optimierung") {
                    Text(
                        "Android kann DRIFT im Hintergrund einschränken. Für zuverlässige Nachtaufnahmen und Wecker kannst du die Akku-Optimierung für DRIFT aussetzen – im Wecker-Bildschirm findest du dafür den passenden Knopf.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                    )
                }
            }
        }

        item {
            SectionCard(title = "Alle Daten löschen") {
                Text(
                    "Löscht alle Nächte, Clips, Transkripte, Notizen und Einstellungen (inklusive Wecker) von diesem Gerät. Health-Connect-Daten bleiben unberührt, weil DRIFT sie nie verändert.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriftTextMuted,
                )
                Spacer(Modifier.height(10.dp))
                DriftSecondaryButton(
                    text = "Alle Daten löschen",
                    onClick = { showDeleteAll = true },
                    danger = true,
                    enabled = !deleteAllBusy,
                )
                if (deleteError != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(deleteError.orEmpty(), style = MaterialTheme.typography.labelMedium, color = DriftDanger)
                }
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = DriftSurface,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, DriftSurface2),
            ) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("DRIFT ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelLarge, color = DriftAccentDim)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Lokal. Ehrlich. Ruhig. Keine medizinische Diagnose.",
                        style = MaterialTheme.typography.labelMedium,
                        color = DriftTextMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    if (showDeleteAll) {
        ConfirmDialog(
            title = "Alle Daten löschen?",
            text = "Alle Aufnahmen, Clips, Transkripte, Notizen und Einstellungen auf diesem Gerät löschen? Das kann nicht rückgängig gemacht werden.",
            confirmLabel = "Alle löschen",
            onConfirm = {
                showDeleteAll = false
                deleteAllBusy = true
                deleteError = null
                scope.launch {
                    repo.deleteAll()
                        .onSuccess {
                            deleteAllBusy = false
                            onDataDeleted()
                        }
                        .onFailure {
                            deleteAllBusy = false
                            deleteError = "Löschen fehlgeschlagen: ${it.message ?: "unbekannter Fehler"}"
                        }
                }
            },
            onDismiss = { showDeleteAll = false },
        )
    }
}
