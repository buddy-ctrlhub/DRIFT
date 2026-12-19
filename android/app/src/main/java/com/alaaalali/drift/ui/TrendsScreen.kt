package com.alaaalali.drift.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alaaalali.drift.data.DriftRepository
import com.alaaalali.drift.data.UiNight
import com.alaaalali.drift.ui.theme.ActiveSpaltPalette
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftDanger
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
    val chartNights = complete.take(7).reversed()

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
                        StatTile("Ø Dauer", fmtDurationShort(avgDurMs), null, Modifier.weight(1f))
                        StatTile("Ø Schnarchen", String.format(Locale.GERMAN, "%.1f Min", avgSnoreMin), null, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Gesamt: ${complete.sumOf { it.snoreCount }}× Schnarchen · ${complete.sumOf { it.speechCount }}× Sprechen · ${complete.count { it.transcriptsOk > 0 }} Nächte mit Transkript",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            item(key = "chart") {
                SectionCard(title = "Schnarchzeit pro Nacht (Minuten)") {
                    if (chartNights.isEmpty()) {
                        Text(
                            "Noch keine abgeschlossene Nacht – sobald eine Aufnahme endet, erscheint hier das Diagramm.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                        )
                    } else {
                        val maxMin = chartNights.maxOf { it.snoreMs / 60_000.0 }
                        SnoreBarChart(chartNights, maxMin)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (maxMin <= 0.0) {
                                "Keine Schnarchzeit in den letzten Nächten erkannt."
                            } else {
                                "Höchster Wert: ${String.format(Locale.GERMAN, "%.1f", maxMin)} Min · letzte ${chartNights.size} Nächte"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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
                Text(
                    "${fmtDate(night.startedAtMs)} · ${fmtTime(night.startedAtMs)}–${fmtTime(endMs)}",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = DriftText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                val meta = if (complete) {
                    "${fmtDurationMs(dur)} · ${night.snoreCount}× Schnarchen (${night.snoreMs / 60_000L} Min) · ${night.speechCount}× Sprechen"
                } else if (night.status == "recording") {
                    "Aufnahme läuft · ${night.snoreCount}× Schnarchen · ${night.speechCount}× Sprechen"
                } else {
                    "Aufnahme nicht abgeschlossen · ${night.snoreCount}× Schnarchen · ${night.speechCount}× Sprechen"
                }
                Text(
                    meta,
                    style = MonoMicro,
                    color = DriftTextMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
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
            Spacer(Modifier.width(12.dp))
            Text("›", style = MaterialTheme.typography.titleLarge, color = DriftAccent, maxLines = 1)
        }
    }
}

@Composable
private fun SnoreBarChart(nights: List<UiNight>, maxMin: Double) {
    val palette = ActiveSpaltPalette
    val minutes = nights.map { it.snoreMs / 60_000.0 }
    val labels = chartDayLabels(nights.map { it.startedAtMs })
    val topIndex = minutes.indices.maxByOrNull { minutes[it] }
    val desc = "Balkendiagramm Schnarchzeit pro Nacht: " + nights.indices.joinToString(", ") {
        "${labels[it].replace('\n', ' ')}: ${String.format(Locale.GERMAN, "%.1f", minutes[it])} Minuten"
    }
    Column(
        Modifier.fillMaxWidth().semantics { contentDescription = desc }
    ) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(96.dp)
        ) {
            val w = size.width
            val h = size.height
            val bottomPad = 2.dp.toPx()
            val topPad = 6.dp.toPx()
            val chartH = h - bottomPad - topPad
            val slot = w / nights.size.coerceAtLeast(1)
            val barW = (slot * 0.52f).coerceIn(8.dp.toPx(), 24.dp.toPx())
            drawLine(
                palette.rgb.copy(alpha = 0.24f),
                Offset(0f, topPad + chartH),
                Offset(w, topPad + chartH),
                strokeWidth = 1.dp.toPx(),
            )
            nights.forEachIndexed { i, _ ->
                val frac = (minutes[i] / maxMin.coerceAtLeast(1.0)).coerceIn(0.0, 1.0).toFloat()
                // 3dp floor keeps zero-minute nights visible instead of a dot.
                val bh = (chartH * frac).coerceAtLeast(3.dp.toPx())
                val x = slot * i + (slot - barW) / 2f
                drawRoundRect(
                    color = if (i == topIndex && minutes[i] > 0.0) palette.clock else palette.rgb,
                    topLeft = Offset(x, topPad + chartH - bh),
                    size = Size(barW, bh),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            labels.forEach { label ->
                Text(
                    label,
                    style = MonoMicro.copy(letterSpacing = 0.sp),
                    color = palette.sub,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
