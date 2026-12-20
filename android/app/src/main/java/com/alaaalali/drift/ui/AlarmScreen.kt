package com.alaaalali.drift.ui

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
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
import com.alaaalali.drift.ui.theme.DriftAccent
import com.alaaalali.drift.ui.theme.DriftAccentDim
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftDanger
import com.alaaalali.drift.ui.theme.DriftMono
import com.alaaalali.drift.ui.theme.DriftSurface2
import com.alaaalali.drift.ui.theme.DriftText
import com.alaaalali.drift.ui.theme.DriftTextMuted
import com.alaaalali.drift.ui.theme.MonoLabel
import com.alaaalali.drift.ui.theme.MonoMicro
import java.util.UUID
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
    var pendingDelete by remember { mutableStateOf<Alarm?>(null) }
    var saveError by remember { mutableStateOf<String?>(null) }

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

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(DriftBg),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column {
                BackRow(onBack = onBack)
                Spacer(Modifier.height(4.dp))
                DriftScreenTitle(stringResource(R.string.alarm_title), stringResource(R.string.alarm_subtitle))
            }
        }

        item {
            SectionCard(title = stringResource(R.string.alarm_your_alarms)) {
                val list = alarms
                if (loadFailed) {
                    Text(
                        stringResource(R.string.alarm_load_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                    )
                    Spacer(Modifier.height(12.dp))
                } else if (!loaded) {
                    Text(
                        stringResource(R.string.alarm_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                    )
                    Spacer(Modifier.height(12.dp))
                } else if (list.isEmpty()) {
                    Text(
                        stringResource(R.string.alarm_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                if (saveError != null) {
                    Text(
                        saveError.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftDanger,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                list.forEachIndexed { i, a ->
                    if (i > 0) {
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(DriftAccent.copy(alpha = 0.18f)))
                        Spacer(Modifier.height(8.dp))
                    }
                    AlarmRow(
                        alarm = a,
                        onToggle = { on -> queueEdit(AlarmEdit.Toggle(a.id, on)) },
                        onEdit = { draft = a },
                        onDelete = { pendingDelete = a },
                    )
                }
                Spacer(Modifier.height(12.dp))
                if (loaded && !loadFailed) {
                    DriftPrimaryButton(stringResource(R.string.alarm_new), onClick = {
                        draft = Alarm(id = UUID.randomUUID().toString(), startMinute = 390, windowMinutes = 20)
                    })
                }
            }
        }

        item {
            val editing = draft
            if (editing != null) {
                SectionCard(title = if (alarms.any { it.id == editing.id }) stringResource(R.string.alarm_edit_section) else stringResource(R.string.alarm_new_section)) {
                    AlarmEditor(
                        draft = editing,
                        onChange = { draft = it },
                        onSave = {
                            // Keep the editor open (and the input) when the save failed.
                            queueEdit(AlarmEdit.Upsert(editing)) { draft = null }
                        },
                        onCancel = { draft = null },
                    )
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.alarm_smart_section)) {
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
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    InfoDot(stringResource(R.string.alarm_smart_info, stateInfo))
                }
                if (hcAvailable && !smartCapable) {
                    Spacer(Modifier.height(8.dp))
                    DriftSecondaryButton(stringResource(R.string.health_connect), onRequestHealth)
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.alarm_next_section)) {
                val enabled = alarms.filter { it.enabled }
                val now = System.currentTimeMillis()
                if (enabled.isEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.alarm_none_active),
                            style = MaterialTheme.typography.titleLarge,
                            color = DriftText,
                            modifier = Modifier.weight(1f),
                        )
                        InfoDot(stringResource(R.string.alarm_none_info))
                    }
                } else {
                    val capable = smartCapable
                    val next = enabled.map { a ->
                        var w = Alarms.nextWindow(a, now)
                        // Same rule as the scheduler: a window that already rang is done.
                        if ((lastRings[a.id] ?: 0L) >= w.startMs) w = Alarms.nextWindow(a, now, skipCurrent = true)
                        Triple(a, w, if (a.smart && capable) w.startMs else w.latestMs)
                    }.minByOrNull { it.third }!!
                    Text(
                        if (next.third <= now) stringResource(R.string.alarm_checking) else stringResource(R.string.alarm_next_at, fmtDateTime(next.third)),
                        style = MaterialTheme.typography.titleLarge,
                        color = DriftText,
                    )
                    Spacer(Modifier.height(6.dp))
                    val nextTime = fmtMinuteOfDay(next.first.startMinute)
                    val nextDays = daysLabel(next.first.days)
                    val nextLatest = fmtMinuteOfDay(next.first.latestMinute)
                    Text(
                        when {
                            next.first.smart && capable -> stringResource(R.string.alarm_next_smart_detail, nextTime, nextDays, next.first.windowMinutes, nextLatest)
                            next.first.smart -> stringResource(R.string.alarm_next_fallback_detail, nextTime, nextDays, next.first.windowMinutes, nextLatest)
                            else -> stringResource(R.string.alarm_next_latest_detail, nextTime, nextDays, next.first.windowMinutes, nextLatest)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                    )
                }
            }
        }

        if (!exactOk) {
            item {
                SectionCard(title = stringResource(R.string.alarm_exact_section)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.alarm_exact_denied),
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                            modifier = Modifier.weight(1f),
                        )
                        InfoDot(stringResource(R.string.alarm_exact_info))
                    }
                    Spacer(Modifier.height(10.dp))
                    DriftSecondaryButton(
                        stringResource(R.string.alarm_exact_allow),
                        onClick = {
                            try {
                                ctx.startActivity(
                                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            } catch (_: Throwable) {
                            }
                        },
                    )
                }
            }
        }

        if (!fullScreenOk) {
            item {
                SectionCard(title = stringResource(R.string.alarm_fullscreen_section)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.alarm_fullscreen_denied),
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                            modifier = Modifier.weight(1f),
                        )
                        InfoDot(stringResource(R.string.alarm_fullscreen_info))
                    }
                    Spacer(Modifier.height(10.dp))
                    DriftSecondaryButton(
                        stringResource(R.string.alarm_fullscreen_allow),
                        onClick = {
                            try {
                                ctx.startActivity(
                                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${ctx.packageName}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            } catch (_: Throwable) {
                            }
                        },
                    )
                }
            }
        }

        if (!batteryOk) {
            item {
                SectionCard(title = stringResource(R.string.alarm_battery_section)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.alarm_battery_active),
                            style = MaterialTheme.typography.bodyMedium,
                            color = DriftTextMuted,
                            modifier = Modifier.weight(1f),
                        )
                        InfoDot(stringResource(R.string.alarm_battery_info))
                    }
                    Spacer(Modifier.height(10.dp))
                    DriftSecondaryButton(
                        stringResource(R.string.alarm_battery_allow),
                        onClick = {
                            try {
                                ctx.startActivity(
                                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            } catch (_: Throwable) {
                            }
                        },
                    )
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.alarm_sound_section)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.alarm_sound_line),
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriftTextMuted,
                        modifier = Modifier.weight(1f),
                    )
                    InfoDot(stringResource(R.string.alarm_sound_info))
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
                if (draft?.id == toDelete.id) draft = null
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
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
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    fmtMinuteOfDay(alarm.startMinute),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = DriftMono,
                        letterSpacing = (-0.02f).em,
                    ),
                    color = if (alarm.enabled) DriftText else DriftTextMuted,
                )
                Text(
                    stringResource(
                        R.string.alarm_row_meta,
                        daysLabel(alarm.days),
                        alarm.windowMinutes,
                        if (alarm.smart) stringResource(R.string.alarm_smart) else stringResource(R.string.alarm_latest_time),
                    ).uppercase(),
                    style = MonoMicro,
                    color = DriftTextMuted,
                )
            }
            Switch(
                checked = alarm.enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = DriftBg,
                    checkedTrackColor = DriftAccent,
                    uncheckedThumbColor = DriftTextMuted,
                    uncheckedTrackColor = DriftSurface2,
                ),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onEdit, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(stringResource(R.string.common_edit), style = MonoLabel, color = DriftAccent)
            }
            TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(stringResource(R.string.common_delete_upper), style = MonoLabel, color = DriftDanger)
            }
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
    StepperRow(
        label = stringResource(R.string.alarm_editor_time),
        value = fmtMinuteOfDay(draft.startMinute),
        onMinus = { onChange(draft.copy(startMinute = (draft.startMinute - 5 + 1440) % 1440)) },
        onPlus = { onChange(draft.copy(startMinute = (draft.startMinute + 5) % 1440)) },
    )
    val wi = Alarms.WINDOWS.indexOf(draft.windowMinutes).coerceAtLeast(0)
    StepperRow(
        label = stringResource(R.string.alarm_editor_window),
        value = stringResource(R.string.alarm_editor_window_value, draft.windowMinutes),
        onMinus = { onChange(draft.copy(windowMinutes = Alarms.WINDOWS[(wi - 1).coerceAtLeast(0)])) },
        onPlus = { onChange(draft.copy(windowMinutes = Alarms.WINDOWS[(wi + 1).coerceAtMost(Alarms.WINDOWS.lastIndex)])) },
        minusEnabled = wi > 0,
        plusEnabled = wi < Alarms.WINDOWS.lastIndex,
    )
    val tones = listOf(
        "alarm" to stringResource(R.string.alarm_tone_alarm),
        "bell" to stringResource(R.string.alarm_tone_bell),
        "chime" to stringResource(R.string.alarm_tone_chime),
    )
    val ti = tones.indexOfFirst { it.first == draft.tone }.coerceAtLeast(0)
    StepperRow(
        label = stringResource(R.string.alarm_editor_tone),
        value = tones[ti].second,
        onMinus = { onChange(draft.copy(tone = tones[(ti - 1 + tones.size) % tones.size].first)) },
        onPlus = { onChange(draft.copy(tone = tones[(ti + 1) % tones.size].first)) },
    )
    Spacer(Modifier.height(10.dp))
    Text(stringResource(R.string.alarm_editor_days), style = MonoMicro, color = DriftTextMuted)
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DayChip(stringResource(R.string.alarm_days_weekdays), draft.days == AlarmDays.WEEKDAYS) { onChange(draft.copy(days = AlarmDays.WEEKDAYS)) }
        DayChip(stringResource(R.string.alarm_days_weekend), draft.days == AlarmDays.WEEKEND) { onChange(draft.copy(days = AlarmDays.WEEKEND)) }
    }
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DayChip(stringResource(R.string.alarm_days_daily), draft.days == AlarmDays.DAILY) { onChange(draft.copy(days = AlarmDays.DAILY)) }
        DayChip(stringResource(R.string.alarm_days_once), draft.days == AlarmDays.ONCE) { onChange(draft.copy(days = AlarmDays.ONCE)) }
    }
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.alarm_editor_smart_title), style = MaterialTheme.typography.titleLarge, color = DriftText)
            Text(
                stringResource(R.string.alarm_editor_smart_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = DriftTextMuted,
            )
        }
        Switch(
            checked = draft.smart,
            onCheckedChange = { onChange(draft.copy(smart = it)) },
            colors = SwitchDefaults.colors(
                checkedThumbColor = DriftBg,
                checkedTrackColor = DriftAccent,
                uncheckedThumbColor = DriftTextMuted,
                uncheckedTrackColor = DriftSurface2,
            ),
        )
    }
    Spacer(Modifier.height(14.dp))
    DriftPrimaryButton(stringResource(R.string.common_save), onSave)
    Spacer(Modifier.height(8.dp))
    DriftSecondaryButton(stringResource(R.string.common_cancel), onCancel)
}

@Composable
private fun DayChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(50),
        color = if (selected) DriftAccent else DriftSurface2,
        border = if (selected) null else BorderStroke(1.dp, if (focused) DriftAccent else DriftAccentDim),
        modifier = Modifier.heightIn(min = 48.dp).pressScale(interaction),
    ) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                style = MonoLabel,
                color = if (selected) DriftBg else DriftText,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun daysLabel(days: AlarmDays): String = when (days) {
    AlarmDays.WEEKDAYS -> stringResource(R.string.alarm_days_weekdays)
    AlarmDays.WEEKEND -> stringResource(R.string.alarm_days_weekend)
    AlarmDays.DAILY -> stringResource(R.string.alarm_days_daily)
    AlarmDays.ONCE -> stringResource(R.string.alarm_days_once)
}
