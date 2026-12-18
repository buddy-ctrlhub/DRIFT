package com.alaaalali.drift

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alaaalali.drift.data.DriftRepository
import com.alaaalali.drift.data.HomeUiState
import com.alaaalali.drift.service.RecordingService
import com.alaaalali.drift.ui.HomeScreen
import com.alaaalali.drift.ui.RecordingScreen
import com.alaaalali.drift.ui.theme.DriftTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val dataDir = File(filesDir, "drift").absolutePath
        val repo = DriftRepository(dataDir)

        setContent {
            DriftTheme {
                val ctx = LocalContext.current
                val scope = rememberCoroutineScope()
                val state by repo.state.collectAsStateWithLifecycle()
                var elapsed by remember { mutableStateOf("00:00:00") }

                val micPerm = Manifest.permission.RECORD_AUDIO
                val notifPerm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null

                val needed = remember {
                    mutableListOf<String>().apply {
                        if (ContextCompat.checkSelfPermission(ctx, micPerm) != PackageManager.PERMISSION_GRANTED) add(micPerm)
                        if (notifPerm != null && ContextCompat.checkSelfPermission(ctx, notifPerm) != PackageManager.PERMISSION_GRANTED) add(notifPerm)
                    }.toList()
                }
                var pendingStart by remember { mutableStateOf(false) }
                val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
                    val micOk = grants[micPerm] == true || ContextCompat.checkSelfPermission(ctx, micPerm) == PackageManager.PERMISSION_GRANTED
                    if (pendingStart && micOk) {
                        scope.launch {
                            if (repo.start().isSuccess) RecordingService.start(ctx)
                        }
                    }
                    pendingStart = false
                }

                LaunchedEffect(Unit) { repo.init() }

                LaunchedEffect(state) {
                    while (state is HomeUiState.Recording) {
                        val started = (state as HomeUiState.Recording).startedAtMs
                        val diff = (System.currentTimeMillis() - started).coerceAtLeast(0L)
                        val s = diff / 1000
                        elapsed = String.format(Locale.US, "%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
                        delay(1000)
                    }
                }

                when (val s = state) {
                    is HomeUiState.Recording -> RecordingScreen(
                        elapsedLabel = elapsed,
                        onStop = {
                            scope.launch {
                                repo.stop()
                                RecordingService.stop(ctx)
                            }
                        }
                    )
                    is HomeUiState.Ready -> HomeScreen(
                        lastSummary = s.lastSession?.let { row ->
                            val fmt = SimpleDateFormat("dd.MM., HH:mm", Locale.getDefault())
                            val start = fmt.format(Date(row.startedAtMs))
                            val mins = ((row.endedAtMs - row.startedAtMs).coerceAtLeast(0L) / 60000L)
                            "$start · ${mins} Min"
                        },
                        onSleepClick = {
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
                                launcher.launch(missing.toTypedArray())
                            }
                        },
                        onSettingsClick = { /* M5: settings screen */ }
                    )
                    is HomeUiState.Error -> HomeScreen(
                        lastSummary = "Fehler: ${s.message}",
                        onSleepClick = {
                            val missing = mutableListOf<String>().apply {
                                if (ContextCompat.checkSelfPermission(ctx, micPerm) != PackageManager.PERMISSION_GRANTED) add(micPerm)
                                if (notifPerm != null && ContextCompat.checkSelfPermission(ctx, notifPerm) != PackageManager.PERMISSION_GRANTED) add(notifPerm)
                            }
                            if (missing.isEmpty()) {
                                scope.launch {
                                    if (repo.start().isSuccess) RecordingService.start(ctx)
                                }
                            } else {
                                pendingStart = true; launcher.launch(missing.toTypedArray())
                            }
                        },
                        onSettingsClick = { }
                    )
                    is HomeUiState.Idle -> HomeScreen(lastSummary = null, onSleepClick = {}, onSettingsClick = {})
                }
            }
        }
    }
}
