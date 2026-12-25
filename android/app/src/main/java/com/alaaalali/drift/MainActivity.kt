package com.alaaalali.drift

import android.Manifest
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alaaalali.drift.R
import com.alaaalali.drift.alarm.AlarmScheduler
import com.alaaalali.drift.data.DriftRepository
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.data.HomeUiState
import com.alaaalali.drift.health.HealthReader
import com.alaaalali.drift.service.RecordingService
import com.alaaalali.drift.ui.AlarmScreen
import com.alaaalali.drift.ui.BottomNav
import com.alaaalali.drift.ui.HomeScreen
import com.alaaalali.drift.ui.NavTab
import com.alaaalali.drift.ui.ReportScreen
import com.alaaalali.drift.ui.SettingsScreen
import com.alaaalali.drift.ui.SleepSetupScreen
import com.alaaalali.drift.ui.TrendsScreen
import com.alaaalali.drift.ui.navTabForRoute
import com.alaaalali.drift.ui.theme.DriftBg
import com.alaaalali.drift.ui.theme.DriftTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // edge-to-edge is handled explicitly below (immersive fullscreen)
        // Fullscreen: Systemleisten ausblenden, per Wisch bleiben sie erreichbar.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val repo = (application as DriftApp).repo

        setContent {
            DriftTheme {
                DriftApp(repo)
            }
        }
    }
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
    var pendingStart by rememberSaveable { mutableStateOf(false) }
    var micDenied by rememberSaveable { mutableStateOf(false) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val micOk = grants[micPerm] == true ||
            ContextCompat.checkSelfPermission(ctx, micPerm) == PackageManager.PERMISSION_GRANTED
        if (pendingStart && micOk) {
            micDenied = false
            scope.launch {
                // Not cancellable: a rotation after the engine started must still start capture.
                withContext(NonCancellable) {
                    if (repo.start().isSuccess) {
                        RecordingService.start(ctx)
                        route = "home"
                    }
                }
            }
        } else if (pendingStart) {
            // Android will not show the dialog again after a denial: say why nothing happens.
            micDenied = true
        }
        pendingStart = false
    }

    fun startRecording() {
        val missing = mutableListOf<String>().apply {
            if (ContextCompat.checkSelfPermission(ctx, micPerm) != PackageManager.PERMISSION_GRANTED) add(micPerm)
            if (notifPerm != null && ContextCompat.checkSelfPermission(ctx, notifPerm) != PackageManager.PERMISSION_GRANTED) add(notifPerm)
        }
        if (missing.isEmpty()) {
            micDenied = false
            scope.launch {
                // Not cancellable: a rotation after the engine started must still start capture.
                withContext(NonCancellable) {
                    if (repo.start().isSuccess) {
                        RecordingService.start(ctx)
                        // Leave the setup screen: a second tap would only hit AlreadyRecording.
                        route = "home"
                    }
                }
            }
        } else {
            pendingStart = true
            permLauncher.launch(missing.toTypedArray())
        }
    }

    LaunchedEffect(Unit) {
        // The store is SQLite shared with :whisper – read it off the UI thread.
        com.alaaalali.drift.ui.theme.ActiveSpaltPalette =
            withContext(Dispatchers.IO) { com.alaaalali.drift.ui.theme.spaltPalette(DriftStore.palette(ctx)) }
        repo.init()
        // Android cancels all alarms on force-stop: re-arm once on every app start.
        AlarmScheduler.scheduleNextAsync(ctx)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch { repo.refresh() }
                healthKey++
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

    val stopRecording: () -> Unit = {
        // The RecordingService owns the stop: it ends the core session, refreshes
        // the list and starts transcription. Calling repo.stop() here too raced
        // the service's own stop (the second call only threw).
        RecordingService.stop(ctx)
        route = "home"
    }

    BackHandler(enabled = route != "home") { route = "home" }

    Box(Modifier.fillMaxSize().background(DriftBg)) {
        val s = state
        Column(Modifier.fillMaxSize()) {
            Box(
                Modifier.weight(1f).windowInsetsPadding(
                    // The bar below owns the bottom inset: content only needs top and sides.
                    WindowInsets.systemBars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                )
            ) {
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
                            elapsed = elapsed,
                            onSleepSetup = { route = "sleepSetup" },
                            onStopRecording = stopRecording,
                            onLastReport = {
                                val last = (s as? HomeUiState.Ready)?.lastNight
                                if (last != null) {
                                    nightId = last.id
                                    route = "report"
                                }
                            },
                            onAlarm = { route = "alarm" },
                            onRetry = { scope.launch { repo.init() } },
                        )
                    }
                }
                "sleepSetup" -> {
                    SleepSetupScreen(
                        onBack = { route = "home" },
                        onStart = { startRecording() },
                        micDenied = micDenied,
                        startError = (s as? HomeUiState.Error)?.message,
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
                    onBack = { route = "home" },
                    onRequestHealth = requestHealth,
                    healthRefreshKey = healthKey,
                )
                "settings" -> SettingsScreen(
                    repo = repo,
                    onBack = { route = "home" },
                    onRequestHealth = requestHealth,
                    healthRefreshKey = healthKey,
                    onDataDeleted = { route = "home" },
                )
                else -> HomeRoute(
                    state = s,
                    elapsed = elapsed,
                    onSleepSetup = { route = "sleepSetup" },
                    onStopRecording = stopRecording,
                    onLastReport = {
                        val last = (s as? HomeUiState.Ready)?.lastNight
                        if (last != null) {
                            nightId = last.id
                            route = "report"
                        }
                    },
                    onAlarm = { route = "alarm" },
                    onRetry = { scope.launch { repo.init() } },
                )
            }
            }
            BottomNav(
                active = navTabForRoute(route),
                onSelect = { tab ->
                    route = when (tab) {
                        NavTab.Home -> "home"
                        NavTab.Alarm -> "alarm"
                        NavTab.Trends -> "trends"
                        NavTab.More -> "settings"
                    }
                },
            )
        }
    }
}

@Composable
private fun HomeRoute(
    state: HomeUiState,
    elapsed: String,
    onSleepSetup: () -> Unit,
    onStopRecording: () -> Unit,
    onLastReport: () -> Unit,
    onAlarm: () -> Unit,
    onRetry: () -> Unit = {},
) {
    val ready = state as? HomeUiState.Ready
    HomeScreen(
        lastNight = ready?.lastNight,
        errorText = (state as? HomeUiState.Error)?.message,
        recording = state is HomeUiState.Recording,
        elapsed = elapsed,
        onSleepClick = onSleepSetup,
        onStopRecording = onStopRecording,
        onLastReport = onLastReport,
        onAlarm = onAlarm,
        onRetry = onRetry,
    )
}
