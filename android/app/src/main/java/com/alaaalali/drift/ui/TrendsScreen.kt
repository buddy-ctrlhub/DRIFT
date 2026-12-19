package com.alaaalali.drift.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alaaalali.drift.data.DriftRepository
import com.alaaalali.drift.data.UiNight
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftDanger
import com.alaaalali.drift.ui.theme.DriftMono
import com.alaaalali.drift.ui.theme.DriftSnore
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted
import com.alaaalali.drift.ui.theme.MonoLabel
import com.alaaalali.drift.ui.theme.MonoMicro
import java.util.Locale

@Composable
fun TrendsScreen(
    repo: DriftRepository,
    onBack: () -> Unit,
    onOpenNight: (String) -> Unit,
) {
    val revision by repo.revision.collectAsStateWithLifecycle()
    // Recording start/stop changes the state, not the revision: reload on both.
    val appState by repo.state.collectAsStateWithLifecycle()
    var nights by remember { mutableStateOf<List<UiNight>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(revision, appState) {
        repo.nightList()
            .onSuccess {
                nights = it
                error = null
            }
            .onFailure { error = it.message ?: "Trends konnten nicht geladen werden" }
    }

    val list = nights.orEmpty()
    val complete = list.filter { it.status == "done" }
    val avgDurMs = if (complete.isEmpty()) 0L else complete.sumOf { (it.endedAtMs - it.startedAtMs).coerceAtLeast(0L) } / complete.size
    val avgSnoreMin = if (complete.isEmpty()) 0.0 else complete.sumOf { it.snoreMs } / 60_000.0 / complete.size
    val chartNights = complete.take(14).reversed()

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(DriftBg),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "header") {
            Column {
                BackRow(onBack = onBack)
                Spacer(Modifier.height(4.dp))
                DriftScreenTitle("Trends", "Deine Nächte im Überblick – alles lokal auf diesem Gerät")
            }
        }

        if (nights == null && error == null) {
            item(key = "loading") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = DriftAccent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Trends werden geladen …", style = MaterialTheme.typography.bodyMedium, color = DriftTextMuted)
                }
            }
        } else if (error != null) {
            item(key = "error") {
                SectionCard(title = "Fehler") {
                    Text(error.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = DriftDanger)
                }
            }
        } else if (list.isEmpty()) {
            item(key = "empty") {
                SectionCard(title = "Noch keine Daten") {
                    Text("Noch keine Nacht aufgenommen", style = MaterialTheme.typography.titleLarge, color = DriftText)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Sobald du eine Nacht aufnimmst, erscheint sie hier mit Dauer, Schnarchzeit und Ereignissen.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                    )
                    Spacer(Modifier.height(14.dp))
                    DriftSecondaryButton("Zur Startseite", onBack)
                }
            }
        } else {
            item(key = "summary") {
                SectionCard(title = "Durchschnitt pro Nacht") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("Nächte", "${complete.size}", if (complete.size != list.size) "${list.size - complete.size} unvollständig" else "aufgenommen", Modifier.weight(1f))
                        StatTile("Ø Dauer", fmtDurationMs(avgDurMs), null, Modifier.weight(1f))
                        StatTile(
                            "Ø Schnarchen",
                            String.format(Locale.GERMAN, "%.1f Min", avgSnoreMin),
                            null,
                            Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Gesamt: ${complete.sumOf { it.snoreCount }}× Schnarchen · ${complete.sumOf { it.speechCount }}× Sprechen · ${complete.count { it.transcriptsOk > 0 }} Nächte mit Transkript",
                        style = MonoMicro,
                        color = DriftTextMuted,
                    )
                }
            }

            item(key = "chart") {
                SectionCard(title = "Schnarchzeit pro Nacht (Minuten)") {
                    val maxMin = chartNights.maxOfOrNull { it.snoreMs / 60_000.0 } ?: 0.0
                    if (maxMin <= 0.0) {
                        Text(
                            "Keine Schnarchzeit in den letzten Nächten erkannt.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                        )
                    } else {
                        SnoreBarChart(chartNights, maxMin)
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            val first = chartNights.first()
                            val mid = chartNights[chartNights.size / 2]
                            val last = chartNights.last()
                            Text(fmtDate(first.startedAtMs), style = MonoMicro, color = DriftTextMuted)
                            if (chartNights.size >= 3) Text(fmtDate(mid.startedAtMs), style = MonoMicro, color = DriftTextMuted)
                            if (chartNights.size >= 2) Text(fmtDate(last.startedAtMs), style = MonoMicro, color = DriftTextMuted)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Höchster Wert: ${String.format(Locale.GERMAN, "%.1f", maxMin)} Min · letzte ${chartNights.size} Nächte",
                            style = MonoMicro,
                            color = DriftTextMuted,
                        )
                    }
                }
            }

            item(key = "list-header") {
                Text("NÄCHTE", style = MonoLabel, color = DriftTextMuted)
            }

            items(list, key = { it.id }) { night ->
                NightRow(night = night, onClick = { onOpenNight(night.id) })
            }
        }
    }
}

@Composable
private fun NightRow(night: UiNight, onClick: () -> Unit) {
    val complete = night.status == "done"
    // A live night has no end yet: show now instead of a fake 01:00.
    val endMs = if (night.endedAtMs > night.startedAtMs) night.endedAtMs else System.currentTimeMillis()
    val dur = (endMs - night.startedAtMs).coerceAtLeast(0L)
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        color = DriftAccent.copy(alpha = 0.05f),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, DriftAccent.copy(alpha = 0.24f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${fmtDate(night.startedAtMs)} · ${fmtTime(night.startedAtMs)}–${fmtTime(endMs)}",
                        style = MaterialTheme.typography.bodyLarge.copy(fontFamily = DriftMono),
                        color = DriftText,
                    )
                }
                Spacer(Modifier.height(4.dp))
                if (complete) {
                    Text(
                        "${fmtDurationMs(dur)} · ${night.snoreCount}× Schnarchen (${night.snoreMs / 60_000L} Min) · ${night.speechCount}× Sprechen",
                        style = MonoMicro,
                        color = DriftTextMuted,
                    )
                } else {
                    Text(
                        if (night.status == "recording") {
                            "Aufnahme läuft · ${night.snoreCount}× Schnarchen · ${night.speechCount}× Sprechen"
                        } else {
                            "Aufnahme nicht abgeschlossen · ${night.snoreCount}× Schnarchen · ${night.speechCount}× Sprechen"
                        },
                        style = MonoMicro,
                        color = DriftTextMuted,
                    )
                }
                if (night.notes.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Notiz: ${night.notes}",
                        style = MonoMicro,
                        color = DriftTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text("›", style = MaterialTheme.typography.titleLarge, color = DriftAccent)
        }
    }
}

@Composable
private fun SnoreBarChart(nights: List<UiNight>, maxMin: Double) {
    val desc = "Balkendiagramm Schnarchzeit pro Nacht: " + nights.joinToString(", ") {
        "${fmtDate(it.startedAtMs)}: ${String.format(Locale.GERMAN, "%.1f", it.snoreMs / 60_000.0)} Minuten"
    }
    Box(Modifier.fillMaxWidth()) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(132.dp)
                .semantics { contentDescription = desc }
        ) {
            val w = size.width
            val h = size.height
            val bottomPad = 4.dp.toPx()
            val topPad = 6.dp.toPx()
            val chartH = h - bottomPad - topPad
            val slot = w / nights.size.coerceAtLeast(1)
            val barW = (slot * 0.5f).coerceIn(6.dp.toPx(), 28.dp.toPx())
            drawLine(
                DriftTextMuted.copy(alpha = 0.3f),
                Offset(0f, topPad + chartH),
                Offset(w, topPad + chartH),
                strokeWidth = 1.dp.toPx(),
            )
            nights.forEachIndexed { i, night ->
                val frac = ((night.snoreMs / 60_000.0) / maxMin).coerceIn(0.0, 1.0).toFloat()
                if (frac <= 0f) return@forEachIndexed
                val bh = (chartH * frac).coerceAtLeast(4.dp.toPx())
                val x = slot * i + (slot - barW) / 2f
                drawRoundRect(
                    color = DriftSnore,
                    topLeft = Offset(x, topPad + chartH - bh),
                    size = Size(barW, bh),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                )
            }
        }
    }
}
