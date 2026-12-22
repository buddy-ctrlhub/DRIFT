package com.alaaalali.drift.ui

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.LayoutDirection
import com.alaaalali.drift.R
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.ui.theme.ActiveSpaltPalette
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftDanger
import com.alaaalali.drift.ui.theme.DriftMono
import com.alaaalali.drift.ui.theme.DriftNoise
import com.alaaalali.drift.ui.theme.DriftSnore
import com.alaaalali.drift.ui.theme.DriftSurface
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted
import com.alaaalali.drift.ui.theme.MonoLabel
import com.alaaalali.drift.ui.theme.MonoMicro

fun eventTypeColor(type: String): Color = when (type) {
    "snore" -> DriftSnore
    "speech" -> DriftAccent
    else -> DriftNoise
}

// m1-Hairlines liegen zwischen 18 und 24 % Deckkraft auf einer 5-%-Fläche.
private const val HairlineAlpha = 0.24f
// WCAG 1.4.11: the outline of an enabled control needs 3:1 against the background.
private const val BorderAlpha = 0.6f
private const val SurfaceAlpha = 0.05f
private val PillShape = RoundedCornerShape(percent = 50)

/** Shared settings key for the calm mode (stored value kept for existing installs). */
const val KEY_AMBIENT_FX = "ambient_fx"

/** "Ruhige Effekte" on: decorative animations stay still. Default is on. */
// Last value read from the store: HomeScreen composes with it so the setting
// does not flash its default for one frame.
@Volatile private var ambientFxCached: Boolean? = null

fun calmFxEnabled(context: Context): Boolean {
    val enabled = DriftStore.get(context, KEY_AMBIENT_FX) != "0"
    ambientFxCached = enabled
    return enabled
}

/** Last known value in this process, or the store's default while it is unknown. */
fun calmFxKnown(): Boolean = ambientFxCached ?: true

/**
 * Press feedback for tappable surfaces: .97 scale in 120ms ease-out.
 * Compose shortens the duration itself when animations are turned off (MotionDurationScale).
 */
@Composable
fun Modifier.pressScale(interaction: MutableInteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(durationMillis = 120, easing = EaseOut),
        label = "pressScale",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Type-only brand mark: mono, uppercase, wide tracking. No logo image. */
@Composable
fun DriftWordmark(modifier: Modifier = Modifier, color: Color = ActiveSpaltPalette.clock) {
    Text(
        "DRIFT",
        modifier = modifier,
        fontFamily = DriftMono,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.2f.em,
        color = color,
    )
}

/** Secondary text action: one 48dp touch height and one padding everywhere. */
@Composable
fun DriftTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = DriftTextMuted,
    style: TextStyle = MonoLabel,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        Text(text.uppercase(), style = style, color = color)
    }
}

@Composable
fun BackRow(onBack: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val back = stringResource(R.string.common_back)
        // The chevron is an icon: mirror it in RTL like a platform back arrow.
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        DriftTextButton(
            text = if (rtl) back.replace('‹', '›') else back,
            onClick = onBack,
            style = MonoMicro,
        )
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = ActiveSpaltPalette
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = p.paneSurface,
        shape = RoundedCornerShape((0.85f * 16).dp),
        border = BorderStroke(1.dp, p.paneLine2),
    ) {
        Column(Modifier.padding(18.dp)) {
            if (title != null) {
                PaneSectionLabel(title)
                Spacer(Modifier.height(10.dp))
            }
            content()
        }
    }
}

@Composable
fun DriftPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).pressScale(interaction),
        shape = PillShape,
        color = DriftAccent.copy(alpha = SurfaceAlpha),
        border = BorderStroke(
            1.dp,
            DriftAccent.copy(alpha = when {
                !enabled -> HairlineAlpha
                focused -> 0.85f
                else -> BorderAlpha
            }),
        ),
    ) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text.uppercase(),
                style = MonoLabel,
                color = if (enabled) DriftText else DriftTextMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun DriftSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    val tint = if (danger) DriftDanger else DriftTextMuted
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).pressScale(interaction),
        shape = PillShape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, tint.copy(alpha = if (focused) 0.75f else BorderAlpha)),
    ) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (leading != null) {
                    leading()
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text.uppercase(),
                    style = MonoLabel,
                    color = if (enabled) tint else DriftTextMuted,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
fun Dot(color: Color, size: Int = 10) {
    Box(Modifier.size(size.dp).background(color, CircleShape))
}

enum class GlyphKind { Minus, Plus, ChevronLeft, ChevronRight, ChevronDown, Play, Stop }

/** Small vector glyphs drawn with Canvas: no icon dependency and the same shape on every font. */
@Composable
fun Glyph(
    kind: GlyphKind,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 12.dp,
) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = h * 0.14f
        when (kind) {
            GlyphKind.Minus ->
                drawLine(color, Offset(w * 0.15f, h / 2), Offset(w * 0.85f, h / 2), stroke, StrokeCap.Round)
            GlyphKind.Plus -> {
                drawLine(color, Offset(w * 0.15f, h / 2), Offset(w * 0.85f, h / 2), stroke, StrokeCap.Round)
                drawLine(color, Offset(w / 2, h * 0.15f), Offset(w / 2, h * 0.85f), stroke, StrokeCap.Round)
            }
            GlyphKind.ChevronRight -> {
                drawLine(color, Offset(w * 0.35f, h * 0.2f), Offset(w * 0.65f, h / 2), stroke, StrokeCap.Round)
                drawLine(color, Offset(w * 0.65f, h / 2), Offset(w * 0.35f, h * 0.8f), stroke, StrokeCap.Round)
            }
            GlyphKind.ChevronLeft -> {
                drawLine(color, Offset(w * 0.65f, h * 0.2f), Offset(w * 0.35f, h / 2), stroke, StrokeCap.Round)
                drawLine(color, Offset(w * 0.35f, h / 2), Offset(w * 0.65f, h * 0.8f), stroke, StrokeCap.Round)
            }
            GlyphKind.ChevronDown -> {
                drawLine(color, Offset(w * 0.2f, h * 0.35f), Offset(w / 2, h * 0.65f), stroke, StrokeCap.Round)
                drawLine(color, Offset(w / 2, h * 0.65f), Offset(w * 0.8f, h * 0.35f), stroke, StrokeCap.Round)
            }
            GlyphKind.Play -> drawPath(
                Path().apply {
                    moveTo(w * 0.25f, h * 0.15f)
                    lineTo(w * 0.85f, h * 0.5f)
                    lineTo(w * 0.25f, h * 0.85f)
                    close()
                },
                color,
            )
            GlyphKind.Stop -> drawRect(color, Offset(w * 0.2f, h * 0.2f), Size(w * 0.6f, h * 0.6f))
        }
    }
}

/** Label + value row with 48dp stepper buttons for time/count adjustments. */
@Composable
fun StepperRow(
    label: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    minusEnabled: Boolean = true,
    plusEnabled: Boolean = true,
    minusLabel: String = stringResource(R.string.common_decrease),
    plusLabel: String = stringResource(R.string.common_increase),
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label.uppercase(),
            style = MonoMicro,
            color = DriftTextMuted,
            modifier = Modifier.weight(1f),
        )
        StepButton(GlyphKind.Minus, minusEnabled, minusLabel, onMinus)
        Text(
            value,
            style = MaterialTheme.typography.titleLarge.copy(fontFamily = DriftMono),
            color = DriftText,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 84.dp)
        )
        StepButton(GlyphKind.Plus, plusEnabled, plusLabel, onPlus)
    }
}

@Composable
private fun StepButton(kind: GlyphKind, enabled: Boolean, description: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = Modifier.size(48.dp).pressScale(interaction).semantics { contentDescription = description },
        shape = CircleShape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, DriftAccent.copy(alpha = if (enabled) BorderAlpha else 0.12f)),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Glyph(
                kind,
                color = if (enabled) DriftAccent else DriftTextMuted,
                modifier = Modifier.clearAndSetSemantics {},
                size = 16.dp,
            )
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    infoText: String? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DriftSurface,
        shape = RoundedCornerShape(20.dp),
        titleContentColor = DriftText,
        textContentColor = DriftTextMuted,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Row(verticalAlignment = Alignment.Top) {
                Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (infoText != null) {
                    Spacer(Modifier.width(8.dp))
                    InfoDot(infoText)
                }
            }
        },
        confirmButton = {
            DriftTextButton(confirmLabel, onConfirm, color = DriftDanger)
        },
        dismissButton = {
            DriftTextButton(stringResource(R.string.common_cancel), onDismiss)
        },
    )
}

/**
 * Small ⓘ that opens [text] in a dialog: a long explanation stays reachable
 * without taking up the screen. The dot is labelled with the start of its own
 * explanation, so screen-reader users can tell the dots apart.
 */
@Composable
fun InfoDot(text: String, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val infoDesc = stringResource(R.string.common_more_info, text.substringBefore('.').take(60))
    Box(
        modifier
            .size(48.dp)
            .clickable { open = true }
            .semantics {
                role = Role.Button
                contentDescription = infoDesc
            },
        contentAlignment = Alignment.Center,
    ) {
        val ringAlpha = 1f
        Box(
            Modifier.size(14.dp).border(1.dp, DriftTextMuted.copy(alpha = ringAlpha), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            // Drawn, not typed: a text "i" sits off-centre and changes shape with the font.
            Canvas(Modifier.size(6.dp).clearAndSetSemantics {}) {
                val w = size.width
                val h = size.height
                val color = DriftTextMuted.copy(alpha = ringAlpha)
                drawCircle(color, radius = w * 0.1f, center = Offset(w / 2, h * 0.2f))
                val stemW = w * 0.2f
                drawRoundRect(
                    color = color,
                    topLeft = Offset((w - stemW) / 2, h * 0.4f),
                    size = Size(stemW, h * 0.44f),
                    cornerRadius = CornerRadius(stemW / 2),
                )
            }
        }
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            containerColor = DriftSurface,
            shape = RoundedCornerShape(20.dp),
            textContentColor = DriftTextMuted,
            text = {
                // Fade/scale on open; Compose scales it down with the system motion setting.
                val visible = remember { MutableTransitionState(false).apply { targetState = true } }
                AnimatedVisibility(
                    visibleState = visible,
                    enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.96f),
                ) {
                    Text(text, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                DriftTextButton(stringResource(R.string.common_ok), { open = false }, color = DriftAccent)
            },
        )
    }
}

/** Small "value / label" column used in 2-column stat rows, like .tr-fact. */
@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, sub: String? = null) {
    val p = ActiveSpaltPalette
    Column(modifier.heightIn(min = 56.dp), verticalArrangement = Arrangement.Center) {
        Text(
            value,
            fontFamily = DriftMono,
            fontSize = (0.95f * 16).sp,
            fontWeight = FontWeight.Medium,
            color = p.soft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            label.uppercase(),
            modifier = Modifier.padding(top = (0.28f * 16).dp),
            fontFamily = DriftMono,
            fontSize = (0.7f * 16).sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = (0.14f * 16 * 0.5f).sp,
            color = p.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (sub != null) {
            Text(
                sub,
                fontFamily = DriftMono,
                fontSize = (0.7f * 16).sp,
                color = p.sub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Consistent screen title: DRIFT wordmark, title, optional subtitle. */
@Composable
fun DriftScreenTitle(title: String, subtitle: String? = null) {
    Column(Modifier.fillMaxWidth()) {
        DriftWordmark()
        Spacer(Modifier.height(6.dp))
        Text(
            title,
            style = MaterialTheme.typography.headlineMedium,
            color = DriftText,
        )
        if (subtitle != null) {
            Spacer(Modifier.height(4.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = DriftTextMuted)
        }
    }
}
