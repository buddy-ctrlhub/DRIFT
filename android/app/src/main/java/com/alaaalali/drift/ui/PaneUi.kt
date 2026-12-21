package com.alaaalali.drift.ui

import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alaaalali.drift.ui.theme.ActiveSpaltPalette
import com.alaaalali.drift.ui.theme.DriftDanger
import com.alaaalali.drift.ui.theme.DriftMono
import com.alaaalali.drift.ui.theme.DriftSans
import com.alaaalali.drift.ui.theme.SpaltPalette

/** 1em wie in HomeScreen: die CSS-Mocks skalieren auf Handy-Maßstab. */
private const val PEM = 16f

/** m1-Pane-Tokens aus mix.html: Hairlines und Fläche liegen auf der Lichtfarbe. */
val SpaltPalette.paneLine: Color get() = rgb.copy(alpha = 0.38f)
val SpaltPalette.paneLine2: Color get() = rgb.copy(alpha = 0.24f)
val SpaltPalette.paneSurface: Color get() = rgb.copy(alpha = 0.06f)

/** m1-Hintergrund: dunkle Fläche plus zwei weiche Radials, ohne Lichtspalte. */
fun Modifier.paneBackground(): Modifier = drawBehind {
    val p = ActiveSpaltPalette
    drawRect(p.bg)
    drawRect(
        Brush.radialGradient(
            listOf(p.rgb2.copy(alpha = 0.13f), Color.Transparent),
            center = Offset(size.width * 0.9f, size.height * 0.5f),
            radius = size.width * 0.6f,
        )
    )
    drawRect(
        Brush.radialGradient(
            listOf(p.rgb3.copy(alpha = 0.1f), Color.Transparent),
            center = Offset(size.width * 0.9f, size.height * 0.5f),
            radius = size.width * 0.4f,
        )
    )
}

/** Gestrichelter Rahmen wie .al-add im Design. */
fun Modifier.paneDashedBorder(color: Color, radius: androidx.compose.ui.unit.Dp): Modifier = drawBehind {
    drawRoundRect(
        color = color,
        cornerRadius = CornerRadius(radius.toPx()),
        style = Stroke(
            width = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
        ),
    )
}

/**
 * .tr-bar: senkrechte Streifen aus rgb 0 .3em / rgba(rgb,.12) .3em .48em,
 * als wiederholter Gradient – dasselbe Muster wie repeating-linear-gradient.
 */
@Composable
fun paneStripeBrush(top: Color, bottom: Color): Brush {
    val period = with(LocalDensity.current) { (0.48f * PEM).dp.toPx() }
    return Brush.verticalGradient(
        0f to top,
        0.625f to top,
        0.625f to bottom,
        1f to bottom,
        startY = 0f,
        endY = period,
        tileMode = TileMode.Repeated,
    )
}

@Composable
fun PaneKicker(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier,
        fontFamily = DriftMono,
        fontSize = (0.58f * PEM).sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = (0.2f * PEM * 0.58f).sp,
        color = ActiveSpaltPalette.kick,
    )
}

@Composable
fun PaneHero(big: String, unit: String, modifier: Modifier = Modifier) {
    val p = ActiveSpaltPalette
    Row(modifier = modifier) {
        Text(
            big,
            modifier = Modifier.alignByBaseline(),
            style = TextStyle(shadow = Shadow(p.rgb2.copy(alpha = 0.3f), Offset.Zero, 1.1f * PEM)),
            fontFamily = DriftSans,
            fontSize = (2.85f * PEM).sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = (-0.02f * PEM).sp,
            color = p.clock,
            maxLines = 1,
        )
        if (unit.isNotBlank()) {
            Spacer(Modifier.width((0.5f * PEM).dp))
            Text(
                unit.uppercase(),
                modifier = Modifier.alignByBaseline(),
                fontFamily = DriftMono,
                fontSize = (0.6f * PEM).sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = (0.14f * PEM * 0.6f).sp,
                color = p.sub,
                maxLines = 1,
            )
        }
    }
}

/**
 * .meter: feine Lichtskala aus senkrechten Strichen, rechts ausblendend.
 * [fraction] hellt nur den Anteil bis zu diesem Wert auf (Event-Intensität),
 * ohne Angabe bleibt es bei den 62 % aus dem Design.
 */
@Composable
fun PaneMeter(modifier: Modifier = Modifier, fraction: Float? = null) {
    val p = ActiveSpaltPalette
    val lit = fraction?.coerceIn(0f, 1f) ?: 0.62f
    Box(
        modifier
            .fillMaxWidth()
            .height((0.56f * PEM).dp)
            .drawBehind {
                val period = 0.4f * PEM * density
                val stripe = 0.14f * PEM * density
                var x = 0f
                while (x < size.width) {
                    val at = (x + stripe / 2) / size.width
                    drawRect(p.rgb.copy(alpha = if (at <= lit) 1f else 0.18f), Offset(x, 0f), Size(stripe, size.height))
                    x += period
                }
            }
    )
}

@Composable
fun PaneHead(kicker: String, big: String, unit: String, sub: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        PaneKicker(kicker)
        Spacer(Modifier.height((0.08f * PEM).dp))
        PaneHero(big, unit)
        Spacer(Modifier.height((0.26f * PEM).dp))
        PaneSub(sub)
    }
}

@Composable
fun PaneSub(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        fontFamily = DriftSans,
        fontSize = (0.7f * PEM).sp,
        lineHeight = (1.45f * 0.7f * PEM).sp,
        color = ActiveSpaltPalette.sub,
    )
}

@Composable
fun PaneSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier,
        fontFamily = DriftSans,
        fontSize = (0.54f * PEM).sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (0.2f * PEM * 0.54f).sp,
        color = ActiveSpaltPalette.kick,
    )
}

@Composable
fun PaneHairline(modifier: Modifier = Modifier, alpha: Float = 0.24f) {
    Box(modifier.fillMaxWidth().height(1.dp).background(ActiveSpaltPalette.rgb.copy(alpha = alpha)))
}

@Composable
fun PaneNoteText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        fontFamily = DriftSans,
        fontSize = (0.64f * PEM).sp,
        lineHeight = (1.5f * 0.64f * PEM).sp,
        color = ActiveSpaltPalette.sub,
    )
}

@Composable
fun PaneNote(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = ActiveSpaltPalette
    val shape = RoundedCornerShape((0.85f * PEM).dp)
    Box(
        modifier
            .fillMaxWidth()
            .background(p.paneSurface, shape)
            .border(1.dp, p.paneLine2, shape)
            .padding(horizontal = (0.8f * PEM).dp, vertical = (0.55f * PEM).dp),
    ) { content() }
}

@Composable
fun PaneNote(text: String, modifier: Modifier = Modifier) {
    PaneNote(modifier) { PaneNoteText(text) }
}

/**
 * .ae-row/.set-row: Label links, Wert rechts. Mit [onClick] eine Zeile mit „›“,
 * ohne eine statische Zeile (Wert dann in der kräftigen Farbe wie .is-static).
 */
@Composable
fun PaneRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    arrow: Boolean = onClick != null,
    valueColor: Color? = null,
    highlight: Boolean = false,
    selected: Boolean? = null,
) {
    val p = ActiveSpaltPalette
    val shape = RoundedCornerShape((0.85f * PEM).dp)
    val content: @Composable () -> Unit = {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (onClick != null) 48.dp else 32.dp)
                .padding(horizontal = (0.62f * PEM).dp, vertical = (0.24f * PEM).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                modifier = Modifier.weight(1f),
                fontFamily = DriftMono,
                fontSize = (0.62f * PEM).sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (0.04f * PEM * 0.62f).sp,
                color = p.sub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width((0.5f * PEM).dp))
            if (selected == true) {
                Text(
                    "✓",
                    modifier = Modifier.clearAndSetSemantics {},
                    fontFamily = DriftMono,
                    fontSize = (0.6f * PEM).sp,
                    fontWeight = FontWeight.Bold,
                    color = p.soft,
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                if (arrow) "$value ›" else value,
                // The chevron is decoration: TalkBack should hear the value, not "greater than".
                modifier = Modifier
                    .widthIn(max = 190.dp)
                    .then(if (arrow) Modifier.semantics { contentDescription = value } else Modifier),
                fontFamily = DriftMono,
                fontSize = (0.6f * PEM).sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (0.08f * PEM * 0.6f).sp,
                color = valueColor ?: if (onClick != null) p.soft else p.clock,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (onClick != null) {
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        val clickModifier = if (selected != null) {
            Modifier.selectable(
                selected = selected,
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.RadioButton,
                onClick = onClick,
            )
        } else {
            Modifier.clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
        }
        Surface(
            modifier = modifier.fillMaxWidth().then(clickModifier).pressScale(interaction),
            shape = shape,
            color = if (highlight) p.rgb.copy(alpha = 0.1f) else p.paneSurface,
            border = BorderStroke(
                1.dp,
                when {
                    focused -> p.soft
                    highlight -> p.rgb.copy(alpha = 0.8f)
                    else -> p.paneLine2
                },
            ),
        ) { content() }
    } else {
        Box(
            modifier.fillMaxWidth()
                .background(if (highlight) p.rgb.copy(alpha = 0.1f) else p.paneSurface, shape)
                .border(1.dp, if (highlight) p.rgb.copy(alpha = 0.8f) else p.paneLine2, shape)
        ) { content() }
    }
}

@Composable
fun PaneChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = ActiveSpaltPalette
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        modifier = modifier
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .pressScale(interaction),
        shape = RoundedCornerShape((0.65f * PEM).dp),
        color = if (selected) p.rgb else Color.Transparent,
        border = BorderStroke(
            1.dp,
            when {
                focused -> p.soft
                selected -> p.rgb
                else -> p.paneLine
            },
        ),
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = (0.35f * PEM).dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected) {
                Text(
                    "✓",
                    modifier = Modifier.clearAndSetSemantics {},
                    fontFamily = DriftSans,
                    fontSize = (0.55f * PEM).sp,
                    fontWeight = FontWeight.Bold,
                    color = p.on,
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                label,
                fontFamily = DriftSans,
                fontSize = (0.55f * PEM).sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (0.04f * PEM * 0.55f).sp,
                color = if (selected) p.on else p.muted,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun PaneAddButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = ActiveSpaltPalette
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .paneDashedBorder(p.paneLine, (1f * PEM).dp)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .pressScale(interaction),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("+", modifier = Modifier.clearAndSetSemantics {}, fontFamily = DriftSans, fontSize = (0.96f * PEM).sp, fontWeight = FontWeight.SemiBold, color = p.soft)
        Spacer(Modifier.width(8.dp))
        Text(
            text.uppercase(),
            fontFamily = DriftSans,
            fontSize = (0.74f * PEM).sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (0.12f * PEM * 0.74f).sp,
            color = p.soft,
        )
    }
}

/** .al-sw: Pill-Track mit laufendem Knopf; checked ist in m1 die volle Lichtfarbe. */
@Composable
fun PaneSwitch(
    checked: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    description: String? = null,
) {
    val p = ActiveSpaltPalette
    val knob by animateDpAsState(
        if (checked) (1f * PEM).dp else 0.dp,
        tween(200, easing = EaseOut),
        label = "switchKnob",
    )
    // Lambda offset: the knob position is read during layout, not recomposed.
    val knobOffset = with(LocalDensity.current) { ((0.19f * PEM).dp + knob).roundToPx() }
    val touch = if (onCheckedChange != null) {
        Modifier
            .size(48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
    } else {
        Modifier.size(48.dp)
    }
    Box(modifier.then(touch), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .width((2.45f * PEM).dp)
                .height((1.4f * PEM).dp)
                .background(if (checked) p.rgb else Color.White.copy(alpha = 0.03f), CircleShape)
                .border(1.dp, if (checked) Color.Transparent else p.paneLine, CircleShape),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .offset { IntOffset(knobOffset, 0) }
                    .size((0.96f * PEM).dp)
                    .background(if (checked) p.ink else p.muted, CircleShape),
            )
        }
    }
}

@Composable
fun PaneStepButton(
    kind: GlyphKind,
    description: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = ActiveSpaltPalette
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = Modifier
            .size(48.dp)
            .pressScale(interaction)
            .semantics { contentDescription = description },
        shape = CircleShape,
        color = p.paneSurface,
        border = BorderStroke(1.dp, if (enabled) p.paneLine else p.rgb.copy(alpha = 0.12f)),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Glyph(
                kind,
                color = if (enabled) p.clock else p.muted,
                modifier = Modifier.clearAndSetSemantics {},
                size = 18.dp,
            )
        }
    }
}

/** .cta im Pane: Pill aus rgba(rgb,.05) mit Hairline und Lichtpunkt; [filled] als laute Hauptaktion. */
@Composable
fun PaneButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    dot: Boolean = true,
    ghost: Boolean = false,
    filled: Boolean = false,
) {
    val p = ActiveSpaltPalette
    val accent = if (danger) DriftDanger else p.rgb
    val tint = when {
        danger -> DriftDanger
        filled -> p.on
        ghost -> p.muted
        else -> p.soft
    }
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).pressScale(interaction),
        shape = RoundedCornerShape(percent = 50),
        color = when {
            filled -> accent
            ghost -> Color.Transparent
            else -> accent.copy(alpha = 0.05f)
        },
        border = if (filled) null else BorderStroke(
            1.dp,
            when {
                !enabled -> accent.copy(alpha = 0.2f)
                ghost -> p.paneLine2
                else -> accent.copy(alpha = 0.42f)
            },
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (dot) {
                val dotColor = if (filled) p.on else accent
                Box(
                    Modifier
                        .size((0.44f * PEM).dp)
                        .background(dotColor, CircleShape)
                        .drawBehind { drawCircle(dotColor.copy(alpha = 0.4f), radius = size.minDimension * 1.4f) }
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text.uppercase(),
                fontFamily = DriftMono,
                fontSize = (0.72f * PEM).sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (0.16f * PEM * 0.72f).sp,
                color = if (enabled) tint else p.muted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun PaneTextAction(text: String, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text.uppercase(),
            fontFamily = DriftMono,
            fontSize = (0.6f * PEM).sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (0.14f * PEM * 0.6f).sp,
            color = color,
        )
    }
}

/** .tr-facts: drei Werte mit Trennlinien, Labels als Mono-Mikro. */
@Composable
fun PaneFacts(facts: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    val p = ActiveSpaltPalette
    Column(modifier.fillMaxWidth().padding(top = (0.85f * PEM).dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.paneLine2))
        Row(
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(top = (0.65f * PEM).dp)
        ) {
            facts.forEachIndexed { i, (value, label) ->
                Column(
                    Modifier
                        .weight(1f)
                        .then(
                            if (i > 0) {
                                Modifier
                                    .drawBehind {
                                        drawLine(
                                            p.paneLine2,
                                            Offset(0f, 0f),
                                            Offset(0f, size.height),
                                            1.dp.toPx(),
                                        )
                                    }
                                    .padding(start = (0.9f * PEM).dp)
                            } else Modifier
                        )
                ) {
                    Text(
                        value,
                        fontFamily = DriftMono,
                        fontSize = (0.95f * PEM).sp,
                        fontWeight = FontWeight.Medium,
                        color = p.soft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        label.uppercase(),
                        modifier = Modifier.padding(top = (0.28f * PEM).dp),
                        fontFamily = DriftMono,
                        fontSize = (0.5f * PEM).sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (0.14f * PEM * 0.5f).sp,
                        color = p.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
