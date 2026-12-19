package com.alaaalali.drift.ui

import android.content.Intent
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alaaalali.drift.data.Alarm
import com.alaaalali.drift.data.DriftRepository
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.data.UiEvent
import com.alaaalali.drift.data.UiNight
import com.alaaalali.drift.data.eventLabel
import com.alaaalali.drift.health.HealthNight
import com.alaaalali.drift.health.HealthReader
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftAccentDim
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftDanger
import com.alaaalali.drift.ui.theme.DriftSnore
import com.alaaalali.drift.ui.theme.DriftSurface
import com.alaaalali.drift.ui.theme.DriftSurface2
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted
import com.alaaalali.drift.ui.theme.MonoLabel
import com.alaaalali.drift.ui.theme.MonoMicro
import com.alaaalali.drift.util.AudioClipPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

// LazyColumn slots before the first event card: header, summary, timeline, health.
private const val EVENT_SLOT_OFFSET = 4

@Composable
fun ReportScreen(
    repo: DriftRepository,
    nightId: String,
    onBack: () -> Unit,
    onRequestHealth: () -> Unit,
    healthRefreshKey: Int,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision by repo.revision.collectAsStateWithLifecycle()

    var night by remember(nightId) { mutableStateOf<UiNight?>(null) }
    var events by remember(nightId) { mutableStateOf<List<UiEvent>>(emptyList()) }
    var loadError by remember(nightId) { mutableStateOf<String?>(null) }
    var selectedId by remember(nightId) { mutableStateOf<String?>(null) }
    var playingId by remember(nightId) { mutableStateOf<String?>(null) }
    var health by remember(nightId) { mutableStateOf<HealthNight?>(null) }
    var healthLoading by remember(nightId) { mutableStateOf(true) }
    var notesDraft by remember(nightId) { mutableStateOf("") }
    var notesInitialized by remember(nightId) { mutableStateOf(false) }
    var savingNotes by remember { mutableStateOf(false) }
    var notesSaved by remember { mutableStateOf(false) }
    var notesError by remember { mutableStateOf<String?>(null) }
    var showDelete by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }

    val listState = rememberLazyListState()
    val player = remember { AudioClipPlayer() }
    DisposableEffect(Unit) { onDispose { player.stop() } }

    LaunchedEffect(nightId) {
        val ov = repo.overview(nightId)
        if (ov == null) {
            loadError = "Nacht nicht gefunden"
        } else {
            night = ov
            if (!notesInitialized) {
                notesDraft = ov.notes
                notesInitialized = true
            }
        }
        repo.transcribeMissing(nightId)
    }

    LaunchedEffect(nightId, revision) {
        repo.overview(nightId)?.let { night = it }
        repo.events(nightId)
            .onSuccess { events = it }
            .onFailure { loadError = it.message ?: "Ereignisse konnten nicht geladen werden" }
    }

    LaunchedEffect(nightId, healthRefreshKey, night?.startedAtMs, night?.endedAtMs) {
        val n = night ?: return@LaunchedEffect
        healthLoading = true
        // Health Connect is IPC: never block the UI thread with it.
        health = withContext(Dispatchers.IO) {
            if (!HealthReader.available(ctx)) {
                HealthNight(available = false, granted = false)
            } else {
                val end = if (n.endedAtMs > n.startedAtMs) n.endedAtMs else System.currentTimeMillis()
                HealthReader.readNight(ctx, n.startedAtMs, end)
            }
        }
        healthLoading = false
    }

    fun selectFromMarker(ev: UiEvent) {
        selectedId = ev.id
        if (ev.clipPath.isNotEmpty()) {
            player.toggle(ev.clipPath) { playingId = it }
            playingId = player.currentPath
        }
        val idx = events.indexOfFirst { it.id == ev.id }
        if (idx >= 0) scope.launch { listState.animateScrollToItem(EVENT_SLOT_OFFSET + idx) }
    }

    fun toggleCard(ev: UiEvent) {
        selectedId = if (selectedId == ev.id) null else ev.id
    }

    Box(Modifier.fillMaxSize().background(DriftBg)) {
        val n = night
        if (n == null) {
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
                BackRow(onBack = onBack)
                Spacer(Modifier.height(24.dp))
                if (loadError != null) {
                    DriftScreenTitle("Bericht nicht verfügbar")
                    Spacer(Modifier.height(8.dp))
                    Text(loadError.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = DriftTextMuted)
                    Spacer(Modifier.height(16.dp))
                    DriftSecondaryButton("Zurück", onBack)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = DriftAccent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Bericht wird geladen …", style = MaterialTheme.typography.bodyMedium, color = DriftTextMuted)
                    }
                }
            }
            return@Box
        }

        // A live or interrupted night has no real end yet: use now instead of 0/start.
        val endMs = if (n.endedAtMs > n.startedAtMs) n.endedAtMs else System.currentTimeMillis()
        val dur = (endMs - n.startedAtMs).coerceAtLeast(1L)
        val running = n.status == "recording"
        var alarmCfg by remember { mutableStateOf<Alarm?>(null) }
        LaunchedEffect(Unit) {
            // Store reads can wait on the :whisper write lock: keep them off the main thread.
            alarmCfg = withContext(Dispatchers.IO) { DriftStore.alarmsOrEmpty(ctx).firstOrNull { it.enabled } }
        }
        val alarmLabel = alarmCfg?.let { fmtMinuteOfDay(it.latestMinute) } ?: "aus"
        val phases = if (health?.available == true && health?.granted == true) health?.phases.orEmpty() else emptyList()

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") {
                Column {
                    BackRow(
                        onBack = {
                            player.stop()
                            onBack()
                        },
                        trailing = {
                            if (!running) {
                                TextButton(onClick = { showDelete = true }) {
                                    Text("LÖSCHEN", style = MonoLabel, color = DriftDanger)
                                }
                            }
                        },
                    )
                    Spacer(Modifier.height(4.dp))
                    DriftScreenTitle(
                        title = "Nacht vom ${fmtDate(n.startedAtMs)}",
                        subtitle = "${fmtTime(n.startedAtMs)} – ${fmtTime(endMs)} · ${fmtDurationMs(dur)}",
                    )
                }
            }

            item(key = "summary") {
                SectionCard(title = "Zusammenfassung") {
                    Text(
                        fmtDurationMs(dur),
                        style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = (-0.03f).em),
                        color = DriftText,
                    )
                    Text("AUFNAHMEDAUER", style = MonoLabel, color = DriftTextMuted)
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatTile(
                            label = "Schnarchen",
                            value = "${n.snoreCount}×",
                            sub = "${n.snoreMs / 60_000L} Min",
                            modifier = Modifier.weight(1f),
                        )
                        StatTile(
                            label = "Sprechen",
                            value = "${n.speechCount}×",
                            sub = "${n.speechMs / 60_000L} Min · ${n.transcriptsOk} Transkripte",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatTile(
                            label = "Geräusche",
                            value = "${n.noiseCount}×",
                            sub = "nicht gewertet",
                            modifier = Modifier.weight(1f),
                        )
                        StatTile(
                            label = "Wecker",
                            value = alarmLabel,
                            sub = if (alarmCfg != null) "Spätestens-Zeit" else "nicht aktiv",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (n.snoreCount == 0 && n.speechCount == 0 && n.noiseCount == 0) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Keine Ereignisse erkannt – die Nacht blieb unter der Erkennungsschwelle.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                        )
                    }
                }
            }

            item(key = "timeline") {
                SectionCard(title = "Timeline") {
                    NightTimeline(
                        startMs = n.startedAtMs,
                        endMs = endMs.coerceAtLeast(n.startedAtMs + 1),
                        events = events,
                        phases = phases,
                        selectedId = selectedId,
                        onEventTap = { selectFromMarker(it) },
                    )
                    Spacer(Modifier.height(8.dp))
                    TimelineTimeLabels(n.startedAtMs, endMs.coerceAtLeast(n.startedAtMs + 1))
                    Spacer(Modifier.height(10.dp))
                    if (events.isEmpty()) {
                        Text(
                            loadError ?: "Keine Ereignisse erkannt.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (loadError != null) DriftDanger else DriftTextMuted,
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            for (t in listOf("snore", "speech", "noise")) {
                                if (events.any { it.type == t }) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Dot(eventTypeColor(t))
                                        Spacer(Modifier.width(5.dp))
                                        Text(eventLabel(t), style = MonoMicro, color = DriftTextMuted)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Marker antippen zum Abspielen · Zeiten relativ zum Aufnahmebeginn",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                        )
                    }
                    if (phases.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        val stages = phases.map { it.stage }.distinct()
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            for (st in stages) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Dot(phaseColor(st), size = 8)
                                    Spacer(Modifier.width(4.dp))
                                    Text(st, style = MonoMicro, color = DriftTextMuted)
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Schlafphasen von Health Connect (gelesen, nicht geschätzt)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                        )
                    }
                }
            }

            item(key = "health") {
                HealthSection(health = health, loading = healthLoading, onRequestHealth = onRequestHealth)
            }

            if (events.isEmpty()) {
                item(key = "no-events") {
                    SectionCard(title = "Ereignisse") {
                        Text(
                            loadError ?: "Keine Clips für diese Nacht.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (loadError != null) DriftDanger else DriftTextMuted,
                        )
                    }
                }
            }

            itemsIndexed(events, key = { _, e -> e.id }) { _, ev ->
                val expanded = ev.id == selectedId
                val playing = playingId == ev.clipPath && player.currentPath == ev.clipPath && ev.clipPath.isNotEmpty()
                EventCard(
                    ev = ev,
                    nightStartMs = n.startedAtMs,
                    expanded = expanded,
                    playing = playing,
                    onToggle = { toggleCard(ev) },
                    onPlay = {
                        player.toggle(ev.clipPath) { playingId = it }
                        playingId = player.currentPath
                    },
                    onRetryTranscribe = { repo.retranscribe(ev.id) },
                )
            }

            item(key = "notes") {
                SectionCard(title = "Notiz zu dieser Nacht") {
                    OutlinedTextField(
                        value = notesDraft,
                        onValueChange = {
                            notesDraft = it
                            notesSaved = false
                            notesError = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 5,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        placeholder = {
                            Text(
                                "z. B. spät gegessen, Stress, laute Straße …",
                                color = DriftTextMuted,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DriftAccent,
                            unfocusedBorderColor = DriftAccent.copy(alpha = 0.24f),
                            cursorColor = DriftAccent,
                        ),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DriftSecondaryButton(
                            text = if (savingNotes) "Speichert …" else "Notiz speichern",
                            onClick = {
                                savingNotes = true
                                notesError = null
                                scope.launch {
                                    repo.saveNotes(nightId, notesDraft)
                                        .onSuccess {
                                            notesSaved = true
                                            night = repo.overview(nightId) ?: night
                                        }
                                        .onFailure { notesError = it.message ?: "Speichern fehlgeschlagen" }
                                    savingNotes = false
                                }
                            },
                            enabled = notesDraft != n.notes && !savingNotes,
                            modifier = Modifier.weight(1f),
                        )
                        if (notesSaved) {
                            Spacer(Modifier.width(10.dp))
                            Text("GESPEICHERT ✓", style = MonoMicro, color = DriftAccent)
                        }
                    }
                    if (notesError != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(notesError.orEmpty(), style = MonoMicro, color = DriftDanger)
                    }
                }
            }

            item(key = "export") {
                SectionCard(title = "Teilen & Export") {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            "Bericht als Text teilen.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftText,
                            modifier = Modifier.weight(1f),
                        )
                        InfoDot("Erstellt einen Textbericht (Zusammenfassung, Ereignisse, Transkripte, Health-Connect-Hinweis, Notiz) und öffnet das Teilen-Menü. Erst durch dich verlassen Daten das Gerät.")
                    }
                    Spacer(Modifier.height(10.dp))
                    DriftPrimaryButton(
                        text = "Bericht teilen",
                        onClick = {
                            val text = buildReportText(n, events, health, alarmLabel, loadError)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "DRIFT – Nacht vom ${fmtDate(n.startedAtMs)}")
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            try {
                                ctx.startActivity(Intent.createChooser(send, "Bericht teilen"))
                            } catch (_: Throwable) {
                                actionError = "Kein Teilen-Menü verfügbar"
                            }
                        },
                    )
                    if (actionError != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(actionError.orEmpty(), style = MonoMicro, color = DriftDanger)
                    }
                }
            }
        }
    }

    if (showDelete) {
        ConfirmDialog(
            title = "Nacht löschen?",
            text = "Diese Nacht wird von diesem Gerät gelöscht.",
            infoText = "Diese Nacht wird mit allen Clips, Transkripten und Notizen von diesem Gerät gelöscht. Das kann nicht rückgängig gemacht werden.",
            confirmLabel = "Löschen",
            onConfirm = {
                showDelete = false
                player.stop()
                scope.launch {
                    repo.deleteNight(nightId)
                        .onSuccess { onBack() }
                        .onFailure { actionError = it.message ?: "Löschen fehlgeschlagen" }
                }
            },
            onDismiss = { showDelete = false },
        )
    }
}

@Composable
private fun HealthSection(health: HealthNight?, loading: Boolean, onRequestHealth: () -> Unit) {
    SectionCard(title = "Health Connect") {
        val h = health
        when {
            h == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = DriftAccent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text("Health Connect wird gelesen …", style = MaterialTheme.typography.bodyMedium, color = DriftTextMuted)
            }
            !h.available -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Nicht verfügbar auf diesem Gerät",
                        style = MaterialTheme.typography.titleLarge,
                        color = DriftText,
                        modifier = Modifier.weight(1f),
                    )
                    InfoDot("Health Connect ist auf diesem Gerät nicht installiert. Schlafphasen, Puls, SpO₂ und Atemfrequenz können deshalb nicht im Bericht erscheinen – es werden keine Werte geschätzt oder erfunden.")
                }
            }
            !h.granted -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Lesezugriff nicht erteilt",
                        style = MaterialTheme.typography.titleLarge,
                        color = DriftText,
                        modifier = Modifier.weight(1f),
                    )
                    InfoDot("Health Connect ist installiert. Erlaube DRIFT den Lesezugriff, um Schlafphasen und Vitalwerte aus deiner Uhr in diesem Bericht anzuzeigen. Es wird nur gelesen – nichts geschrieben, nichts hochgeladen.")
                }
                Spacer(Modifier.height(10.dp))
                DriftSecondaryButton("Health Connect verbinden", onRequestHealth)
            }
            else -> {
                Text("Schlafphasen & Vitalwerte", style = MaterialTheme.typography.titleLarge, color = DriftText)
                Spacer(Modifier.height(4.dp))
                Text(
                    h.source?.let { "Quelle: $it · nur gelesen, bleibt lokal" } ?: "Nur gelesen, bleibt lokal",
                    style = MonoMicro,
                    color = DriftTextMuted,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    listOf(
                        h.avgHeartRate?.let { "Puls Ø $it bpm" } ?: "Puls: keine Daten",
                        h.spo2?.let { "SpO₂ Ø ${String.format(Locale.GERMAN, "%.0f", it)} %" } ?: "SpO₂: keine Daten",
                        h.respiratoryRate?.let { "Atemrate Ø ${String.format(Locale.GERMAN, "%.1f", it)} /min" } ?: "Atemrate: keine Daten",
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriftText,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (h.phases.isEmpty()) "Keine Schlafphasen im Zeitraum gefunden – die Timeline zeigt daher kein Phasenband."
                    else "${h.phases.size} Schlafphasen im Zeitraum · als Band in der Timeline",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriftTextMuted,
                )
                if (h.missing.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Nicht erlaubt: ${h.missing.joinToString(", ")} – in Health Connect freigeben, um sie hier zu sehen.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Hinweis: Health-Connect-Daten sind keine medizinische Diagnose.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriftTextMuted,
                )
                if (loading) {
                    Spacer(Modifier.height(6.dp))
                    Text("Wird aktualisiert …", style = MaterialTheme.typography.bodyMedium, color = DriftTextMuted)
                }
            }
        }
    }
}

@Composable
private fun EventCard(
    ev: UiEvent,
    nightStartMs: Long,
    expanded: Boolean,
    playing: Boolean,
    onToggle: () -> Unit,
    onPlay: () -> Unit,
    onRetryTranscribe: () -> Unit,
) {
    val color = eventTypeColor(ev.type)
    Surface(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = DriftSurface,
        border = BorderStroke(1.dp, color.copy(alpha = if (expanded) 0.7f else 0.18f)),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(color, size = 12)
                Spacer(Modifier.width(8.dp))
                Text(ev.label, style = MaterialTheme.typography.titleLarge, color = DriftText, modifier = Modifier.weight(1f))
                Text(
                    "+${fmtOffset(ev.tStartMs - nightStartMs)}",
                    style = MonoLabel,
                    color = DriftAccent,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "${fmtSeconds(ev.tEndMs - ev.tStartMs)} · Konfidenz ${fmtPercent(ev.confidence)} · Intensität ${fmtPercent(ev.intensity)}",
                style = MonoMicro,
                color = DriftTextMuted,
            )
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { ev.intensity.toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = color,
                trackColor = DriftSurface2,
            )

            if (ev.type == "speech" && !expanded) {
                Spacer(Modifier.height(8.dp))
                val preview = when {
                    ev.transcriptStatus == "ok" && !ev.transcriptText.isNullOrBlank() -> "„${ev.transcriptText}“"
                    ev.transcriptStatus == "unclear" -> "Transkript unklar"
                    else -> "Noch kein Transkript"
                }
                Text(
                    preview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (ev.transcriptStatus == "ok") DriftText else DriftTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (expanded) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = DriftSurface2)
                Spacer(Modifier.height(12.dp))

                if (ev.clipPath.isEmpty()) {
                    Text("Kein Clip gespeichert.", style = MaterialTheme.typography.bodyMedium, color = DriftTextMuted)
                } else {
                    DriftSecondaryButton(
                        text = if (playing) "■ Clip stoppen" else "▶ Clip abspielen",
                        onClick = onPlay,
                    )
                }

                if (ev.type == "speech") {
                    Spacer(Modifier.height(12.dp))
                    when (ev.transcriptStatus) {
                        "ok" -> {
                            Text(
                                "„${ev.transcriptText.orEmpty()}“",
                                style = MaterialTheme.typography.bodyLarge,
                                color = DriftText,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Transkript · ${ev.transcriptLang.uppercase(Locale.US).ifEmpty { "?" }} · lokal mit Whisper, ohne Gewähr",
                                style = MonoMicro,
                                color = DriftTextMuted,
                            )
                            TextButton(onClick = onRetryTranscribe, contentPadding = PaddingValues(horizontal = 4.dp)) {
                                Text("NEU TRANSKRIBIEREN", style = MonoLabel, color = DriftAccentDim)
                            }
                        }
                        "unclear" -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Dot(DriftSnore, size = 8)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Transkript unklar",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = DriftText,
                                    modifier = Modifier.weight(1f),
                                )
                                InfoDot("Der Clip war zu leise, zu kurz oder undeutlich. Das Original bleibt als Quelle erhalten.")
                            }
                            TextButton(onClick = onRetryTranscribe, contentPadding = PaddingValues(horizontal = 4.dp)) {
                                Text("ERNEUT VERSUCHEN", style = MonoLabel, color = DriftAccent)
                            }
                        }
                        else -> {
                            // No status yet: the :whisper process may have died (native crash)
                            // or never ran, so claim nothing instead of showing progress.
                            Text("Noch kein Transkript.", style = MaterialTheme.typography.bodyMedium, color = DriftTextMuted)
                            TextButton(onClick = onRetryTranscribe, contentPadding = PaddingValues(horizontal = 4.dp)) {
                                Text("JETZT TRANSKRIBIEREN", style = MonoLabel, color = DriftAccent)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Plain-text report for the Android share sheet; nothing is sent without the user choosing a target. */
fun buildReportText(night: UiNight, events: List<UiEvent>, health: HealthNight?, alarmLabel: String, eventsError: String? = null): String {
    val sb = StringBuilder()
    val endMs = if (night.endedAtMs > night.startedAtMs) night.endedAtMs else System.currentTimeMillis()
    sb.appendLine("DRIFT – Nacht vom ${fmtDate(night.startedAtMs)}")
    sb.appendLine("${fmtTime(night.startedAtMs)} – ${fmtTime(endMs)} · ${fmtDurationMs(endMs - night.startedAtMs)}")
    sb.appendLine()
    sb.appendLine("Schnarchen: ${night.snoreCount} Ereignisse · ${night.snoreMs / 60_000L} Min")
    sb.appendLine("Sprechen: ${night.speechCount} Ereignisse · ${night.speechMs / 60_000L} Min")
    sb.appendLine("Geräusche: ${night.noiseCount} Ereignisse")
    sb.appendLine("Wecker: $alarmLabel")
    if (night.notes.isNotBlank()) sb.appendLine("Notiz: ${night.notes.trim()}")
    sb.appendLine()
    sb.appendLine("Ereignisse:")
    if (events.isEmpty()) {
        sb.appendLine(if (eventsError != null) "- Ereignisse konnten nicht geladen werden: $eventsError" else "- keine Ereignisse erkannt")
    }
    for (ev in events) {
        sb.appendLine("- +${fmtOffset(ev.tStartMs - night.startedAtMs)} ${ev.label} · ${fmtSeconds(ev.tEndMs - ev.tStartMs)} · Konfidenz ${fmtPercent(ev.confidence)}")
        if (ev.type == "speech") {
            val t = when {
                ev.transcriptStatus == "ok" && !ev.transcriptText.isNullOrBlank() -> "„${ev.transcriptText}“"
                ev.transcriptStatus == "unclear" -> "unklar"
                else -> "ausstehend"
            }
            sb.appendLine("    Transkript: $t")
        }
    }
    sb.appendLine()
    sb.appendLine("Health Connect:")
    val h = health
    when {
        h == null -> sb.appendLine("- nicht geladen")
        !h.available -> sb.appendLine("- nicht verfügbar auf diesem Gerät (keine Werte geschätzt)")
        !h.granted -> sb.appendLine("- Lesezugriff nicht erteilt")
        else -> {
            sb.appendLine("- Puls: ${h.avgHeartRate?.let { "$it bpm (Ø)" } ?: "keine Daten"}")
            sb.appendLine("- SpO₂: ${h.spo2?.let { String.format(Locale.GERMAN, "%.0f %% (Ø)", it) } ?: "keine Daten"}")
            sb.appendLine("- Atemrate: ${h.respiratoryRate?.let { String.format(Locale.GERMAN, "%.1f /min (Ø)", it) } ?: "keine Daten"}")
            sb.appendLine("- Schlafphasen: ${if (h.phases.isEmpty()) "keine Daten" else "${h.phases.size} Phasen (${h.source ?: "Health Connect"})"}")
        }
    }
    sb.appendLine()
    sb.appendLine("Erstellt mit DRIFT. Alles lokal auf dem Gerät.")
    return sb.toString()
}
