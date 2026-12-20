package com.alaaalali.drift.ui

import android.content.Context
import android.os.PowerManager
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.annotation.StringRes
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alaaalali.drift.BuildConfig
import com.alaaalali.drift.R
import com.alaaalali.drift.alarm.AlarmScheduler
import com.alaaalali.drift.data.DriftRepository
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.data.HomeUiState
import com.alaaalali.drift.data.WhisperLanguages
import com.alaaalali.drift.health.HealthReader
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftAccentDim
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftDanger
import com.alaaalali.drift.ui.theme.DriftSurface
import com.alaaalali.drift.ui.theme.DriftSurface2
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted
import com.alaaalali.drift.ui.theme.MonoLabel
import com.alaaalali.drift.ui.theme.MonoMicro
import com.alaaalali.drift.ui.theme.SpaltPalettes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val RETENTION_PRESETS = listOf(7, 14, 30, 90)

@StringRes
private fun paletteNameRes(id: String): Int = when (id) {
    "rot" -> R.string.palette_rot
    "bernstein" -> R.string.palette_bernstein
    "mond" -> R.string.palette_mond
    "salbei" -> R.string.palette_salbei
    "amethyst" -> R.string.palette_amethyst
    else -> R.string.palette_kerze
}

@Composable
fun SettingsScreen(
    repo: DriftRepository,
    onBack: () -> Unit,
    onRequestHealth: () -> Unit,
    healthRefreshKey: Int,
    onDataDeleted: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val appState by repo.state.collectAsStateWithLifecycle()
    // Retention during a recording would hold the engine mutex and starve the audio feed.
    val recording = appState is HomeUiState.Recording
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val hcAvailable = remember(resumeTick) { HealthReader.available(ctx) }
    var hcGranted by remember { mutableStateOf(false) }
    var hcMissing by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(healthRefreshKey, resumeTick) {
        // Health Connect is IPC: never block the UI thread with it.
        val granted = if (hcAvailable) {
            withContext(Dispatchers.IO) { HealthReader.grantedPermissions(ctx) }
        } else {
            emptySet()
        }
        hcGranted = granted.isNotEmpty()
        hcMissing = if (hcAvailable) HealthReader.missingNames(ctx, granted) else emptyList()
    }

    var retention by remember { mutableStateOf(DriftStore.DEFAULT_RETENTION_DAYS) }
    var palette by remember { mutableStateOf("rot") }
    var ambientFx by remember { mutableStateOf(true) }
    var whisperLang by remember { mutableStateOf(WhisperLanguages.DEFAULT) }
    var langSaveFailed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // The store is SQLite shared with :whisper – read it off the UI thread.
        withContext(Dispatchers.IO) {
            retention = try {
                DriftStore.retentionDays(ctx)
            } catch (_: Throwable) {
                // Keep the shown default: nothing is deleted from here on a failed read.
                DriftStore.DEFAULT_RETENTION_DAYS
            }
            palette = DriftStore.palette(ctx)
            ambientFx = ambientFxEnabled(ctx)
            whisperLang = DriftStore.whisperLang(ctx)
        }
    }
    var cleanupMsg by remember { mutableStateOf<String?>(null) }
    var cleanupBusy by remember { mutableStateOf(false) }
    var showDeleteAll by remember { mutableStateOf(false) }
    var deleteAllBusy by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val modelReady = remember(resumeTick) { repo.modelReady() }
    val batteryOk = remember(resumeTick) {
        try {
            (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
        } catch (_: Throwable) {
            true
        }
    }

    fun chooseRetention(days: Int) {
        val previous = retention
        retention = days
        cleanupMsg = null
        scope.launch(Dispatchers.IO) {
            if (!DriftStore.setRetentionDays(ctx, days)) {
                // Roll the chip back: the store still enforces the old value.
                retention = previous
                cleanupMsg = ctx.getString(R.string.settings_retention_save_failed)
            }
        }
    }

    fun chooseWhisperLang(code: String) {
        val previous = whisperLang
        whisperLang = code
        langSaveFailed = false
        scope.launch(Dispatchers.IO) {
            if (!DriftStore.setWhisperLang(ctx, code)) {
                whisperLang = previous
                langSaveFailed = true
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(DriftBg),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column {
                BackRow(onBack = onBack)
                Spacer(Modifier.height(4.dp))
                DriftScreenTitle(stringResource(R.string.settings_title), stringResource(R.string.settings_subtitle))
            }
        }

        item {
            SectionCard(title = stringResource(R.string.settings_light)) {
                Text(
                    stringResource(R.string.settings_light_question),
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriftText,
                )
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (row in SpaltPalettes.chunked(2)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (p in row) {
                                val selected = palette == p.id
                                Surface(
                                    onClick = {
                                        palette = p.id
                                        com.alaaalali.drift.ui.theme.ActiveSpaltPalette = p
                                        scope.launch(Dispatchers.IO) { DriftStore.setPalette(ctx, p.id) }
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    color = if (selected) p.rgb.copy(alpha = 0.16f) else DriftSurface2,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, if (selected) p.rgb else DriftSurface2),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(Modifier.size(14.dp).background(p.rgb, CircleShape))
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            stringResource(paletteNameRes(p.id)),
                                            style = MonoLabel,
                                            color = if (selected) p.soft else DriftTextMuted,
                                        )
                                    }
                                }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.settings_appearance)) {
                val setAmbient: (Boolean) -> Unit = { on ->
                    ambientFx = on
                    scope.launch(Dispatchers.IO) { DriftStore.set(ctx, KEY_AMBIENT_FX, if (on) "1" else "0") }
                }
                Row(
                    Modifier.fillMaxWidth().toggleable(value = ambientFx, role = Role.Switch, onValueChange = setAmbient),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.settings_calm_fx),
                            style = MaterialTheme.typography.titleLarge,
                            color = DriftText,
                        )
                        Text(
                            stringResource(R.string.settings_calm_fx_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                        )
                    }
                    Switch(
                        checked = ambientFx,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = DriftBg,
                            checkedTrackColor = DriftAccent,
                            uncheckedThumbColor = DriftTextMuted,
                            uncheckedTrackColor = DriftSurface2,
                        ),
                    )
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.privacy_title)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Text(
                        stringResource(R.string.settings_privacy_line),
                        style = MaterialTheme.typography.bodyLarge,
                        color = DriftText,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    InfoDot(stringResource(R.string.settings_privacy_info))
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.health_connect_name)) {
                when {
                    !hcAvailable -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.settings_health_unavailable),
                                style = MaterialTheme.typography.titleLarge,
                                color = DriftText,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            InfoDot(stringResource(R.string.settings_health_unavailable_info))
                        }
                    }
                    hcGranted -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.settings_health_connected),
                                style = MaterialTheme.typography.titleLarge,
                                color = DriftText,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            InfoDot(stringResource(R.string.settings_health_connected_info))
                        }
                        if (hcMissing.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                stringResource(R.string.settings_health_missing, hcMissing.joinToString(", ")),
                                style = MaterialTheme.typography.bodyMedium,
                                color = DriftTextMuted,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        DriftSecondaryButton(stringResource(R.string.settings_health_change), onRequestHealth)
                    }
                    else -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.settings_health_not_granted),
                                style = MaterialTheme.typography.titleLarge,
                                color = DriftText,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            InfoDot(stringResource(R.string.settings_health_not_granted_info))
                        }
                        Spacer(Modifier.height(10.dp))
                        DriftSecondaryButton(stringResource(R.string.settings_health_connect), onRequestHealth)
                    }
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.settings_retention)) {
                Text(
                    stringResource(R.string.settings_retention_auto_delete),
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriftText,
                )
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (d in RETENTION_PRESETS) {
                        val selected = retention == d
                        Surface(
                            onClick = { chooseRetention(d) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            color = if (selected) DriftAccent.copy(alpha = 0.16f) else DriftSurface2,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, if (selected) DriftAccent else DriftAccent.copy(alpha = 0.24f)),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    "$d",
                                    style = MonoLabel,
                                    color = if (selected) DriftText else DriftTextMuted,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    stringResource(R.string.settings_retention_days_unit),
                                    style = MonoMicro,
                                    color = if (selected) DriftAccent else DriftTextMuted,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Text(
                        stringResource(R.string.settings_retention_older, retention),
                        style = MonoMicro,
                        color = DriftTextMuted,
                        modifier = Modifier.weight(1f),
                    )
                    InfoDot(stringResource(R.string.settings_retention_older_info, retention))
                }
                Spacer(Modifier.height(10.dp))
                DriftSecondaryButton(
                    text = if (cleanupBusy) stringResource(R.string.settings_cleanup_busy) else stringResource(R.string.settings_cleanup_now),
                    onClick = {
                        cleanupBusy = true
                        cleanupMsg = null
                        scope.launch {
                            repo.enforceRetention(retention)
                                .onSuccess { deleted ->
                                    cleanupMsg = if (deleted > 0) ctx.resources.getQuantityString(R.plurals.settings_retention_deleted, deleted, deleted)
                                    else ctx.getString(R.string.settings_cleanup_nothing, retention)
                                }
                                .onFailure { cleanupMsg = ctx.getString(R.string.settings_cleanup_failed, it.message ?: ctx.getString(R.string.common_unknown_error)) }
                            cleanupBusy = false
                        }
                    },
                    enabled = !cleanupBusy && !recording,
                )
                if (recording) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.settings_cleanup_not_recording),
                        style = MonoMicro,
                        color = DriftTextMuted,
                    )
                }
                if (cleanupMsg != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(cleanupMsg.orEmpty(), style = MonoMicro, color = DriftTextMuted)
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.settings_language_model)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(if (modelReady) DriftAccent else DriftDanger, size = 10)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (modelReady) stringResource(R.string.settings_model_ready) else stringResource(R.string.settings_model_missing),
                        style = MaterialTheme.typography.titleLarge,
                        color = DriftText,
                        modifier = Modifier.weight(1f),
                    )
                    InfoDot(stringResource(R.string.settings_model_info))
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.settings_transcription_language),
                    style = MaterialTheme.typography.titleLarge,
                    color = DriftText,
                )
                Text(
                    stringResource(R.string.settings_transcription_language_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriftTextMuted,
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (l in WhisperLanguages.all) {
                        val selected = whisperLang == l.code
                        Surface(
                            onClick = { chooseWhisperLang(l.code) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            color = if (selected) DriftAccent.copy(alpha = 0.16f) else DriftSurface2,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, if (selected) DriftAccent else DriftAccent.copy(alpha = 0.24f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(l.nameRes),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (selected) DriftText else DriftTextMuted,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    if (l.code.isEmpty()) "AUTO" else l.code.uppercase(),
                                    style = MonoMicro,
                                    color = if (selected) DriftAccent else DriftTextMuted,
                                )
                            }
                        }
                    }
                }
                if (langSaveFailed) {
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.settings_language_save_failed), style = MonoMicro, color = DriftDanger)
                }
            }
        }

        if (!batteryOk) {
            item {
                SectionCard(title = stringResource(R.string.settings_battery)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Text(
                            stringResource(R.string.settings_battery_recommend),
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        InfoDot(stringResource(R.string.settings_battery_info))
                    }
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.settings_delete_all)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Text(
                        stringResource(R.string.settings_delete_all_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    InfoDot(stringResource(R.string.settings_delete_all_info))
                }
                Spacer(Modifier.height(10.dp))
                DriftSecondaryButton(
                    text = stringResource(R.string.settings_delete_all),
                    onClick = { showDeleteAll = true },
                    danger = true,
                    enabled = !deleteAllBusy && !recording,
                )
                if (recording) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.settings_delete_not_recording),
                        style = MonoMicro,
                        color = DriftTextMuted,
                    )
                }
                if (deleteError != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(deleteError.orEmpty(), style = MonoMicro, color = DriftDanger)
                }
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = DriftSurface,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, DriftAccent.copy(alpha = 0.24f)),
            ) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME), style = MonoLabel, color = DriftAccentDim)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.settings_tagline),
                        style = MonoMicro,
                        color = DriftTextMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    if (showDeleteAll && !recording) {
        ConfirmDialog(
            title = stringResource(R.string.settings_delete_dialog_title),
            text = stringResource(R.string.settings_delete_dialog_text),
            confirmLabel = stringResource(R.string.settings_delete_dialog_confirm),
            onConfirm = {
                showDeleteAll = false
                deleteAllBusy = true
                deleteError = null
                scope.launch {
                    // Cancel while the alarm ids still exist in the store; afterwards they
                    // are gone. Reads SQLite, so off the UI thread.
                    withContext(Dispatchers.IO) { AlarmScheduler.cancel(ctx) }
                    repo.deleteAll()
                        .onSuccess {
                            deleteAllBusy = false
                            onDataDeleted()
                        }
                        .onFailure {
                            deleteAllBusy = false
                            deleteError = ctx.getString(R.string.settings_delete_failed, it.message ?: ctx.getString(R.string.common_unknown_error))
                            // The alarms were cancelled before the delete; nothing was
                            // deleted, so put them back instead of leaving them silent.
                            AlarmScheduler.scheduleNextAsync(ctx)
                        }
                }
            },
            onDismiss = { showDeleteAll = false },
        )
    }
}
