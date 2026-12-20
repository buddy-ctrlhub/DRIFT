package com.alaaalali.drift.ui

import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alaaalali.drift.R
import com.alaaalali.drift.data.Alarm
import com.alaaalali.drift.data.DriftRepository
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.data.UiEvent
import com.alaaalali.drift.data.UiNight
import com.alaaalali.drift.data.eventLabelRes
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
            loadError = ctx.getString(R.string.report_night_not_found)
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
            .onFailure { loadError = it.message ?: ctx.getString(R.string.report_events_load_failed) }
    }

    LaunchedEffect(nightId, healthRefreshKey, night?.startedAtMs, night?.endedAtMs) {
        val n = night ?: return@LaunchedEffect
        healthLoading = true
        // Health Connect is IPC: never block the UI thread with it.
        health = withContext(Dispatchers.IO) {
            if (!HealthReader.available(ctx)) {
                HealthNight(available = false, granted = false)
            } else {
                val end = if (n.endedAtMs > 0) n.endedAtMs else System.currentTimeMillis()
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
                    DriftScreenTitle(stringResource(R.string.report_not_available))
                    Spacer(Modifier.height(8.dp))
                    Text(loadError.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = DriftTextMuted)
                    Spacer(Modifier.height(16.dp))
                    DriftSecondaryButton(stringResource(R.string.common_back), onBack)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = DriftAccent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.report_loading), style = MaterialTheme.typography.bodyMedium, color = DriftTextMuted)
                    }
                }
            }
            return@Box
        }

        // A live or interrupted night has no real end yet: use now instead of 0/start.
        val endMs = if (n.endedAtMs > 0) n.endedAtMs else System.currentTimeMillis()
        val dur = (endMs - n.startedAtMs).coerceAtLeast(1L)
        val running = n.status == "recording"
        var alarmCfg by remember { mutableStateOf<Alarm?>(null) }
        LaunchedEffect(Unit) {
            // Store reads can wait on the :whisper write lock: keep them off the main thread.
            alarmCfg = withContext(Dispatchers.IO) { DriftStore.alarmsOrEmpty(ctx).firstOrNull { it.enabled } }
        }
        val alarmLabel = alarmCfg?.let { fmtMinuteOfDay(it.latestMinute) } ?: stringResource(R.string.common_off)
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
                                    Text(stringResource(R.string.common_delete).uppercase(), style = MonoLabel, color = DriftDanger)
                                }
                            }
                        },
                    )
                    Spacer(Modifier.height(4.dp))
                    DriftScreenTitle(
                        title = stringResource(R.string.report_title, fmtDate(n.startedAtMs)),
                        subtitle = stringResource(R.string.report_subtitle, fmtTime(n.startedAtMs), fmtTime(endMs), fmtDurationMs(ctx, dur)),
                    )
                }
            }

            item(key = "summary") {
                SectionCard(title = stringResource(R.string.report_summary)) {
                    Text(
                        fmtDurationMs(ctx, dur),
                        style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = (-0.03f).em),
                        color = DriftText,
                    )
                    Text(stringResource(R.string.report_duration_label), style = MonoLabel, color = DriftTextMuted)
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatTile(
                            label = stringResource(R.string.report_snore),
                            value = "${n.snoreCount}×",
                            sub = stringResource(R.string.report_snore_sub, n.snoreMs / 60_000L),
                            modifier = Modifier.weight(1f),
                        )
                        StatTile(
                            label = stringResource(R.string.report_speech),
                            value = "${n.speechCount}×",
                            sub = pluralStringResource(R.plurals.report_speech_sub, n.transcriptsOk, n.speechMs / 60_000L, n.transcriptsOk),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatTile(
                            label = stringResource(R.string.report_noise),
                            value = "${n.noiseCount}×",
                            sub = stringResource(R.string.report_noise_sub),
                            modifier = Modifier.weight(1f),
                        )
                        StatTile(
                            label = stringResource(R.string.report_alarm),
                            value = alarmLabel,
                            sub = if (alarmCfg != null) stringResource(R.string.report_alarm_latest) else stringResource(R.string.report_alarm_inactive),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (n.snoreCount == 0 && n.speechCount == 0 && n.noiseCount == 0) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(R.string.report_no_events_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                        )
                    }
                }
            }

            item(key = "timeline") {
                SectionCard(title = stringResource(R.string.report_timeline)) {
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
                            loadError ?: stringResource(R.string.report_no_events),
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
                                        Text(stringResource(eventLabelRes(t)), style = MonoMicro, color = DriftTextMuted)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.report_timeline_hint),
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
                                    Text(stringResource(phaseNameRes(st)), style = MonoMicro, color = DriftTextMuted)
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.report_phases_hint),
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
                    SectionCard(title = stringResource(R.string.report_events)) {
                        Text(
                            loadError ?: stringResource(R.string.report_no_clips),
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
                SectionCard(title = stringResource(R.string.report_notes_title)) {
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
                        label = {
                            Text(
                                stringResource(R.string.report_notes_title),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                        placeholder = {
                            Text(
                                stringResource(R.string.report_notes_placeholder),
                                color = DriftTextMuted,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DriftAccent,
                            unfocusedBorderColor = DriftAccent.copy(alpha = 0.6f),
                            cursorColor = DriftAccent,
                        ),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DriftSecondaryButton(
                            text = if (savingNotes) stringResource(R.string.report_notes_saving) else stringResource(R.string.report_notes_save),
                            onClick = {
                                savingNotes = true
                                notesError = null
                                scope.launch {
                                    repo.saveNotes(nightId, notesDraft)
                                        .onSuccess {
                                            notesSaved = true
                                            night = repo.overview(nightId) ?: night
                                        }
                                        .onFailure { notesError = it.message ?: ctx.getString(R.string.report_notes_save_failed) }
                                    savingNotes = false
                                }
                            },
                            enabled = notesDraft != n.notes && !savingNotes,
                            modifier = Modifier.weight(1f),
                        )
                        if (notesSaved) {
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(R.string.report_notes_saved), style = MonoMicro, color = DriftAccent)
                        }
                    }
                    if (notesError != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(notesError.orEmpty(), style = MonoMicro, color = DriftDanger)
                    }
                }
            }

            item(key = "export") {
                SectionCard(title = stringResource(R.string.report_share)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            stringResource(R.string.report_share_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftText,
                            modifier = Modifier.weight(1f),
                        )
                        InfoDot(stringResource(R.string.report_share_info))
                    }
                    Spacer(Modifier.height(10.dp))
                    DriftPrimaryButton(
                        text = stringResource(R.string.report_share_button),
                        onClick = {
                            val text = buildReportText(ctx, n, events, health, alarmLabel, loadError)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, ctx.getString(R.string.report_share_subject, fmtDate(n.startedAtMs)))
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            try {
                                ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.report_share_button)))
                            } catch (_: Throwable) {
                                actionError = ctx.getString(R.string.report_share_no_menu)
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
            title = stringResource(R.string.report_delete_title),
            text = stringResource(R.string.report_delete_text),
            infoText = stringResource(R.string.report_delete_info),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                showDelete = false
                player.stop()
                scope.launch {
                    repo.deleteNight(nightId)
                        .onSuccess { onBack() }
                        .onFailure { actionError = it.message ?: ctx.getString(R.string.report_delete_failed) }
                }
            },
            onDismiss = { showDelete = false },
        )
    }
}

@Composable
private fun HealthSection(health: HealthNight?, loading: Boolean, onRequestHealth: () -> Unit) {
    SectionCard(title = stringResource(R.string.health_connect_name)) {
        val h = health
        when {
            h == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = DriftAccent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.health_reading), style = MaterialTheme.typography.bodyMedium, color = DriftTextMuted)
            }
            !h.available -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.health_unavailable),
                        style = MaterialTheme.typography.titleLarge,
                        color = DriftText,
                        modifier = Modifier.weight(1f),
                    )
                    InfoDot(stringResource(R.string.health_unavailable_info))
                }
            }
            !h.granted -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.health_not_granted),
                        style = MaterialTheme.typography.titleLarge,
                        color = DriftText,
                        modifier = Modifier.weight(1f),
                    )
                    InfoDot(stringResource(R.string.health_not_granted_info))
                }
                Spacer(Modifier.height(10.dp))
                DriftSecondaryButton(stringResource(R.string.health_connect), onRequestHealth)
            }
            else -> {
                Text(stringResource(R.string.health_phases_vitals), style = MaterialTheme.typography.titleLarge, color = DriftText)
                Spacer(Modifier.height(4.dp))
                Text(
                    h.source?.let { stringResource(R.string.health_source, it) } ?: stringResource(R.string.health_local_only),
                    style = MonoMicro,
                    color = DriftTextMuted,
                )
                Spacer(Modifier.height(10.dp))
                val vitals = listOf(
                    h.avgHeartRate?.let { stringResource(R.string.health_pulse, it) } ?: stringResource(R.string.health_pulse_none),
                    h.spo2?.let { stringResource(R.string.health_spo2, String.format(Locale.getDefault(), "%.0f", it)) } ?: stringResource(R.string.health_spo2_none),
                    h.respiratoryRate?.let { stringResource(R.string.health_respiratory, String.format(Locale.getDefault(), "%.1f", it)) } ?: stringResource(R.string.health_respiratory_none),
                )
                Text(
                    vitals.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriftText,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (h.phases.isEmpty()) stringResource(R.string.health_no_phases)
                    else pluralStringResource(R.plurals.health_phase_count, h.phases.size, h.phases.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriftTextMuted,
                )
                if (h.missing.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.health_missing, h.missing.joinToString(", ")),
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.health_disclaimer),
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriftTextMuted,
                )
                if (loading) {
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.health_updating), style = MaterialTheme.typography.bodyMedium, color = DriftTextMuted)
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
    val expandState = stringResource(if (expanded) R.string.common_expanded else R.string.common_collapsed)
    val chevron by animateFloatAsState(if (expanded) 180f else 0f, tween(200), label = "evChevron")
    Surface(
        onClick = onToggle,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { stateDescription = expandState },
        shape = RoundedCornerShape(24.dp),
        color = DriftSurface,
        border = BorderStroke(1.dp, color.copy(alpha = if (expanded) 0.7f else 0.18f)),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(color, size = 12)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(eventLabelRes(ev.type)), style = MaterialTheme.typography.titleLarge, color = DriftText, modifier = Modifier.weight(1f))
                Text(
                    stringResource(R.string.event_offset, fmtOffset(ev.tStartMs - nightStartMs)),
                    style = MonoLabel,
                    color = DriftAccent,
                )
                Spacer(Modifier.width(6.dp))
                Glyph(
                    GlyphKind.ChevronDown,
                    color = DriftTextMuted,
                    modifier = Modifier.graphicsLayer { rotationZ = chevron },
                    size = 10.dp,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.event_meta, fmtSeconds(ev.tEndMs - ev.tStartMs), fmtPercent(ev.confidence), fmtPercent(ev.intensity)),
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
                    ev.transcriptStatus == "unclear" -> stringResource(R.string.event_transcript_unclear)
                    else -> stringResource(R.string.event_no_transcript)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        preview,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (ev.transcriptStatus == "ok") DriftText else DriftTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.event_more), style = MonoMicro, color = DriftAccentDim)
                }
            }

            if (expanded) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = DriftSurface2)
                Spacer(Modifier.height(12.dp))

                if (ev.clipPath.isEmpty()) {
                    Text(stringResource(R.string.event_no_clip), style = MaterialTheme.typography.bodyMedium, color = DriftTextMuted)
                } else {
                    DriftSecondaryButton(
                        text = if (playing) stringResource(R.string.event_clip_stop) else stringResource(R.string.event_clip_play),
                        onClick = onPlay,
                        leading = {
                            Glyph(
                                if (playing) GlyphKind.Stop else GlyphKind.Play,
                                color = DriftTextMuted,
                                size = 12.dp,
                            )
                        },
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
                                stringResource(R.string.event_transcript_meta, ev.transcriptLang.uppercase(Locale.US).ifEmpty { "?" }),
                                style = MonoMicro,
                                color = DriftTextMuted,
                            )
                            TextButton(
                                onClick = onRetryTranscribe,
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp),
                            ) {
                                Text(stringResource(R.string.event_retranscribe), style = MonoLabel, color = DriftAccentDim)
                            }
                        }
                        "unclear" -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Dot(DriftSnore, size = 8)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.event_transcript_unclear),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = DriftText,
                                    modifier = Modifier.weight(1f),
                                )
                                InfoDot(stringResource(R.string.event_unclear_info))
                            }
                            TextButton(
                                onClick = onRetryTranscribe,
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp),
                            ) {
                                Text(stringResource(R.string.event_retry), style = MonoLabel, color = DriftAccent)
                            }
                        }
                        else -> {
                            // No status yet: the :whisper process may have died (native crash)
                            // or never ran, so claim nothing instead of showing progress.
                            Text(stringResource(R.string.event_no_transcript_dot), style = MaterialTheme.typography.bodyMedium, color = DriftTextMuted)
                            TextButton(
                                onClick = onRetryTranscribe,
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp),
                            ) {
                                Text(stringResource(R.string.event_transcribe_now), style = MonoLabel, color = DriftAccent)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Plain-text report for the Android share sheet; nothing is sent without the user choosing a target. */
fun buildReportText(context: Context, night: UiNight, events: List<UiEvent>, health: HealthNight?, alarmLabel: String, eventsError: String? = null): String {
    val sb = StringBuilder()
    val endMs = if (night.endedAtMs > 0) night.endedAtMs else System.currentTimeMillis()
    sb.appendLine(context.getString(R.string.share_title, fmtDate(night.startedAtMs)))
    sb.appendLine(context.getString(R.string.share_subtitle, fmtTime(night.startedAtMs), fmtTime(endMs), fmtDurationMs(context, endMs - night.startedAtMs)))
    sb.appendLine()
    sb.appendLine(context.resources.getQuantityString(R.plurals.share_snore, night.snoreCount, night.snoreCount, night.snoreMs / 60_000L))
    sb.appendLine(context.resources.getQuantityString(R.plurals.share_speech, night.speechCount, night.speechCount, night.speechMs / 60_000L))
    sb.appendLine(context.resources.getQuantityString(R.plurals.share_noise, night.noiseCount, night.noiseCount))
    sb.appendLine(context.getString(R.string.share_alarm, alarmLabel))
    if (night.notes.isNotBlank()) sb.appendLine(context.getString(R.string.share_notes, night.notes.trim()))
    sb.appendLine()
    sb.appendLine(context.getString(R.string.share_events))
    if (events.isEmpty()) {
        sb.appendLine(if (eventsError != null) context.getString(R.string.share_events_error, eventsError) else context.getString(R.string.share_no_events))
    }
    for (ev in events) {
        sb.appendLine(
            context.getString(
                R.string.share_event_line,
                fmtOffset(ev.tStartMs - night.startedAtMs),
                context.getString(eventLabelRes(ev.type)),
                fmtSeconds(ev.tEndMs - ev.tStartMs),
                fmtPercent(ev.confidence),
            )
        )
        if (ev.type == "speech") {
            val t = when {
                ev.transcriptStatus == "ok" && !ev.transcriptText.isNullOrBlank() -> "„${ev.transcriptText}“"
                ev.transcriptStatus == "unclear" -> context.getString(R.string.share_transcript_unclear)
                else -> context.getString(R.string.share_transcript_pending)
            }
            sb.appendLine(context.getString(R.string.share_transcript, t))
        }
    }
    sb.appendLine()
    sb.appendLine(context.getString(R.string.share_health))
    val h = health
    when {
        h == null -> sb.appendLine(context.getString(R.string.share_health_not_loaded))
        !h.available -> sb.appendLine(context.getString(R.string.share_health_unavailable))
        !h.granted -> sb.appendLine(context.getString(R.string.share_health_not_granted))
        else -> {
            val fmt = Locale.getDefault()
            sb.appendLine(
                context.getString(
                    R.string.share_health_pulse,
                    h.avgHeartRate?.let { context.getString(R.string.share_health_pulse_avg, it) }
                        ?: context.getString(R.string.share_health_no_data),
                )
            )
            sb.appendLine(
                context.getString(
                    R.string.share_health_spo2,
                    h.spo2?.let { context.getString(R.string.share_health_spo2_avg, String.format(fmt, "%.0f", it)) }
                        ?: context.getString(R.string.share_health_no_data),
                )
            )
            sb.appendLine(
                context.getString(
                    R.string.share_health_respiratory,
                    h.respiratoryRate?.let { context.getString(R.string.share_health_respiratory_avg, String.format(fmt, "%.1f", it)) }
                        ?: context.getString(R.string.share_health_no_data),
                )
            )
            sb.appendLine(
                context.getString(
                    R.string.share_health_phases,
                    if (h.phases.isEmpty()) context.getString(R.string.share_health_no_data)
                    else context.resources.getQuantityString(R.plurals.share_health_phases_count, h.phases.size, h.phases.size, h.source ?: "Health Connect"),
                )
            )
        }
    }
    sb.appendLine()
    sb.appendLine(context.getString(R.string.share_footer))
    return sb.toString()
}
