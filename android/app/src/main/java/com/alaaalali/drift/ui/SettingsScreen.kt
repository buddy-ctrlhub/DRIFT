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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alaaalali.drift.BuildConfig
import com.alaaalali.drift.alarm.AlarmScheduler
import com.alaaalali.drift.data.DriftRepository
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.data.HomeUiState
import com.alaaalali.drift.health.HealthReader
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftAccentDim
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftDanger
import com.alaaalali.drift.ui.theme.DriftSurface
import com.alaaalali.drift.ui.theme.DriftSurface2
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted
import com.alaaalali.drift.ui.theme.MonoLabel
import com.alaaalali.drift.ui.theme.MonoMicro
import com.alaaalali.drift.ui.theme.SpaltPalettes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val appState by repo.state.collectAsStateWithLifecycle()
    // Retention during a recording would hold the engine mutex and starve the audio feed.
    val recording = appState is HomeUiState.Recording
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
    var hcMissing by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(healthRefreshKey, resumeTick) {
        // Health Connect is IPC: never block the UI thread with it.
        val granted = if (hcAvailable) {
            withContext(Dispatchers.IO) { HealthReader.grantedPermissions(ctx) }
        } else {
            emptySet()
        }
        hcGranted = granted.isNotEmpty()
        hcMissing = if (hcAvailable) HealthReader.missingNames(granted) else emptyList()
    }

    var retention by remember { mutableStateOf(DriftStore.DEFAULT_RETENTION_DAYS) }
    var palette by remember { mutableStateOf("rot") }
    var ambientFx by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        // The store is SQLite shared with :whisper – read it off the UI thread.
        withContext(Dispatchers.IO) {
            retention = try {
                DriftStore.retentionDays(ctx)
            } catch (_: Throwable) {
                // Keep the shown default: nothing is deleted from here on a failed read.
                DriftStore.DEFAULT_RETENTION_DAYS
            }
            palette = DriftStore.palette(ctx)
            ambientFx = ambientFxEnabled(ctx)
        }
    }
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
        val previous = retention
        retention = days
        cleanupMsg = null
        scope.launch(Dispatchers.IO) {
            if (!DriftStore.setRetentionDays(ctx, days)) {
                // Roll the chip back: the store still enforces the old value.
                retention = previous
                cleanupMsg = "Aufbewahrung konnte nicht gespeichert werden."
            }
        }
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
                                        com.alaaalali.drift.ui.theme.ActiveSpaltPalette = p
                                        scope.launch(Dispatchers.IO) { DriftStore.setPalette(ctx, p.id) }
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
                                        Text(
                                            p.name,
                                            style = MonoLabel,
                                            color = if (selected) p.soft else DriftTextMuted,
                                        )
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
            SectionCard(title = "Darstellung") {
                val setAmbient: (Boolean) -> Unit = { on ->
                    ambientFx = on
                    scope.launch(Dispatchers.IO) { DriftStore.set(ctx, KEY_AMBIENT_FX, if (on) "1" else "0") }
                }
                Row(
                    Modifier.fillMaxWidth().toggleable(value = ambientFx, role = Role.Switch, onValueChange = setAmbient),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Ruhige Effekte",
                            style = MaterialTheme.typography.titleLarge,
                            color = DriftText,
                        )
                        Text(
                            "Ambient-Licht auf der Startseite.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                        )
                    }
                    Switch(
                        checked = ambientFx,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = DriftBg,
                            checkedTrackColor = DriftAccent,
                            uncheckedThumbColor = DriftTextMuted,
                            uncheckedTrackColor = DriftSurface2,
                        ),
                    )
                }
            }
        }

        item {
            SectionCard(title = "Privatsphäre") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Text(
                        "Alles bleibt auf diesem Gerät.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = DriftText,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    InfoDot(
                        "Alles bleibt auf diesem Gerät. Kein Konto, keine Cloud, kein Upload – weder von Audio noch von Gesundheitsdaten.\n\n" +
                            "DRIFT nimmt nur während „Schlafen“ auf – und speichert kurze Event-Clips statt Rohaufnahmen. Geteilt wird nur, wenn du es antippst."
                    )
                }
            }
        }

        item {
            SectionCard(title = "Health Connect") {
                when {
                    !hcAvailable -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Nicht verfügbar auf diesem Gerät",
                                style = MaterialTheme.typography.titleLarge,
                                color = DriftText,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            InfoDot("Health Connect fehlt auf diesem Gerät – keine Schlafphasen, kein Puls. Der Smart-Wecker nimmt ehrlich die Spätestens-Zeit.")
                        }
                    }
                    hcGranted -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Verbunden – nur Lesen",
                                style = MaterialTheme.typography.titleLarge,
                                color = DriftText,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            InfoDot("DRIFT liest nur die Datentypen, die du in Health Connect erlaubst – und schreibt nichts zurück. Nichts wird hochgeladen.")
                        }
                        if (hcMissing.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Nicht erlaubt: ${hcMissing.joinToString(", ")} – in Health Connect freigeben.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = DriftTextMuted,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        DriftSecondaryButton("Berechtigungen ändern", onRequestHealth)
                    }
                    else -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Lesezugriff nicht erteilt",
                                style = MaterialTheme.typography.titleLarge,
                                color = DriftText,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            InfoDot("Erlaube DRIFT den Lesezugriff: Schlafphasen und Vitalwerte im Bericht, Leichtschlaf für den Smart-Wecker. Nur lesen.")
                        }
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
                            color = if (selected) DriftAccent.copy(alpha = 0.16f) else DriftSurface2,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, if (selected) DriftAccent else DriftAccent.copy(alpha = 0.24f)),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    "$d",
                                    style = MonoLabel,
                                    color = if (selected) DriftText else DriftTextMuted,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    "TAGE",
                                    style = MonoMicro,
                                    color = if (selected) DriftAccent else DriftTextMuted,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Text(
                        "Nächte älter als $retention Tage werden gelöscht.",
                        style = MonoMicro,
                        color = DriftTextMuted,
                        modifier = Modifier.weight(1f),
                    )
                    InfoDot("Nächte, die älter als $retention Tage sind, werden beim App-Start und auf Knopfdruck mit Clips, Transkripten und Notizen gelöscht.")
                }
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
                    enabled = !cleanupBusy && !recording,
                )
                if (recording) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Während einer Aufnahme nicht möglich – das Aufräumen hält die Aufnahme an.",
                        style = MonoMicro,
                        color = DriftTextMuted,
                    )
                }
                if (cleanupMsg != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(cleanupMsg.orEmpty(), style = MonoMicro, color = DriftTextMuted)
                }
            }
        }

        item {
            SectionCard(title = "Sprachmodell") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(if (modelReady) DriftAccent else DriftDanger, size = 10)
                    Text(
                        if (modelReady) "  Modell bereit · Transkription lokal" else "  Modell fehlt · Transkription nicht verfügbar",
                        style = MaterialTheme.typography.titleLarge,
                        color = DriftText,
                        modifier = Modifier.weight(1f),
                    )
                    InfoDot("Whisper base (q5_1, ca. 60 MB), Deutsch zuerst, nur auf Sprach-Clips. Unsichere Transkripte heißen ehrlich „unklar“.")
                }
            }
        }

        if (!batteryOk) {
            item {
                SectionCard(title = "Akku-Optimierung") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Text(
                            "Akku-Optimierung aussetzen empfohlen",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        InfoDot("Android kann DRIFT im Hintergrund drosseln. Für zuverlässige Aufnahmen und Wecker: Akku-Optimierung aussetzen – Knopf im Wecker-Screen.")
                    }
                }
            }
        }

        item {
            SectionCard(title = "Alle Daten löschen") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Text(
                        "Löscht alles außer Health Connect.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    InfoDot("Löscht alle Nächte, Clips, Notizen und Einstellungen – inklusive Wecker. Health Connect bleibt unberührt.")
                }
                Spacer(Modifier.height(10.dp))
                DriftSecondaryButton(
                    text = "Alle Daten löschen",
                    onClick = { showDeleteAll = true },
                    danger = true,
                    enabled = !deleteAllBusy && !recording,
                )
                if (recording) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Während einer Aufnahme nicht möglich – der Core lehnt das Löschen ab.",
                        style = MonoMicro,
                        color = DriftTextMuted,
                    )
                }
                if (deleteError != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(deleteError.orEmpty(), style = MonoMicro, color = DriftDanger)
                }
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = DriftSurface,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, DriftAccent.copy(alpha = 0.24f)),
            ) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("DRIFT ${BuildConfig.VERSION_NAME}", style = MonoLabel, color = DriftAccentDim)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Lokal. Ehrlich. Ruhig. Keine medizinische Diagnose.",
                        style = MonoMicro,
                        color = DriftTextMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    if (showDeleteAll && !recording) {
        ConfirmDialog(
            title = "Alle Daten löschen?",
            text = "Alles auf diesem Gerät löschen? Das kann nicht rückgängig gemacht werden.",
            confirmLabel = "Alle löschen",
            onConfirm = {
                showDeleteAll = false
                deleteAllBusy = true
                deleteError = null
                scope.launch {
                    // Cancel while the alarm ids still exist in the store; afterwards they
                    // are gone. Reads SQLite, so off the UI thread.
                    withContext(Dispatchers.IO) { AlarmScheduler.cancel(ctx) }
                    repo.deleteAll()
                        .onSuccess {
                            deleteAllBusy = false
                            onDataDeleted()
                        }
                        .onFailure {
                            deleteAllBusy = false
                            deleteError = "Löschen fehlgeschlagen: ${it.message ?: "unbekannter Fehler"}"
                            // The alarms were cancelled before the delete; nothing was
                            // deleted, so put them back instead of leaving them silent.
                            AlarmScheduler.scheduleNextAsync(ctx)
                        }
                }
            },
            onDismiss = { showDeleteAll = false },
        )
    }
}
