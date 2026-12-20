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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alaaalali.drift.R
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
    val ctx = LocalContext.current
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
            .onFailure { error = it.message ?: ctx.getString(R.string.trends_load_failed) }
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
                DriftScreenTitle(stringResource(R.string.trends_title), stringResource(R.string.trends_subtitle))
            }
        }

        if (nights == null && error == null) {
            item(key = "loading") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = DriftAccent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.trends_loading), style = MaterialTheme.typography.bodyMedium, color = DriftTextMuted)
                }
            }
        } else if (error != null) {
            item(key = "error") {
                SectionCard(title = stringResource(R.string.trends_error_section)) {
                    Text(error.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = DriftDanger)
                }
            }
        } else if (list.isEmpty()) {
            item(key = "empty") {
                SectionCard(title = stringResource(R.string.trends_empty_section)) {
                    Text(stringResource(R.string.empty_sessions), style = MaterialTheme.typography.titleLarge, color = DriftText)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.trends_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                    )
                    Spacer(Modifier.height(14.dp))
                    DriftSecondaryButton(stringResource(R.string.trends_to_home), onBack)
                }
            }
        } else {
            item(key = "summary") {
                SectionCard(title = stringResource(R.string.trends_avg_section)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile(stringResource(R.string.trends_nights), "${complete.size}", if (complete.size != list.size) stringResource(R.string.trends_incomplete, list.size - complete.size) else stringResource(R.string.trends_recorded), Modifier.weight(1f))
                        StatTile(stringResource(R.string.trends_avg_duration), fmtDurationShort(avgDurMs), null, Modifier.weight(1f))
                        StatTile(stringResource(R.string.trends_avg_snore), stringResource(R.string.trends_avg_snore_value, String.format(Locale.getDefault(), "%.1f", avgSnoreMin)), null, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.trends_total, complete.sumOf { it.snoreCount }, complete.sumOf { it.speechCount }, complete.count { it.transcriptsOk > 0 }),
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            item(key = "chart") {
                SectionCard(title = stringResource(R.string.trends_chart_section)) {
                    if (chartNights.isEmpty()) {
                        Text(
                            stringResource(R.string.trends_chart_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                        )
                    } else {
                        val maxMin = chartNights.maxOf { it.snoreMs / 60_000.0 }
                        SnoreBarChart(chartNights, maxMin)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (maxMin <= 0.0) {
                                stringResource(R.string.trends_chart_none)
                            } else {
                                stringResource(R.string.trends_chart_max, String.format(Locale.getDefault(), "%.1f", maxMin), chartNights.size)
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
                Text(stringResource(R.string.trends_nights_header), style = MonoLabel, color = DriftTextMuted)
            }

            items(list, key = { it.id }) { night ->
                NightRow(night = night, onClick = { onOpenNight(night.id) })
            }
        }
    }
}

@Composable
private fun NightRow(night: UiNight, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val complete = night.status == "done"
    // A live night has no end yet: show now instead of a fake 01:00.
    val endMs = if (night.endedAtMs > 0) night.endedAtMs else System.currentTimeMillis()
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
                    stringResource(R.string.trends_night_meta, fmtDurationMs(ctx, dur), night.snoreCount, night.snoreMs / 60_000L, night.speechCount)
                } else if (night.status == "recording") {
                    stringResource(R.string.trends_night_recording, night.snoreCount, night.speechCount)
                } else {
                    stringResource(R.string.trends_night_incomplete, night.snoreCount, night.speechCount)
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
                        stringResource(R.string.trends_note, night.notes),
                        style = MonoMicro,
                        color = DriftTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(if (LocalLayoutDirection.current == LayoutDirection.Rtl) "‹" else "›", style = MaterialTheme.typography.titleLarge, color = DriftAccent, maxLines = 1)
        }
    }
}

@Composable
private fun SnoreBarChart(nights: List<UiNight>, maxMin: Double) {
    val palette = ActiveSpaltPalette
    val minutes = nights.map { it.snoreMs / 60_000.0 }
    val labels = chartDayLabels(nights.map { it.startedAtMs })
    val topIndex = minutes.indices.maxByOrNull { minutes[it] }
    val descItems = nights.indices.map {
        stringResource(R.string.trends_chart_desc_item, labels[it].replace('\n', ' '), String.format(Locale.getDefault(), "%.1f", minutes[it]))
    }
    val desc = stringResource(R.string.trends_chart_desc, descItems.joinToString(", "))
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
