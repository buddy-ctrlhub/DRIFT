package com.alaaalali.drift.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alaaalali.drift.R
import com.alaaalali.drift.data.DriftRepository
import com.alaaalali.drift.data.UiNight
import com.alaaalali.drift.ui.theme.ActiveSpaltPalette
import com.alaaalali.drift.ui.theme.DriftMono
import java.util.Locale
import kotlinx.coroutines.delay

private const val EM = 16f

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
    val chart = chartNights(list)
    val p = ActiveSpaltPalette
    // A live night's duration must tick while the list is open, like in the report.
    val live = list.any { it.status == "recording" }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(live) {
        while (live) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().paneBackground(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "header") {
            Column {
                BackRow(onBack = onBack)
                Spacer(Modifier.height(4.dp))
                PaneHead(
                    kicker = stringResource(R.string.trends_kicker),
                    big = if (complete.isEmpty()) "–" else fmtDurationShort(ctx, avgDurMs),
                    unit = stringResource(R.string.trends_avg_sleep_unit),
                    sub = stringResource(R.string.trends_pane_sub),
                )
            }
        }

        if (nights == null && error == null) {
            item(key = "loading") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = p.rgb, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    PaneSub(stringResource(R.string.trends_loading))
                }
            }
        } else if (error != null) {
            item(key = "error") {
                Column {
                    PaneSectionLabel(stringResource(R.string.trends_error_section))
                    Spacer(Modifier.height(6.dp))
                    PaneNote(error.orEmpty())
                }
            }
        } else if (list.isEmpty()) {
            item(key = "empty") {
                Column {
                    PaneSectionLabel(stringResource(R.string.trends_empty_section))
                    Spacer(Modifier.height(6.dp))
                    PaneNote {
                        Column {
                            Text(
                                stringResource(R.string.empty_sessions),
                                fontFamily = com.alaaalali.drift.ui.theme.DriftSans,
                                fontSize = (0.8f * EM).sp,
                                fontWeight = FontWeight.SemiBold,
                                color = p.clock,
                            )
                            Spacer(Modifier.height(4.dp))
                            PaneNoteText(stringResource(R.string.trends_empty_hint))
                            Spacer(Modifier.height(10.dp))
                            PaneButton(stringResource(R.string.trends_to_home), onBack)
                        }
                    }
                }
            }
        } else {
            item(key = "chart") {
                if (chart.isEmpty()) {
                    PaneNote(stringResource(R.string.trends_chart_empty))
                } else {
                    val maxMin = chart.maxOf { it.snoreEpisodeMs / 60_000.0 }
                    PaneBarChart(chart, maxMin)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (maxMin <= 0.0) {
                            stringResource(R.string.trends_chart_none)
                        } else {
                            stringResource(R.string.trends_chart_max, String.format(Locale.getDefault(), "%.1f", maxMin), chart.size)
                        },
                        fontFamily = DriftMono,
                        fontSize = (0.5f * EM).sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (0.1f * EM * 0.5f).sp,
                        color = p.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            item(key = "facts") {
                Column {
                    PaneFacts(
                        listOf(
                            "${complete.size}" to stringResource(R.string.trends_nights),
                            fmtDurationShort(ctx, avgDurMs) to stringResource(R.string.trends_avg_duration),
                            stringResource(R.string.trends_avg_snore_value, String.format(Locale.getDefault(), "%.1f", avgSnoreMin)) to
                                stringResource(R.string.trends_avg_snore),
                        )
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.trends_total, complete.sumOf { it.snoreEpisodes }, complete.sumOf { it.speechEpisodes }, complete.count { it.transcriptsOk > 0 }),
                        fontFamily = DriftMono,
                        fontSize = (0.5f * EM).sp,
                        lineHeight = (1.4f * 0.5f * EM).sp,
                        color = p.muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            item(key = "list-header") {
                PaneSectionLabel(stringResource(R.string.trends_nights_header))
            }

            items(list, key = { it.id }) { night ->
                NightRow(night = night, nowMs = nowMs, onClick = { onOpenNight(night.id) })
            }
        }
    }
}

@Composable
private fun NightRow(night: UiNight, nowMs: Long, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val p = ActiveSpaltPalette
    val complete = night.status == "done"
    // A live night has no end yet: show now instead of a fake 01:00.
    val endMs = if (night.endedAtMs > 0) night.endedAtMs else nowMs
    val dur = (endMs - night.startedAtMs).coerceAtLeast(0L)
    val shape = RoundedCornerShape((1f * EM).dp)
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        color = p.paneSurface,
        shape = shape,
        border = BorderStroke(1.dp, p.paneLine2),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .padding(start = (0.8f * EM).dp, end = (0.65f * EM).dp, top = (0.5f * EM).dp, bottom = (0.5f * EM).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${fmtDate(night.startedAtMs)} · ${fmtTime(night.startedAtMs)}–${fmtTime(endMs)}",
                    fontFamily = DriftMono,
                    fontSize = (0.8f * EM).sp,
                    fontWeight = FontWeight.Medium,
                    color = p.clock,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height((0.18f * EM).dp))
                val meta = if (complete) {
                    stringResource(
                        R.string.trends_night_meta,
                        fmtDurationMs(ctx, dur),
                        night.snoreEpisodes,
                        fmtDurationShort(ctx, night.snoreEpisodeMs),
                        night.snoreMs / 60_000L,
                        night.speechEpisodes,
                    )
                } else if (night.status == "recording") {
                    stringResource(R.string.trends_night_recording, night.snoreEpisodes, night.speechEpisodes)
                } else {
                    stringResource(R.string.trends_night_incomplete, night.snoreEpisodes, night.speechEpisodes)
                }
                Text(
                    meta.uppercase(),
                    fontFamily = DriftMono,
                    fontSize = (0.56f * EM).sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = (0.08f * EM * 0.56f).sp,
                    color = p.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (night.notes.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.trends_note, night.notes),
                        fontFamily = DriftMono,
                        fontSize = (0.5f * EM).sp,
                        color = p.sub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width((0.6f * EM).dp))
            Glyph(
                if (LocalLayoutDirection.current == LayoutDirection.Rtl) GlyphKind.ChevronLeft else GlyphKind.ChevronRight,
                color = p.soft,
                size = 14.dp,
            )
        }
    }
}

/** .tr-chart: dünne Streifen-Balken, gestrichelte Mittellinie, Wert nur auf der Spitze. */
@Composable
private fun PaneBarChart(nights: List<UiNight>, maxMin: Double) {
    val p = ActiveSpaltPalette
    // Bars show the episode span, not the summed event time: gaps inside a
    // snoring phase belong to the phase and make short bursts comparable.
    val minutes = nights.map { it.snoreEpisodeMs / 60_000.0 }
    val labels = chartDayLabels(nights.map { it.startedAtMs })
    val topIndex = minutes.indices.maxByOrNull { minutes[it] }
    val descItems = nights.indices.map {
        stringResource(R.string.trends_chart_desc_item, labels[it].replace('\n', ' '), String.format(Locale.getDefault(), "%.1f", minutes[it]))
    }
    val desc = stringResource(R.string.trends_chart_desc, descItems.joinToString(", "))
    Row(
        Modifier
            .fillMaxWidth()
            .height((8f * EM).dp)
            // One node: the child texts would repeat the same numbers, including the
            // value labels that are alpha-hidden but still readable by TalkBack.
            .clearAndSetSemantics { contentDescription = desc },
        horizontalArrangement = Arrangement.spacedBy((0.4f * EM).dp),
    ) {
        nights.indices.forEach { i ->
            val on = i == topIndex && minutes[i] > 0.0
            val frac = (minutes[i] / maxMin.coerceAtLeast(1.0)).coerceIn(0.0, 1.0).toFloat()
            val valAlpha by animateFloatAsState(if (on) 1f else 0f, tween(180), label = "trVal")
            Column(
                Modifier.weight(1f).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(R.string.trends_avg_snore_value, String.format(Locale.getDefault(), "%.0f", minutes[i])),
                    modifier = Modifier.height((1.2f * EM).dp).alpha(valAlpha),
                    fontFamily = DriftMono,
                    fontSize = (0.5f * EM).sp,
                    fontWeight = FontWeight.Medium,
                    color = p.soft,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawLine(
                            p.paneLine,
                            Offset(0f, size.height * 0.37f),
                            Offset(size.width, size.height * 0.37f),
                            1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                        )
                    }
                    val brush = paneStripeBrush(
                        if (on) p.hot else p.rgb,
                        if (on) p.rgb else p.rgb.copy(alpha = 0.12f),
                    )
                    Box(
                        Modifier
                            .widthIn(max = (0.78f * EM).dp)
                            .fillMaxWidth()
                            .fillMaxHeight(frac)
                            .alpha(if (on) 1f else 0.46f)
                            .clip(RoundedCornerShape(topStart = (0.12f * EM).dp, topEnd = (0.12f * EM).dp))
                            .background(brush)
                    )
                }
                Spacer(Modifier.height((0.3f * EM).dp))
                Text(
                    labels[i],
                    fontFamily = DriftMono,
                    fontSize = (0.5f * EM).sp,
                    lineHeight = (1.25f * 0.5f * EM).sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = (0.06f * EM * 0.5f).sp,
                    color = if (on) p.clock else p.kick,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
