package com.alaaalali.drift

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alaaalali.drift.alarm.AlarmScheduler
import com.alaaalali.drift.data.DriftRepository
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.data.HomeUiState
import com.alaaalali.drift.health.HealthReader
import com.alaaalali.drift.service.RecordingService
import com.alaaalali.drift.ui.AlarmScreen
import com.alaaalali.drift.ui.HomeScreen
import com.alaaalali.drift.ui.RecordingScreen
import com.alaaalali.drift.ui.ReportScreen
import com.alaaalali.drift.ui.SettingsScreen
import com.alaaalali.drift.ui.SleepSetupScreen
import com.alaaalali.drift.ui.TrendsScreen
import com.alaaalali.drift.ui.fmtDateTime
import com.alaaalali.drift.ui.fmtMinuteOfDay
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo = DriftRepository(applicationContext)

        setContent {
            DriftTheme {
                DriftApp(repo)
            }
        }
    }
}

private fun alarmSummary(ctx: Context): String {
    val cfg = DriftStore.alarmConfig(ctx)
    if (!cfg.enabled) return "Wecker aus"
    val now = System.currentTimeMillis()
    val trigger = AlarmScheduler.nextTriggerMs(ctx, cfg, now)
    val smart = cfg.smart && AlarmScheduler.smartCapable(ctx)
    val mode = if (smart) "Smart · Leichtschlaf" else "Spätestens-Zeit"
    return if (trigger <= now) "Fenster läuft · bis ${fmtMinuteOfDay(cfg.latestMinute)}"
    else "${fmtDateTime(trigger)} · $mode"
}

@Composable
private fun DriftApp(repo: DriftRepository) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by repo.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    var route by rememberSaveable { mutableStateOf("home") }
    var nightId by rememberSaveable { mutableStateOf<String?>(null) }
    var healthKey by remember { mutableIntStateOf(0) }
    var alarmKey by remember { mutableIntStateOf(0) }
    var elapsed by remember { mutableStateOf("00:00:00") }

    val healthLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { _ ->
        healthKey++
        scope.launch { repo.refresh() }
    }
    val requestHealth: () -> Unit = {
        if (HealthReader.available(ctx)) {
            try {
                healthLauncher.launch(HealthReader.permissions)
            } catch (_: Throwable) {
            }
        }
    }

    val micPerm = Manifest.permission.RECORD_AUDIO
    val notifPerm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null
    var pendingStart by remember { mutableStateOf(false) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val micOk = grants[micPerm] == true ||
            ContextCompat.checkSelfPermission(ctx, micPerm) == PackageManager.PERMISSION_GRANTED
        if (pendingStart && micOk) {
            scope.launch {
                if (repo.start().isSuccess) RecordingService.start(ctx)
            }
        }
        pendingStart = false
    }

    fun startRecording() {
        val missing = mutableListOf<String>().apply {
            if (ContextCompat.checkSelfPermission(ctx, micPerm) != PackageManager.PERMISSION_GRANTED) add(micPerm)
            if (notifPerm != null && ContextCompat.checkSelfPermission(ctx, notifPerm) != PackageManager.PERMISSION_GRANTED) add(notifPerm)
        }
        if (missing.isEmpty()) {
            scope.launch {
                if (repo.start().isSuccess) RecordingService.start(ctx)
            }
        } else {
            pendingStart = true
            permLauncher.launch(missing.toTypedArray())
        }
    }

    LaunchedEffect(Unit) { repo.init() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch { repo.refresh() }
                healthKey++
                alarmKey++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state) {
        while (true) {
            val s = state
            if (s !is HomeUiState.Recording) break
            val diff = (System.currentTimeMillis() - s.startedAtMs).coerceAtLeast(0L)
            val sec = diff / 1000
            elapsed = String.format(Locale.US, "%02d:%02d:%02d", sec / 3600, (sec % 3600) / 60, sec % 60)
            delay(1000)
        }
    }

    BackHandler(enabled = route != "home") { route = "home" }

    Box(Modifier.fillMaxSize().background(DriftBg).systemBarsPadding()) {
        val s = state
        if (s is HomeUiState.Recording) {
            RecordingScreen(
                elapsedLabel = elapsed,
                onStop = {
                    scope.launch {
                        repo.stop()
                        RecordingService.stop(ctx)
                    }
                    route = "home"
                },
            )
        } else {
            when (route) {
                "report" -> {
                    val id = nightId
                    if (id != null) {
                        ReportScreen(
                            repo = repo,
                            nightId = id,
                            onBack = { route = "home" },
                            onRequestHealth = requestHealth,
                            healthRefreshKey = healthKey,
                        )
                    } else {
                        HomeRoute(
                            state = s,
                            alarmKey = alarmKey,
                            ctx = ctx,
                            onSleepSetup = { route = "sleepSetup" },
                            onLastReport = {},
                            onTrends = { route = "trends" },
                            onAlarm = { route = "alarm" },
                            onSettings = { route = "settings" },
                        )
                    }
                }
                "sleepSetup" -> {
                    SleepSetupScreen(
                        onBack = { route = "home" },
                        onStart = { startRecording() },
                    )
                }
                "trends" -> TrendsScreen(
                    repo = repo,
                    onBack = { route = "home" },
                    onOpenNight = { id ->
                        nightId = id
                        route = "report"
                    },
                )
                "alarm" -> AlarmScreen(
                    onBack = {
                        route = "home"
                        alarmKey++
                    },
                    onRequestHealth = requestHealth,
                    healthRefreshKey = healthKey,
                )
                "settings" -> SettingsScreen(
                    repo = repo,
                    onBack = {
                        route = "home"
                        alarmKey++
                    },
                    onRequestHealth = requestHealth,
                    healthRefreshKey = healthKey,
                    onDataDeleted = {
                        AlarmScheduler.cancel(ctx)
                        alarmKey++
                        route = "home"
                    },
                )
                else -> HomeRoute(
                    state = s,
                    alarmKey = alarmKey,
                    ctx = ctx,
                    onSleepSetup = { route = "sleepSetup" },
                    onLastReport = {
                        val last = (s as? HomeUiState.Ready)?.lastNight
                        if (last != null) {
                            nightId = last.id
                            route = "report"
                        }
                    },
                    onTrends = { route = "trends" },
                    onAlarm = { route = "alarm" },
                    onSettings = { route = "settings" },
                )
            }
        }
    }
}

@Composable
private fun HomeRoute(
    state: HomeUiState,
    alarmKey: Int,
    ctx: Context,
    onSleepSetup: () -> Unit,
    onLastReport: () -> Unit,
    onTrends: () -> Unit,
    onAlarm: () -> Unit,
    onSettings: () -> Unit,
) {
    val ready = state as? HomeUiState.Ready
    val summary = remember(alarmKey) { alarmSummary(ctx) }
    HomeScreen(
        lastNight = ready?.lastNight,
        nightsCount = ready?.nights?.size ?: 0,
        alarmSummary = summary,
        errorText = (state as? HomeUiState.Error)?.message,
        onSleepClick = onSleepSetup,
        onLastReport = onLastReport,
        onTrends = onTrends,
        onAlarm = onAlarm,
        onSettings = onSettings,
    )
}
