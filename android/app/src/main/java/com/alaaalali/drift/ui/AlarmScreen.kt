package com.alaaalali.drift.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.alaaalali.drift.R
import com.alaaalali.drift.alarm.AlarmScheduler
import com.alaaalali.drift.data.Alarm
import com.alaaalali.drift.data.AlarmDays
import com.alaaalali.drift.data.AlarmEdit
import com.alaaalali.drift.data.Alarms
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.health.HealthReader
import com.alaaalali.drift.ui.theme.ActiveSpaltPalette
import com.alaaalali.drift.ui.theme.DriftDanger
import com.alaaalali.drift.ui.theme.DriftMono
import com.alaaalali.drift.ui.theme.DriftSans
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val EM = 16f

@Composable
fun AlarmScreen(
    onBack: () -> Unit,
    onRequestHealth: () -> Unit,
    healthRefreshKey: Int,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    // No notification permission means no fallback surface if the alarm activity
    // cannot start – the alarm could stay silent, so ask while the user is here.
    val notifPerm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null
    var notifAsked by remember { mutableStateOf(false) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun ensureNotifPermission() {
        val p = notifPerm ?: return
        if (notifAsked || ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED) return
        notifAsked = true
        try {
            notifLauncher.launch(p)
        } catch (_: Throwable) {
            // The screen may already be gone when a queued save finishes.
        }
    }

    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    var alarms by remember { mutableStateOf<List<Alarm>>(emptyList()) }
    var loadFailed by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var saveGeneration by remember { mutableIntStateOf(0) }
    LaunchedEffect(resumeTick) {
        val startedAt = saveGeneration
        val fromStore = withContext(Dispatchers.IO) { DriftStore.alarms(ctx) }
        // A save that ran meanwhile is newer than this read: never overwrite it.
        if (!Alarms.isLoadFresh(startedAt, saveGeneration)) return@LaunchedEffect
        loadFailed = fromStore == null
        // Keep the last known list on a failed read instead of showing "none".
        if (fromStore != null) alarms = fromStore
        loaded = true
        if (alarms.any { it.enabled }) ensureNotifPermission()
    }
    var lastRings by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    LaunchedEffect(resumeTick, alarms) {
        // Ring markers also come from SQLite: preload them off the main thread.
        lastRings = withContext(Dispatchers.IO) {
            alarms.associate { it.id to AlarmScheduler.lastRingOf(ctx, it.id) }
        }
    }
    var draft by remember { mutableStateOf<Alarm?>(null) }
    var draftOriginal by remember { mutableStateOf<Alarm?>(null) }
    var pendingDelete by remember { mutableStateOf<Alarm?>(null) }
    var showDiscard by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val draftDirty = draft != null && draft != draftOriginal

    // Only prompt to discard when the user actually changed something.
    val leaveWithDraftCheck: () -> Unit = {
        when {
            draftDirty -> showDiscard = true
            draft != null -> { draft = null; draftOriginal = null }
            else -> onBack()
        }
    }
    BackHandler(enabled = draft != null) { leaveWithDraftCheck() }

    LaunchedEffect(draft?.id) {
        if (draft != null) listState.animateScrollToItem(2)
    }

    suspend fun apply(next: List<Alarm>): Boolean {
        // Saving an edit built on an unread list would erase the stored alarms.
        if (!loaded || loadFailed) return false
        // A write can wait up to the 5 s busy timeout while :whisper holds the lock.
        val saved = withContext(Dispatchers.IO) { DriftStore.saveAlarms(ctx, next) }
        if (!saved) {
            // Never show an alarm that was not stored (or one that stays stored while off).
            saveError = ctx.getString(R.string.alarm_save_failed)
            return false
        }
        saveError = null
        alarms = next
        saveGeneration++
        if (next.any { it.enabled }) ensureNotifPermission()
        // App-level scope: leaving the screen mid re-arm must not leave every alarm cancelled.
        AlarmScheduler.scheduleNextAsync(ctx)
        return true
    }

    val saveMutex = remember { Mutex() }
    fun queueEdit(edit: AlarmEdit, afterSave: () -> Unit = {}) {
        // A snooze belongs to the old setting: disabling or editing drops it.
        val snoozeId = when (edit) {
            is AlarmEdit.Toggle -> edit.id.takeIf { !edit.enabled }
            is AlarmEdit.Upsert -> edit.alarm.id
            is AlarmEdit.Delete -> null // cancelAlarm() in afterSave drops it
        }
        scope.launch {
            // Serialised and applied to the list as it is now, not as it was composed:
            // a second tap must build on the first save instead of overwriting it.
            saveMutex.withLock {
                // Not cancellable: leaving the screen mid-save must not leave the new
                // list stored but the alarms unarmed.
                withContext(NonCancellable) {
                    if (apply(Alarms.applyEdit(alarms, edit))) {
                        if (snoozeId != null) AlarmScheduler.cancelSnooze(ctx, snoozeId)
                        afterSave()
                    }
                }
            }
        }
    }

    val hcAvailable = remember(resumeTick) { HealthReader.available(ctx) }
    // Health-Connect-IPC darf nie den Main-Thread blockieren (ANR), darum auf IO.
    var smartCapable by remember(resumeTick, healthRefreshKey) { mutableStateOf(false) }
    LaunchedEffect(resumeTick, healthRefreshKey) {
        smartCapable = withContext(Dispatchers.IO) { AlarmScheduler.smartCapable(ctx) }
    }
    val exactOk = remember(resumeTick) {
        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (Build.VERSION.SDK_INT >= 31) am.canScheduleExactAlarms() else true
        } catch (_: Throwable) {
            true
        }
    }
    val batteryOk = remember(resumeTick) {
        try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(ctx.packageName)
        } catch (_: Throwable) {
            true
        }
    }
    val fullScreenOk = remember(resumeTick) {
        try {
            // Android 14+: separate from POST_NOTIFICATIONS; without it the alarm
            // can only be a silent notification when the activity cannot start.
            if (Build.VERSION.SDK_INT >= 34) {
                (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).canUseFullScreenIntent()
            } else true
        } catch (_: Throwable) {
            true
        }
    }

    val p = ActiveSpaltPalette
    val capable = smartCapable
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMs = System.currentTimeMillis()
        }
    }
    val next = alarms.filter { a ->
        if (!a.enabled) return@filter false
        val w = Alarms.nextWindow(a, nowMs)
        !(a.days == AlarmDays.ONCE && (lastRings[a.id] ?: 0L) >= w.startMs)
    }.map { a ->
        var w = Alarms.nextWindow(a, nowMs)
        // Same rule as the scheduler: a window that already rang is done.
        if ((lastRings[a.id] ?: 0L) >= w.startMs) w = Alarms.nextWindow(a, nowMs, skipCurrent = true)
        Triple(a, w, if (a.smart && capable) w.startMs else w.latestMs)
    }.minByOrNull { it.third }

    val activeCount = alarms.count { it.enabled }
    val pausedCount = alarms.size - activeCount
    val alarmSub = when {
        alarms.isEmpty() -> stringResource(R.string.alarm_pane_sub_empty)
        activeCount == 0 -> stringResource(R.string.alarm_pane_sub_none)
        pausedCount > 0 -> stringResource(R.string.alarm_pane_sub_paused, activeCount, pausedCount)
        else -> stringResource(R.string.alarm_pane_sub, activeCount)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().paneBackground(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column {
                BackRow(onBack = leaveWithDraftCheck)
                Spacer(Modifier.height(4.dp))
                PaneKicker(stringResource(R.string.alarm_title))
                Spacer(Modifier.height((0.08f * EM).dp))
                PaneHero(
                    big = next?.let { fmtMinuteOfDay(it.first.startMinute) } ?: "—",
                    unit = if (next != null) stringResource(R.string.alarm_pane_next) else stringResource(R.string.home_no_alarm),
                )
                Spacer(Modifier.height((0.26f * EM).dp))
                PaneSub(alarmSub)
            }
        }

        item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy((0.42f * EM).dp)) {
                if (loadFailed) {
                    PaneNote(stringResource(R.string.alarm_load_failed))
                } else if (!loaded) {
                    PaneNote(stringResource(R.string.alarm_loading))
                } else if (alarms.isEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = (0.9f * EM).dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            stringResource(R.string.alarm_empty),
                            fontFamily = DriftSans,
                            fontSize = (0.7f * EM).sp,
                            lineHeight = (1.5f * 0.7f * EM).sp,
                            color = p.muted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                if (saveError != null) {
                    Text(
                        saveError.orEmpty(),
                        fontFamily = DriftSans,
                        fontSize = (0.7f * EM).sp,
                        color = DriftDanger,
                    )
                }
                alarms.forEach { a ->
                    AlarmRow(
                        alarm = a,
                        onToggle = { on -> queueEdit(AlarmEdit.Toggle(a.id, on)) },
                        onEdit = { draftOriginal = a; draft = a },
                        onDelete = { pendingDelete = a },
                    )
                }
                if (loaded && !loadFailed) {
                    Spacer(Modifier.height((0.1f * EM).dp))
                    PaneAddButton(stringResource(R.string.alarm_new), onClick = {
                        draftOriginal = null
                        draft = Alarm(id = UUID.randomUUID().toString(), startMinute = 390, windowMinutes = 20)
                    })
                }
            }
        }

        item {
            val editing = draft
            if (editing != null) {
                Column {
                    PaneKicker(
                        stringResource(
                            if (alarms.any { it.id == editing.id }) R.string.alarm_edit_section else R.string.alarm_new_section
                        )
                    )
                    Spacer(Modifier.height((0.18f * EM).dp))
                    PaneSub(stringResource(R.string.alarm_edit_sub))
                    Spacer(Modifier.height((0.6f * EM).dp))
                    AlarmEditor(
                        draft = editing,
                        onChange = { draft = it },
                        onSave = {
                            // Keep the editor open (and the input) when the save failed.
                            queueEdit(AlarmEdit.Upsert(editing)) { draft = null; draftOriginal = null }
                        },
                        onCancel = { draft = null; draftOriginal = null },
                    )
                }
            }
        }

        item {
            Column {
                PaneSectionLabel(stringResource(R.string.alarm_smart_section))
                Spacer(Modifier.height(6.dp))
                val (stateLine, stateInfo) = when {
                    !hcAvailable -> stringResource(R.string.alarm_hc_unavailable) to
                        stringResource(R.string.alarm_hc_unavailable_info)
                    !smartCapable -> stringResource(R.string.alarm_hc_no_access) to
                        stringResource(R.string.alarm_hc_no_access_info)
                    else -> stringResource(R.string.alarm_hc_connected) to
                        stringResource(R.string.alarm_hc_connected_info)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stateLine,
                        fontFamily = DriftSans,
                        fontSize = (0.7f * EM).sp,
                        lineHeight = (1.45f * 0.7f * EM).sp,
                        color = p.sub,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    InfoDot(stringResource(R.string.alarm_smart_info, stateInfo))
                }
                if (hcAvailable && !smartCapable) {
                    Spacer(Modifier.height(8.dp))
                    PaneButton(stringResource(R.string.health_connect), onRequestHealth)
                }
            }
        }

        item {
            Column {
                PaneSectionLabel(stringResource(R.string.alarm_next_section))
                Spacer(Modifier.height(6.dp))
                val n = next
                if (n == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.alarm_none_active),
                            fontFamily = DriftSans,
                            fontSize = (0.8f * EM).sp,
                            color = p.clock,
                            modifier = Modifier.weight(1f),
                        )
                        InfoDot(stringResource(R.string.alarm_none_info))
                    }
                } else {
                    Text(
                        if (n.third <= nowMs) stringResource(R.string.alarm_checking) else stringResource(R.string.alarm_next_at, fmtDateTime(n.third)),
                        fontFamily = DriftSans,
                        fontSize = (0.8f * EM).sp,
                        color = p.clock,
                    )
                    Spacer(Modifier.height(4.dp))
                    val nextTime = fmtMinuteOfDay(n.first.startMinute)
                    val nextDays = daysLabel(n.first.days)
                    val nextLatest = fmtMinuteOfDay(n.first.latestMinute)
                    Text(
                        when {
                            n.first.smart && capable -> stringResource(R.string.alarm_next_smart_detail, nextTime, nextDays, n.first.windowMinutes, nextLatest)
                            n.first.smart -> stringResource(R.string.alarm_next_fallback_detail, nextTime, nextDays, n.first.windowMinutes, nextLatest)
                            else -> stringResource(R.string.alarm_next_latest_detail, nextTime, nextDays, n.first.windowMinutes, nextLatest)
                        },
                        fontFamily = DriftSans,
                        fontSize = (0.64f * EM).sp,
                        lineHeight = (1.5f * 0.64f * EM).sp,
                        color = p.muted,
                    )
                }
            }
        }

        if (!exactOk) {
            item {
                Column {
                    PaneSectionLabel(stringResource(R.string.alarm_exact_section))
                    Spacer(Modifier.height(6.dp))
                    PaneNote {
                        Row {
                            PaneNoteText(stringResource(R.string.alarm_exact_denied), Modifier.weight(1f))
                            InfoDot(stringResource(R.string.alarm_exact_info))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    PaneButton(
                        stringResource(R.string.alarm_exact_allow),
                        onClick = {
                            if (Build.VERSION.SDK_INT >= 31) {
                                try {
                                    ctx.startActivity(
                                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                } catch (_: Throwable) {
                                }
                            }
                        },
                    )
                }
            }
        }

        if (!fullScreenOk) {
            item {
                Column {
                    PaneSectionLabel(stringResource(R.string.alarm_fullscreen_section))
                    Spacer(Modifier.height(6.dp))
                    PaneNote {
                        Row {
                            PaneNoteText(stringResource(R.string.alarm_fullscreen_denied), Modifier.weight(1f))
                            InfoDot(stringResource(R.string.alarm_fullscreen_info))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    PaneButton(
                        stringResource(R.string.alarm_fullscreen_allow),
                        onClick = {
                            if (Build.VERSION.SDK_INT >= 34) {
                                try {
                                    ctx.startActivity(
                                        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${ctx.packageName}"))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                } catch (_: Throwable) {
                                }
                            }
                        },
                    )
                }
            }
        }

        if (!batteryOk) {
            item {
                Column {
                    PaneSectionLabel(stringResource(R.string.alarm_battery_section))
                    Spacer(Modifier.height(6.dp))
                    PaneNote {
                        Row {
                            PaneNoteText(stringResource(R.string.alarm_battery_active), Modifier.weight(1f))
                            InfoDot(stringResource(R.string.alarm_battery_info))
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
                PaneSectionLabel(stringResource(R.string.alarm_sound_section))
                Spacer(Modifier.height(6.dp))
                PaneNote {
                    Row {
                        PaneNoteText(stringResource(R.string.alarm_sound_line), Modifier.weight(1f))
                        InfoDot(stringResource(R.string.alarm_sound_info))
                    }
                }
            }
        }
    }

    val toDelete = pendingDelete
    if (toDelete != null) {
        ConfirmDialog(
            title = stringResource(R.string.alarm_delete_title),
            text = stringResource(R.string.alarm_delete_text, fmtMinuteOfDay(toDelete.startMinute), daysLabel(toDelete.days)),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                // Only cancel after the save succeeded: a failed save keeps the alarm
                // in the store, and it must keep ringing.
                queueEdit(AlarmEdit.Delete(toDelete.id)) {
                    AlarmScheduler.cancelAlarm(ctx, toDelete.id)
                }
                if (draft?.id == toDelete.id) { draft = null; draftOriginal = null }
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }

    if (showDiscard) {
        ConfirmDialog(
            title = stringResource(R.string.alarm_discard_title),
            text = stringResource(R.string.alarm_discard_text),
            confirmLabel = stringResource(R.string.alarm_discard_confirm),
            onConfirm = {
                showDiscard = false
                draft = null
                draftOriginal = null
                onBack()
            },
            onDismiss = { showDiscard = false },
        )
    }
}

@Composable
private fun AlarmRow(
    alarm: Alarm,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = ActiveSpaltPalette
    val shape = RoundedCornerShape((1f * EM).dp)
    val rowAlpha by animateFloatAsState(if (alarm.enabled) 1f else 0.46f, tween(180), label = "alRow")
    Column(
        Modifier
            .fillMaxWidth()
            .alpha(rowAlpha)
            .background(p.paneSurface, shape)
            .border(1.dp, p.paneLine2, shape)
            .padding(start = (0.8f * EM).dp, end = (0.65f * EM).dp, top = (0.5f * EM).dp, bottom = (0.2f * EM).dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier
                    .weight(1f)
                    .clickable(role = Role.Button, onClick = onEdit)
            ) {
                Text(
                    fmtMinuteOfDay(alarm.startMinute),
                    style = TextStyle(shadow = Shadow(p.rgb.copy(alpha = 0.35f), Offset.Zero, 0.35f * EM)),
                    fontFamily = DriftSans,
                    fontSize = (1.72f * EM).sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = (-0.02f * EM).sp,
                    color = p.clock,
                    maxLines = 1,
                )
                Text(
                    stringResource(
                        R.string.alarm_row_meta,
                        daysLabel(alarm.days),
                        alarm.windowMinutes,
                        if (alarm.smart) stringResource(R.string.alarm_smart) else stringResource(R.string.alarm_latest_time),
                    ).uppercase(),
                    modifier = Modifier.padding(top = (0.18f * EM).dp),
                    fontFamily = DriftMono,
                    fontSize = (0.56f * EM).sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = (0.08f * EM * 0.56f).sp,
                    color = p.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width((0.55f * EM).dp))
            PaneSwitch(
                alarm.enabled,
                onCheckedChange = onToggle,
                description = stringResource(R.string.alarm_row_switch, fmtMinuteOfDay(alarm.startMinute)),
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PaneTextAction(stringResource(R.string.common_edit), p.soft, onEdit)
            PaneTextAction(stringResource(R.string.common_delete), DriftDanger, onDelete)
        }
    }
}

@Composable
private fun AlarmEditor(
    draft: Alarm,
    onChange: (Alarm) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    val p = ActiveSpaltPalette
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        PaneStepButton(GlyphKind.Minus, stringResource(R.string.common_decrease)) {
            onChange(draft.copy(startMinute = (draft.startMinute - 5 + 1440) % 1440))
        }
        Text(
            fmtMinuteOfDay(draft.startMinute),
            modifier = Modifier
                .weight(1f)
                .clickable(role = Role.Button) {
                    TimePickerDialog(
                        ctx,
                        { _, hour, minute -> onChange(draft.copy(startMinute = hour * 60 + minute)) },
                        draft.startMinute / 60,
                        draft.startMinute % 60,
                        true,
                    ).show()
                }
                .padding(vertical = 8.dp),
            fontFamily = DriftSans,
            fontSize = (2.85f * EM).sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = (-0.03f * EM).sp,
            color = p.clock,
            textAlign = TextAlign.Center,
        )
        PaneStepButton(GlyphKind.Plus, stringResource(R.string.common_increase)) {
            onChange(draft.copy(startMinute = (draft.startMinute + 5) % 1440))
        }
    }
    Spacer(Modifier.height((0.7f * EM).dp))
    Text(
        stringResource(R.string.alarm_editor_days),
        fontFamily = DriftMono,
        fontSize = (0.5f * EM).sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = (0.14f * EM * 0.5f).sp,
        color = p.muted,
    )
    Spacer(Modifier.height((0.4f * EM).dp))
    // One radio group across both rows: TalkBack announces "2 of 4", not "1 of 2" twice.
    Column(Modifier.selectableGroup()) {
        Row(horizontalArrangement = Arrangement.spacedBy((0.26f * EM).dp)) {
            PaneChip(stringResource(R.string.alarm_days_weekdays), draft.days == AlarmDays.WEEKDAYS, Modifier.weight(1f)) { onChange(draft.copy(days = AlarmDays.WEEKDAYS)) }
            PaneChip(stringResource(R.string.alarm_days_weekend), draft.days == AlarmDays.WEEKEND, Modifier.weight(1f)) { onChange(draft.copy(days = AlarmDays.WEEKEND)) }
        }
        Spacer(Modifier.height((0.26f * EM).dp))
        Row(horizontalArrangement = Arrangement.spacedBy((0.26f * EM).dp)) {
            PaneChip(stringResource(R.string.alarm_days_daily), draft.days == AlarmDays.DAILY, Modifier.weight(1f)) { onChange(draft.copy(days = AlarmDays.DAILY)) }
            PaneChip(stringResource(R.string.alarm_days_once), draft.days == AlarmDays.ONCE, Modifier.weight(1f)) { onChange(draft.copy(days = AlarmDays.ONCE)) }
        }
    }
    Spacer(Modifier.height((0.7f * EM).dp))
    val wi = Alarms.WINDOWS.indexOf(draft.windowMinutes).coerceAtLeast(0)
    PaneRow(
        label = stringResource(R.string.alarm_editor_window),
        value = stringResource(R.string.alarm_editor_window_value, draft.windowMinutes),
        onClick = { onChange(draft.copy(windowMinutes = Alarms.WINDOWS[(wi + 1) % Alarms.WINDOWS.size])) },
    )
    Spacer(Modifier.height((0.38f * EM).dp))
    val tones = listOf(
        "alarm" to stringResource(R.string.alarm_tone_alarm),
        "bell" to stringResource(R.string.alarm_tone_bell),
        "chime" to stringResource(R.string.alarm_tone_chime),
    )
    val ti = tones.indexOfFirst { it.first == draft.tone }.coerceAtLeast(0)
    PaneRow(
        label = stringResource(R.string.alarm_editor_tone),
        value = tones[ti].second,
        onClick = { onChange(draft.copy(tone = tones[(ti + 1) % tones.size].first)) },
    )
    Spacer(Modifier.height((0.7f * EM).dp))
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(
                value = draft.smart,
                role = Role.Switch,
                onValueChange = { onChange(draft.copy(smart = it)) },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.alarm_editor_smart_title),
                fontFamily = DriftSans,
                fontSize = (0.72f * EM).sp,
                fontWeight = FontWeight.SemiBold,
                color = p.sub,
            )
            Text(
                stringResource(R.string.alarm_editor_smart_desc),
                fontFamily = DriftSans,
                fontSize = (0.6f * EM).sp,
                lineHeight = (1.45f * 0.6f * EM).sp,
                color = p.muted,
            )
        }
        PaneSwitch(draft.smart)
    }
    Spacer(Modifier.height((0.9f * EM).dp))
    PaneButton(stringResource(R.string.common_save), onSave)
    Spacer(Modifier.height(8.dp))
    PaneButton(stringResource(R.string.common_cancel), onCancel, dot = false, ghost = true)
}

@Composable
private fun daysLabel(days: AlarmDays): String = when (days) {
    AlarmDays.WEEKDAYS -> stringResource(R.string.alarm_days_weekdays)
    AlarmDays.WEEKEND -> stringResource(R.string.alarm_days_weekend)
    AlarmDays.DAILY -> stringResource(R.string.alarm_days_daily)
    AlarmDays.ONCE -> stringResource(R.string.alarm_days_once)
}

/**
 * The request dialog is the only reliable path for exact alarms in Doze; DRIFT
 * is sideloaded, so the Play policy note on this action does not apply.
 */
@SuppressLint("BatteryLife")
internal fun requestIgnoreBatteryOptimizations(ctx: Context) {
    try {
        ctx.startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Throwable) {
    }
}
