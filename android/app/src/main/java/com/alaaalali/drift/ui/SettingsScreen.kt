package com.alaaalali.drift.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.alaaalali.drift.ui.theme.ActiveSpaltPalette
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftDanger
import com.alaaalali.drift.ui.theme.DriftMono
import com.alaaalali.drift.ui.theme.DriftSans
import com.alaaalali.drift.ui.theme.DriftSurface
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted
import com.alaaalali.drift.ui.theme.SpaltPalette
import com.alaaalali.drift.ui.theme.SpaltPalettes
import com.alaaalali.drift.ui.theme.spaltPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val EM = 16f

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

    var retention by remember { mutableIntStateOf(DriftStore.DEFAULT_RETENTION_DAYS) }
    // Empty until a Ko-fi link is stored: the support row then stays disabled.
    var donateUrl by remember { mutableStateOf("") }
    var palette by remember { mutableStateOf("mond") }
    var ambientFx by remember { mutableStateOf(true) }
    var whisperLang by remember { mutableStateOf(WhisperLanguages.systemDefault()) }
    var langSaveFailed by remember { mutableStateOf(false) }
    var showLangPicker by remember { mutableStateOf(false) }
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
            ambientFx = calmFxEnabled(ctx)
            whisperLang = DriftStore.whisperLang(ctx)
            donateUrl = DriftStore.get(ctx, DriftStore.KEY_DONATE).orEmpty()
        }
    }
    var cleanupMsg by remember { mutableStateOf<String?>(null) }
    var cleanupBusy by remember { mutableStateOf(false) }
    var showDeleteAll by remember { mutableStateOf(false) }
    var deleteAllBusy by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    // Used space of the local store, so "delete everything" is an informed choice.
    var storageMb by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(resumeTick, deleteAllBusy) {
        storageMb = withContext(Dispatchers.IO) {
            try {
                java.io.File(DriftStore.dataDir(ctx))
                    .walkTopDown().filter { it.isFile }.sumOf { it.length() } / (1024 * 1024)
            } catch (_: Throwable) {
                null
            }
        }
    }
    val modelReady = remember(resumeTick, appState) { repo.modelReady() }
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
                val msg = ctx.getString(R.string.settings_retention_save_failed)
                withContext(Dispatchers.Main) {
                    // Roll the chip back: the store still enforces the old value.
                    retention = previous
                    cleanupMsg = msg
                }
            }
        }
    }

    fun chooseWhisperLang(code: String) {
        val previous = whisperLang
        whisperLang = code
        langSaveFailed = false
        scope.launch(Dispatchers.IO) {
            if (!DriftStore.setWhisperLang(ctx, code)) {
                withContext(Dispatchers.Main) {
                    whisperLang = previous
                    langSaveFailed = true
                }
            }
        }
    }

    val p = ActiveSpaltPalette
    val rowShape = RoundedCornerShape((0.85f * EM).dp)

    LazyColumn(
        modifier = Modifier.fillMaxSize().paneBackground(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column {
                BackRow(onBack = onBack)
                Spacer(Modifier.height(4.dp))
                PaneKicker(stringResource(R.string.settings_pane_kicker))
                Spacer(Modifier.height((0.08f * EM).dp))
                Text(
                    stringResource(R.string.settings_title),
                    fontFamily = DriftSans,
                    fontSize = (1.6f * EM).sp,
                    lineHeight = (1.1f * 1.6f * EM).sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                    letterSpacing = (-0.025f * EM).sp,
                    color = p.clock,
                )
                Spacer(Modifier.height((0.26f * EM).dp))
                PaneSub(stringResource(R.string.settings_pane_sub))
            }
        }

        item {
            Column {
                PaneSectionLabel(stringResource(R.string.settings_light))
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.settings_light_question),
                    fontFamily = DriftSans,
                    fontSize = (0.74f * EM).sp,
                    lineHeight = (1.4f * 0.74f * EM).sp,
                    color = p.clock,
                )
                Spacer(Modifier.height((0.46f * EM).dp))
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy((0.34f * EM).dp)) {
                    for (row in SpaltPalettes.chunked(2)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((0.34f * EM).dp)) {
                            for (pal in row) {
                                PaletteCard(
                                    pal = pal,
                                    selected = palette == pal.id,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        palette = pal.id
                                        ActiveSpaltPalette = pal
                                        scope.launch(Dispatchers.IO) { DriftStore.setPalette(ctx, pal.id) }
                                    },
                                )
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        item {
            Column {
                PaneSectionLabel(stringResource(R.string.settings_appearance))
                Spacer(Modifier.height(6.dp))
                val setAmbient: (Boolean) -> Unit = { on ->
                    ambientFx = on
                    scope.launch(Dispatchers.IO) { DriftStore.set(ctx, KEY_AMBIENT_FX, if (on) "1" else "0") }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(p.paneSurface, rowShape)
                        .border(1.dp, p.paneLine2, rowShape)
                        .toggleable(value = ambientFx, role = Role.Switch, onValueChange = setAmbient)
                        .padding(horizontal = (0.62f * EM).dp, vertical = (0.24f * EM).dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.settings_calm_fx),
                            fontFamily = DriftMono,
                            fontSize = (0.62f * EM).sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            color = p.sub,
                        )
                        Text(
                            stringResource(R.string.settings_calm_fx_desc),
                            fontFamily = DriftSans,
                            fontSize = (0.58f * EM).sp,
                            lineHeight = (1.4f * 0.58f * EM).sp,
                            color = p.muted,
                        )
                    }
                    PaneSwitch(ambientFx)
                }
            }
        }

        item {
            Column {
                PaneSectionLabel(stringResource(R.string.privacy_title))
                Spacer(Modifier.height(6.dp))
                PaneNote {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PaneNoteText(stringResource(R.string.settings_privacy_line), Modifier.weight(1f))
                        InfoDot(stringResource(R.string.settings_privacy_info))
                    }
                }
            }
        }

        item {
            Column {
                PaneSectionLabel(stringResource(R.string.health_connect_name))
                Spacer(Modifier.height(6.dp))
                when {
                    !hcAvailable -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.settings_health_unavailable),
                            fontFamily = DriftSans,
                            fontSize = (0.7f * EM).sp,
                            color = p.clock,
                            modifier = Modifier.weight(1f),
                        )
                        InfoDot(stringResource(R.string.settings_health_unavailable_info))
                    }
                    hcGranted -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.settings_health_connected),
                                fontFamily = DriftSans,
                                fontSize = (0.7f * EM).sp,
                                color = p.clock,
                                modifier = Modifier.weight(1f),
                            )
                            InfoDot(stringResource(R.string.settings_health_connected_info))
                        }
                        if (hcMissing.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            PaneNoteText(stringResource(R.string.settings_health_missing, hcMissing.joinToString(", ")))
                        }
                        Spacer(Modifier.height(8.dp))
                        PaneButton(stringResource(R.string.settings_health_change), onRequestHealth)
                    }
                    else -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.settings_health_not_granted),
                                fontFamily = DriftSans,
                                fontSize = (0.7f * EM).sp,
                                color = p.clock,
                                modifier = Modifier.weight(1f),
                            )
                            InfoDot(stringResource(R.string.settings_health_not_granted_info))
                        }
                        Spacer(Modifier.height(8.dp))
                        PaneButton(stringResource(R.string.settings_health_connect), onRequestHealth)
                    }
                }
            }
        }

        item {
            Column {
                PaneSectionLabel(stringResource(R.string.settings_retention))
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.settings_retention_auto_delete),
                    fontFamily = DriftSans,
                    fontSize = (0.7f * EM).sp,
                    color = p.sub,
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy((0.26f * EM).dp)) {
                    for (d in RETENTION_PRESETS) {
                        // The bare number is unreadable for TalkBack; announce it with its unit.
                        PaneChip(
                            "$d",
                            retention == d,
                            Modifier.weight(1f).semantics {
                                contentDescription = ctx.resources.getQuantityString(R.plurals.settings_retention_days, d, d)
                            },
                        ) { chooseRetention(d) }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        pluralStringResource(R.plurals.settings_retention_older, retention, retention),
                        fontFamily = DriftMono,
                        fontSize = (0.5f * EM).sp,
                        lineHeight = (1.4f * 0.5f * EM).sp,
                        color = p.muted,
                        modifier = Modifier.weight(1f),
                    )
                    InfoDot(pluralStringResource(R.plurals.settings_retention_older_info, retention, retention))
                }
                Spacer(Modifier.height(8.dp))
                PaneButton(
                    text = if (cleanupBusy) stringResource(R.string.settings_cleanup_busy) else stringResource(R.string.settings_cleanup_now),
                    onClick = {
                        cleanupBusy = true
                        cleanupMsg = null
                        scope.launch {
                            repo.enforceRetention(retention)
                                .onSuccess { deleted ->
                                    cleanupMsg = if (deleted > 0) ctx.resources.getQuantityString(R.plurals.settings_retention_deleted, deleted, deleted)
                                    else ctx.resources.getQuantityString(R.plurals.settings_cleanup_nothing, retention, retention)
                                }
                                .onFailure { cleanupMsg = ctx.getString(R.string.settings_cleanup_failed, it.message ?: ctx.getString(R.string.common_unknown_error)) }
                            cleanupBusy = false
                        }
                    },
                    enabled = !cleanupBusy && !recording,
                )
                if (recording) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.settings_cleanup_not_recording),
                        fontFamily = DriftMono,
                        fontSize = (0.5f * EM).sp,
                        color = p.muted,
                    )
                }
                if (cleanupMsg != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(cleanupMsg.orEmpty(), fontFamily = DriftMono, fontSize = (0.5f * EM).sp, color = p.muted)
                }
            }
        }

        item {
            Column {
                PaneSectionLabel(stringResource(R.string.settings_language_model))
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(if (modelReady) p.rgb else DriftDanger, size = 8)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (modelReady) stringResource(R.string.settings_model_ready) else stringResource(R.string.settings_model_missing),
                        fontFamily = DriftSans,
                        fontSize = (0.7f * EM).sp,
                        color = p.clock,
                        modifier = Modifier.weight(1f),
                    )
                    InfoDot(stringResource(R.string.settings_model_info))
                }
                Spacer(Modifier.height(10.dp))
                // One row instead of the full list; the picker opens on tap.
                PaneRow(
                    label = stringResource(R.string.settings_transcription_language),
                    value = stringResource(WhisperLanguages.nameRes(whisperLang) ?: R.string.lang_auto),
                    onClick = { showLangPicker = true },
                )
                if (langSaveFailed) {
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.settings_language_save_failed), fontFamily = DriftMono, fontSize = (0.5f * EM).sp, color = DriftDanger)
                }
            }
        }

        if (!batteryOk) {
            item {
                Column {
                    PaneSectionLabel(stringResource(R.string.settings_battery))
                    Spacer(Modifier.height(6.dp))
                    PaneNote {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PaneNoteText(stringResource(R.string.settings_battery_recommend), Modifier.weight(1f))
                            InfoDot(stringResource(R.string.settings_battery_info))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    PaneButton(
                        stringResource(R.string.alarm_battery_allow),
                        onClick = { requestIgnoreBatteryOptimizations(ctx) },
                    )
                }
            }
        }

        item {
            Column {
                PaneSectionLabel(stringResource(R.string.settings_delete_all))
                Spacer(Modifier.height(6.dp))
                PaneNote {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PaneNoteText(stringResource(R.string.settings_delete_all_desc), Modifier.weight(1f))
                        InfoDot(stringResource(R.string.settings_delete_all_info))
                    }
                }
                storageMb?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(
                            R.string.settings_storage_used,
                            it,
                            pluralStringResource(R.plurals.settings_retention_days, retention, retention),
                        ),
                        fontFamily = DriftMono,
                        fontSize = (0.5f * EM).sp,
                        color = p.muted,
                    )
                }
                Spacer(Modifier.height(8.dp))
                PaneButton(
                    text = stringResource(R.string.settings_delete_all),
                    onClick = { showDeleteAll = true },
                    danger = true,
                    enabled = !deleteAllBusy && !recording,
                )
                if (recording) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.settings_delete_not_recording),
                        fontFamily = DriftMono,
                        fontSize = (0.5f * EM).sp,
                        color = p.muted,
                    )
                }
                if (deleteError != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(deleteError.orEmpty(), fontFamily = DriftMono, fontSize = (0.5f * EM).sp, color = DriftDanger)
                }
            }
        }

        item {
            Column {
                PaneSectionLabel(stringResource(R.string.settings_support))
                Spacer(Modifier.height(6.dp))
                val supportOn = donateUrl.isNotBlank()
                val supportInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = { openDonate(ctx, donateUrl) },
                    enabled = supportOn,
                    interactionSource = supportInteraction,
                    modifier = Modifier.fillMaxWidth().pressScale(supportInteraction),
                    shape = rowShape,
                    color = p.paneSurface,
                    border = BorderStroke(1.dp, p.paneLine2),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = (0.62f * EM).dp, vertical = (0.24f * EM).dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Dot(if (supportOn) p.rgb else p.muted, size = 8)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.settings_support_row),
                                fontFamily = DriftMono,
                                fontSize = (0.62f * EM).sp,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                color = p.sub,
                            )
                            Text(
                                stringResource(R.string.settings_support_desc),
                                fontFamily = DriftSans,
                                fontSize = (0.58f * EM).sp,
                                lineHeight = (1.4f * 0.58f * EM).sp,
                                color = p.muted,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (supportOn) "›" else stringResource(R.string.settings_support_soon),
                            modifier = if (supportOn) Modifier.clearAndSetSemantics {} else Modifier,
                            fontFamily = DriftMono,
                            fontSize = (0.55f * EM).sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            color = if (supportOn) p.soft else p.muted,
                        )
                    }
                }
            }
        }

        item {
            PaneNote {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                        fontFamily = DriftMono,
                        fontSize = (0.58f * EM).sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        color = p.sub,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.settings_tagline),
                        fontFamily = DriftMono,
                        fontSize = (0.5f * EM).sp,
                        color = p.muted,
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
                            ActiveSpaltPalette = spaltPalette("mond")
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

    if (showLangPicker) {
        AlertDialog(
            onDismissRequest = { showLangPicker = false },
            containerColor = DriftSurface,
            shape = RoundedCornerShape(20.dp),
            titleContentColor = DriftText,
            textContentColor = DriftTextMuted,
            title = {
                Text(
                    stringResource(R.string.settings_transcription_language),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                // Fade/scale on open; Compose scales it down with the system motion setting.
                val visible = remember { MutableTransitionState(false).apply { targetState = true } }
                AnimatedVisibility(
                    visibleState = visible,
                    enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.96f),
                ) {
                    LazyColumn(Modifier.selectableGroup().heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.7f).dp)) {
                        items(WhisperLanguages.all) { l ->
                            val selected = whisperLang == l.code
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .selectable(
                                        selected = selected,
                                        role = Role.RadioButton,
                                        onClick = {
                                            chooseWhisperLang(l.code)
                                            showLangPicker = false
                                        },
                                    )
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(l.nameRes),
                                    modifier = Modifier.weight(1f),
                                    fontFamily = DriftSans,
                                    fontSize = 14.sp,
                                    color = if (selected) DriftText else DriftTextMuted,
                                )
                                if (selected) {
                                    Text(
                                        "✓",
                                        modifier = Modifier.clearAndSetSemantics {},
                                        fontFamily = DriftSans,
                                        fontSize = 14.sp,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                        color = DriftAccent,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                DriftTextButton(stringResource(R.string.common_cancel), { showLangPicker = false })
            },
        )
    }
}

/** Opens the donation page; a blank link or a device without a browser is a no-op instead of a crash. */
private fun openDonate(context: Context, url: String) {
    if (url.isBlank() || !url.startsWith("https://", ignoreCase = true)) return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        // shortcut: no browser installed means the tap does nothing, add a message if users report it
    }
}

/** .pal aus dem Spaltglut-Picker: Farbstrich, Mono-Name, Häkchen-Punkt bei Auswahl. */
@Composable
private fun PaletteCard(
    pal: SpaltPalette,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = ActiveSpaltPalette
    val shape = RoundedCornerShape((0.82f * EM).dp)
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
        shape = shape,
        color = if (selected) pal.rgb.copy(alpha = 0.1f) else p.paneSurface,
        border = BorderStroke(
            1.dp,
            when {
                focused -> p.soft
                selected -> pal.rgb
                else -> p.paneLine2
            },
        ),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = (0.6f * EM).dp, vertical = (0.34f * EM).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width((0.32f * EM).dp)
                    .height((1.55f * EM).dp)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.18f to pal.rgb,
                            0.5f to pal.hot,
                            0.82f to pal.rgb,
                            1f to Color.Transparent,
                        ),
                        RoundedCornerShape(percent = 50),
                    )
            )
            Spacer(Modifier.width((0.5f * EM).dp))
            Text(
                stringResource(paletteNameRes(pal.id)).uppercase(),
                fontFamily = DriftMono,
                fontSize = (0.58f * EM).sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                letterSpacing = (0.08f * EM * 0.58f).sp,
                color = if (selected) pal.soft else p.sub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                Text(
                    "✓",
                    modifier = Modifier.clearAndSetSemantics {},
                    fontFamily = DriftMono,
                    fontSize = (0.72f * EM).sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    color = pal.rgb,
                )
            }
        }
    }
}
