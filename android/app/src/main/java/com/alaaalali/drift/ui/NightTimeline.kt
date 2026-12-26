package com.alaaalali.drift.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.annotation.StringRes
import com.alaaalali.drift.R
import com.alaaalali.drift.data.UiEvent
import com.alaaalali.drift.data.eventLabelRes
import com.alaaalali.drift.health.HealthPhase
import com.alaaalali.drift.ui.theme.DriftNoise
import com.alaaalali.drift.ui.theme.DriftPhaseAwake
import com.alaaalali.drift.ui.theme.DriftPhaseDeep
import com.alaaalali.drift.ui.theme.DriftPhaseLight
import com.alaaalali.drift.ui.theme.DriftPhaseRem
import com.alaaalali.drift.ui.theme.DriftSurface2
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted
import com.alaaalali.drift.ui.theme.MonoMicro

fun phaseColor(stage: String): Color = when (stage) {
    "light" -> DriftPhaseLight
    "deep" -> DriftPhaseDeep
    "rem" -> DriftPhaseRem
    "awake" -> DriftPhaseAwake
    else -> DriftNoise
}

/** Localized name of a stable stage key from [com.alaaalali.drift.health.HealthReader]. */
@StringRes
fun phaseNameRes(stage: String): Int = when (stage) {
    "awake" -> R.string.phase_awake
    "out_of_bed" -> R.string.phase_out_of_bed
    "light" -> R.string.phase_light
    "deep" -> R.string.phase_deep
    "rem" -> R.string.phase_rem
    else -> R.string.phase_sleep
}

/**
 * Time axis across one night: event bars (colored by type) on top, optional
 * Health Connect sleep phases underneath. Tap a marker to select that event.
 */
@Composable
fun NightTimeline(
    startMs: Long,
    endMs: Long,
    events: List<UiEvent>,
    phases: List<HealthPhase>,
    selectedId: String?,
    onEventTap: (UiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val duration = (endMs - startMs).coerceAtLeast(1L)
    val density = LocalDensity.current
    val context = LocalContext.current
    val desc = if (phases.isEmpty()) {
        context.getString(R.string.timeline_desc, events.size)
    } else {
        context.getString(R.string.timeline_desc_phases, events.size, phases.size)
    }

    fun fraction(ms: Long): Float = ((ms - startMs).toDouble() / duration.toDouble()).coerceIn(0.0, 1.0).toFloat()

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(104.dp)
            .semantics {
                contentDescription = desc
                // The markers are touch-only otherwise: expose each event as an action
                // so TalkBack users get the same shortcut as the list below. Compose
                // throws from 32 custom actions on (the platform reserves that id
                // space), so a long night is capped; the event list below is the full,
                // accessible path either way.
                customActions = events.take(24).map { ev ->
                    CustomAccessibilityAction(
                        context.getString(R.string.timeline_action, context.getString(eventLabelRes(ev.type)), fmtOffset(ev.tStartMs - startMs)),
                    ) {
                        onEventTap(ev)
                        true
                    }
                }
            }
            .pointerInput(events, startMs, endMs) {
                detectTapGestures { pos ->
                    if (events.isEmpty()) return@detectTapGestures
                    val w = size.width.toFloat()
                    if (w <= 0f) return@detectTapGestures
                    val threshold = with(density) { 44.dp.toPx() }
                    var best: UiEvent? = null
                    var bestDist = Float.MAX_VALUE
                    for (ev in events) {
                        val fx0 = ((ev.tStartMs - startMs).toDouble() / duration.toDouble()).toFloat().coerceIn(0f, 1f)
                        val fx1 = ((ev.tEndMs - startMs).toDouble() / duration.toDouble()).toFloat().coerceIn(fx0, 1f)
                        val x0 = fx0 * w
                        val x1 = fx1 * w
                        val d = when {
                            pos.x < x0 -> x0 - pos.x
                            pos.x > x1 -> pos.x - x1
                            else -> 0f
                        }
                        if (d < bestDist) {
                            bestDist = d
                            best = ev
                        }
                    }
                    if (best != null && bestDist <= threshold) onEventTap(best)
                }
            }
    ) {
        val w = size.width
        val h = size.height
        fun dp(v: Float): Float = v * density.density

        val radius = CornerRadius(dp(14f), dp(14f))
        drawRoundRect(color = DriftSurface2, size = Size(w, h), cornerRadius = radius)

        val quarter = DriftText.copy(alpha = 0.07f)
        for (f in listOf(0.25f, 0.5f, 0.75f)) {
            drawLine(quarter, Offset(w * f, dp(10f)), Offset(w * f, h - dp(10f)), strokeWidth = dp(1f))
        }

        val evTop: Dp = 16.dp
        val evHeight: Dp = 42.dp
        // Draw unselected first so the selected marker's outline stays on top.
        for (ev in events.sortedBy { if (it.id == selectedId) 1 else 0 }) {
            val selected = ev.id == selectedId
            val fx0 = fraction(ev.tStartMs)
            val fx1 = fraction(ev.tEndMs)
            val barW = (dp(5f) + (fx1 - fx0).coerceAtLeast(0f) * w).coerceAtMost(w)
            val x0 = (fx0 * w).coerceIn(0f, (w - barW).coerceAtLeast(0f))
            val inset = if (selected) dp(2f) else dp(6f)
            val top = dp(evTop.value) + inset
            val barH = dp(evHeight.value) - inset * 2f
            val color = eventTypeColor(ev.type).copy(alpha = if (selected) 1f else 0.78f)
            val cr = CornerRadius(dp(4f), dp(4f))
            drawRoundRect(color, Offset(x0, top), Size(barW, barH.coerceAtLeast(dp(6f))), cr)
            if (selected) {
                drawRoundRect(
                    color = DriftText,
                    topLeft = Offset(x0, top),
                    size = Size(barW, barH.coerceAtLeast(dp(6f))),
                    cornerRadius = cr,
                    style = Stroke(width = dp(2f)),
                )
            }
        }

        if (phases.isNotEmpty()) {
            val pTop = dp(68f)
            val pH = dp(24f)
            for (p in phases) {
                if (p.endMs <= startMs || p.startMs >= endMs) continue
                val fx0 = fraction(p.startMs)
                val fx1 = fraction(p.endMs)
                val barW = (dp(3f) + (fx1 - fx0).coerceAtLeast(0f) * w).coerceAtMost(w)
                val x0 = (fx0 * w).coerceIn(0f, (w - barW).coerceAtLeast(0f))
                drawRoundRect(phaseColor(p.stage), Offset(x0, pTop), Size(barW, pH), CornerRadius(dp(4f), dp(4f)))
            }
        }
    }
}

@Composable
fun TimelineTimeLabels(startMs: Long, endMs: Long, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        androidx.compose.material3.Text(fmtTime(startMs), style = MonoMicro, color = DriftTextMuted)
        androidx.compose.material3.Text(fmtTime(startMs + (endMs - startMs) / 2), style = MonoMicro, color = DriftTextMuted)
        androidx.compose.material3.Text(fmtTime(endMs), style = MonoMicro, color = DriftTextMuted)
    }
}
