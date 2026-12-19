package com.alaaalali.drift.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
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
private const val SurfaceAlpha = 0.05f
private val PillShape = RoundedCornerShape(percent = 50)

@Composable
fun BackRow(onBack: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            onClick = onBack,
            modifier = Modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 4.dp),
        ) {
            Text("‹ ZURÜCK", style = MonoMicro, color = DriftTextMuted)
        }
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
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = DriftAccent.copy(alpha = SurfaceAlpha),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, DriftAccent.copy(alpha = HairlineAlpha)),
    ) {
        Column(Modifier.padding(18.dp)) {
            if (title != null) {
                Text(title.uppercase(), style = MonoLabel, color = DriftTextMuted)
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
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = PillShape,
        color = DriftAccent.copy(alpha = SurfaceAlpha),
        border = BorderStroke(1.dp, DriftAccent.copy(alpha = if (enabled) 0.42f else HairlineAlpha)),
    ) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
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
) {
    val tint = if (danger) DriftDanger else DriftTextMuted
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = PillShape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, tint.copy(alpha = HairlineAlpha)),
    ) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text.uppercase(),
                style = MonoLabel,
                color = if (enabled) tint else DriftTextMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun Dot(color: Color, size: Int = 10) {
    Box(Modifier.size(size.dp).background(color, CircleShape))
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
    minusLabel: String = "Verringern",
    plusLabel: String = "Erhöhen",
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
        StepButton("−", minusEnabled, minusLabel, onMinus)
        Text(
            value,
            style = MaterialTheme.typography.titleLarge.copy(fontFamily = DriftMono),
            color = DriftText,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(84.dp)
        )
        StepButton("+", plusEnabled, plusLabel, onPlus)
    }
}

@Composable
private fun StepButton(sign: String, enabled: Boolean, description: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp).semantics { contentDescription = description },
        shape = CircleShape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, DriftAccent.copy(alpha = if (enabled) HairlineAlpha else 0.12f)),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                sign,
                fontFamily = DriftMono,
                fontSize = 20.sp,
                color = if (enabled) DriftAccent else DriftTextMuted,
                modifier = Modifier.clearAndSetSemantics {},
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
            TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(confirmLabel.uppercase(), style = MonoLabel, color = DriftDanger)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("ABBRECHEN", style = MonoLabel, color = DriftTextMuted)
            }
        },
    )
}

/**
 * Small ⓘ that opens [text] in a dialog: a long explanation stays reachable
 * without taking up the screen. The dot is labelled "Mehr erfahren"; the
 * explanation itself is not part of the button's label.
 */
@Composable
fun InfoDot(text: String, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(24.dp)
            .clickable { open = true }
            .semantics {
                role = Role.Button
                contentDescription = "Mehr erfahren"
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(16.dp).border(1.dp, DriftTextMuted, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "i",
                fontFamily = DriftMono,
                fontSize = 10.sp,
                color = DriftTextMuted,
                modifier = Modifier.clearAndSetSemantics {},
            )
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
                TextButton(onClick = { open = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("OK", style = MonoLabel, color = DriftAccent)
                }
            },
        )
    }
}

/** Small "label / value" column used in 2-column stat rows. */
@Composable
fun StatTile(label: String, value: String, sub: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.heightIn(min = 56.dp), verticalArrangement = Arrangement.Center) {
        Text(label.uppercase(), style = MonoMicro, color = DriftTextMuted)
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.bodyLarge, color = DriftText)
        if (sub != null) {
            Text(sub, style = MonoMicro, color = DriftTextMuted)
        }
    }
}

/** Consistent screen scaffold: dark background, horizontal padding, scrollable body. */
@Composable
fun DriftScreenTitle(title: String, subtitle: String? = null) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            title,
            style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = (-0.04f).em),
            color = DriftText,
        )
        if (subtitle != null) {
            Spacer(Modifier.height(4.dp))
            Text(subtitle, style = MonoMicro, color = DriftTextMuted)
        }
    }
}
