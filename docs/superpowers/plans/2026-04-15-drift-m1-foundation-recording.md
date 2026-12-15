# DRIFT M1 — Foundation + Reliable Night Recording Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a working Android app (DRIFT) that can reliably record a sleep session all night via a microphone ForegroundService, gate audio through VAD, store only event clips (not 8h raw audio), and show a simple dark "Sleep / Recording / Stop" UI.

**Architecture:** Rust core (`drift-core`, cdylib) owns audio capture, ring buffer, VAD gate, clip writing, and SQLite session/event storage; exposed to Android via UniFFI-generated Kotlin bindings. A thin Jetpack Compose (Material 3) Android app owns UI, permissions/onboarding, the microphone ForegroundService, notifications, and exact-alarm plumbing (alarm wired in M4, but service/alarm reliability foundations laid now). The UI renders Rust state; no duplicated business logic.

**Tech Stack:** Rust (cdylib, `oboe` audio, `webrtc-vad`, `hound` wav, `rusqlite` bundled, `uniffi`), Kotlin, Jetpack Compose Material 3, Android Gradle Plugin/Kotlin Gradle Plugin, Android SDK 36, NDK r26+, minSdk 26 targetSdk 36, Gradle wrapper.

**Spec:** `docs/superpowers/specs/2026-04-15-drift-design.md`

## Global Constraints

- **Privacy/local-only:** all audio, clips, DB, transcripts, health data stay in app storage. No network for core function. No account/cloud/sync/upload. Export only explicit user action (M5).
- **Resource budget:** no 8h raw audio file. Audio callback real-time safe (no alloc/GC/JNI into JVM in callback). ML only on VAD-gated segments. Quantized small models. Event clips 10–30 s window around event. RAM ring buffer.
- **Reliability:** microphone `ForegroundService` with visible persistent notification; survives screen-off/Doze. `SCHEDULE_EXACT_ALARM` plumbing prepared (used M4). Battery-optimization exemption explained/requested.
- **Honesty:** never fake sleep stages/transcript. Show "recording locally" / data-source availability clearly. Transcript may be "unclear".
- **UI/UX (Emil):** one big primary action, immediate response, no delay. Press feedback = `scale(0.97)` on press (transform only, 120-160 ms, ease-out). Dark calm night screen (bg #0E1116, surface #151A21), low light, large targets (primary >=72dp, min 48dp). One accent: muted teal #4DB6A3. Motion only for orientation: 120-220 ms (max 300 ms), ease-out, transform/opacity only, no decorative loops. Simple words, no jargon. A11y labels, contrast, no info-by-color-only. Honest states only (no fake recording/no-data = explicit).
- **Platform:** Android arm64-v8a primary (Alaa's phone). minSdk 26+, target 36.
- **Stack note:** The on-phone `android-app` skill (plain Java, no Gradle/AndroidX) does NOT apply. DRIFT uses Gradle+Compose+NDK+Rust; toolchain bootstrap is Task 1.

## Review Focus

- Service killed overnight: does recording actually continue with screen off/Doze and a persistent microphone-foreground notification, and does it finalize/mark-fail honestly if killed?
- Audio thread safety: does the capture callback avoid allocations/locks that block and avoid JNI calls into Kotlin/GC paths?
- Storage blow-up: does the app never write a continuous 8h raw file and does retention/clip-window cap size?
- Permission denial / missing mic: does UI show a clear, calm error and no fake "recording" state?
- Honest state: does "recording" only show when service+engine confirm running; does stop always finalize the session?

---

## File Structure

- Create: `scripts/bootstrap-toolchain.sh` — install/verify JDK17, Android cmdline-tools+SDK/NDK, Rust targets, cargo-ndk, Gradle.
- Create: `scripts/build-android.sh` — build Rust arm64 .so, generate UniFFI Kotlin, gradle assembleDebug.
- Create: `core/Cargo.toml`, `core/src/{lib,model,session,db,audio,vad,clip}.rs` — Rust engine.
- Create: `android/` Gradle project (`settings.gradle.kts`, `build.gradle.kts`, `app/build.gradle.kts`, manifest, Compose UI, service, repository).
- Test: `core` unit tests (`cargo test`); `android/app/src/test` JVM tests (`gradlew testDebugUnitTest`).

Responsibilities: Rust owns capture/VAD/clip/DB/state machine. Kotlin owns Android lifecycle/service/permissions/UI. UniFFI is the only boundary.

## Task 1: Toolchain Bootstrap (Android Gradle + NDK + Rust)

**Files:**
- Create: `scripts/bootstrap-toolchain.sh`
- Create: `scripts/build-android.sh`

- [ ] **Step 1: Write the failing check script** (checks cargo/rustup/aarch64-linux-android target/cargo-ndk/javac/sdkmanager/platforms;android-36/build-tools;36.0.0/ndk; exits nonzero listing missing pieces).
- [ ] **Step 2: Run it to verify it fails** — Run: `bash scripts/bootstrap-toolchain.sh` — Expected: FAIL listing missing items.
- [ ] **Step 3: Implement bootstrap** (idempotent): install Rust via rustup if absent; `rustup target add aarch64-linux-android`; `cargo install cargo-ndk`; install Android cmdline-tools + `sdkmanager "platform-tools" "platforms;android-36" "build-tools;36.0.0" "ndk;26.3.11579264"`; ensure JDK 17; install Gradle/wrapper. Env: `ANDROID_HOME=$HOME/android-sdk`.
- [ ] **Step 4: Run bootstrap and verify** — Run: `bash scripts/bootstrap-toolchain.sh` — Expected: exit 0, prints versions.
- [ ] **Step 5: Commit** — `git add scripts && git commit -m "build: add android+rust toolchain bootstrap scripts"`

## Task 2: Rust Core Skeleton + UniFFI API

**Files:**
- Create: `core/Cargo.toml`
- Create: `core/src/lib.rs`
- Create: `core/src/model.rs`
- Create: `core/src/session.rs`
- Create: `core/src/db.rs`
- Test: `core/src/session.rs`

**Interfaces (UniFFI, stable names):**
- `drift_init(data_dir: String) -> Result<(), DriftError>`
- `start_session() -> Result<String, DriftError>`
- `stop_session() -> Result<SessionSummary, DriftError>`
- `current_status() -> EngineStatus` (`Idle|Recording{session_id, started_at_ms}|Stopping`)
- `list_sessions() -> Vec<SessionRow>`
- Types: `SessionSummary{session_id,started_at_ms,ended_at_ms,snore_events,speech_events}`, `SessionRow{id,started_at_ms,ended_at_ms,status}`, `DriftError`.

- [ ] **Step 1: Write the failing test** (`session.rs`): init temp dir, start_session returns id, status Recording, stop returns summary, status Idle.
- [ ] **Step 2: Run to verify it fails** — Run: `cd core && cargo test start_then_stop_creates_session -v` — Expected: FAIL.
- [ ] **Step 3: Implement minimal core**: Cargo.toml (cdylib+rlib, uniffi, rusqlite bundled, thiserror, uuid, tempfile dev-d). model/session/db/lib as state machine + sqlite session table + uniffi exports. No audio/VAD yet.
- [ ] **Step 4: Run to verify it passes** — Run: `cd core && cargo test -v` — Expected: PASS.
- [ ] **Step 5: Commit** — `git add core && git commit -m "feat(core): add session lifecycle skeleton with sqlite and uniffi api"`

## Task 3: Android Compose Skeleton + UniFFI Binding

**Files:**
- Create: `android/` Gradle project + `app/src/main/java/com/alaaalali/drift/{MainActivity,DriftApp}.kt`
- Create: `app/src/main/java/com/alaaalali/drift/ui/{HomeScreen,RecordingScreen}.kt`
- Create: `app/src/main/java/com/alaaalali/drift/ui/theme/{Theme,Color,Type}.kt`
- Create: `app/src/main/java/com/alaaalali/drift/data/{DriftRepository,Models}.kt`
- Test: `app/src/test/java/com/alaaalali/drift/RepositoryTest.kt`

- [ ] **Step 1: Write failing RepositoryTest** (fake engine interface): start -> Recording with id; stop -> Idle with summary.
- [ ] **Step 2: Run to verify it fails** — `cd android && ./gradlew :app:testDebugUnitTest --tests RepositoryTest` — Expected: FAIL.
- [ ] **Step 3: Implement skeleton**: AGP+Compose+Material3, namespace `com.alaaalali.drift`, minSdk 26 target 36; copy built `.so` into `jniLibs/arm64-v8a` and generated Kotlin bindings; dark calm theme (bg #0E1116, surface #151A21, accent #4DB6A3 muted teal, high contrast, large type, no gradients/purple); Repository wraps UniFFI behind `DriftEngine` interface exposing `StateFlow<UiState>`; Home big "Schlafen" button (>=72dp, press scale 0.97 transform-only 120-160ms ease-out), last-session line, settings link, empty state "Noch keine Nacht aufgenommen"; Recording "Aufnahme läuft lokal" + timer + Stop; init `driftInit(filesDir.absolutePath)`.
- [ ] **Step 4: Run tests and build APK** — `./gradlew :app:testDebugUnitTest` PASS; `bash scripts/build-android.sh` produces `app/build/outputs/apk/debug/app-debug.apk`.
- [ ] **Step 5: Commit** — `git add android core scripts/build-android.sh && git commit -m "feat(android): add compose skeleton wired to rust core via uniffi"`

## Task 4: Real Audio Capture + Ring Buffer + VAD-Gated Event Clips

**Files:**
- Modify: `core/Cargo.toml` (oboe/ndk audio dep, hound, webrtc-vad)
- Create: `core/src/{audio,vad,clip}.rs`
- Modify: `core/src/{session,db,lib,model}.rs`
- Test: `core/src/vad.rs`, `core/src/clip.rs`

- [ ] **Step 1: Write failing tests**: vad segments active region with pre/post roll; clip writer writes readable 16k mono wav.
- [ ] **Step 2: Run to verify fail** — `cd core && cargo test vad clip -v` — Expected: FAIL.
- [ ] **Step 3: Implement**: audio.rs 16k mono i16 capture, callback pushes to fixed ring buffer (60s) with NO alloc/DB/JNI; vad.rs frame VAD (20ms) state machine idle->active(onset)->hangover->emit segment (5s pre, 5s post, max 30s); clip.rs writes wav via hound; session.rs owns threads, emits segment -> writes clip + inserts event row (`type='sound'` generic for M1); db adds event table + list.
- [ ] **Step 4: Run to verify pass** — `cd core && cargo test -v` — Expected: PASS.
- [ ] **Step 5: Commit** — `git add core && git commit -m "feat(core): add vad-gated capture and wav event clips"`

## Task 5: ForegroundService + Permissions + Reliable Start/Stop

**Files:**
- Create: `android/app/src/main/java/com/alaaalali/drift/service/RecordingService.kt`
- Create: `android/app/src/main/java/com/alaaalali/drift/util/Permissions.kt`
- Modify: `AndroidManifest.xml`, `DriftRepository.kt`, `HomeScreen.kt`, `RecordingScreen.kt`, `DriftApp.kt`
- Test: `app/src/test/java/com/alaaalali/drift/RecordingControllerTest.kt`

- [ ] **Step 1: Write failing RecordingControllerTest**: ACTION_START -> startSession+foreground; ACTION_STOP -> stopSession+stopForeground.
- [ ] **Step 2: Run to verify fail** — `./gradlew :app:testDebugUnitTest --tests RecordingControllerTest` — Expected: FAIL.
- [ ] **Step 3: Implement**: microphone FGS (`foregroundServiceType="microphone"`), persistent notification "DRIFT nimmt lokal auf" with Stop action; on START startForeground + engine.start on executor; on STOP stop engine, finalize, stopForeground; handle onTaskRemoved safely; request RECORD_AUDIO + POST_NOTIFICATIONS with calm rationale; wire Home/Recording to real state.
- [ ] **Step 4: Run tests and assemble** — `./gradlew :app:testDebugUnitTest :app:assembleDebug` — Expected: PASS.
- [ ] **Step 5: Commit** — `git add android && git commit -m "feat(android): add microphone foreground recording service and permissions"`

## Task 6: Settings/Privacy + Retention + Delete + Honest Empty States

**Files:**
- Create: `android/app/src/main/java/com/alaaalali/drift/ui/SettingsScreen.kt`
- Modify: `core/src/{db,lib,session}.rs`, `android/.../DriftRepository.kt`
- Test: `core/src/db.rs`

- [ ] **Step 1: Write failing tests**: delete_all removes sessions/events/clip files; retention removes old sessions+clips.
- [ ] **Step 2: Run to verify fail** — `cd core && cargo test delete_all retention -v` — Expected: FAIL.
- [ ] **Step 3: Implement**: DB delete/retention (unlink clip files), UniFFI exports, Settings screen (retention days, "Alle Daten löschen" confirm, battery-optimization hint), honest empty state on Home.
- [ ] **Step 4: Run tests** — `cd core && cargo test -v && cd ../android && ./gradlew :app:testDebugUnitTest` — Expected: PASS.
- [ ] **Step 5: Commit** — `git add core android && git commit -m "feat: add privacy settings retention and delete-all"`

## Task 7: On-Device Verification (M1 acceptance)

- [ ] **Step 1: Build debug APK** — `bash scripts/build-android.sh` — Expected: APK at `android/app/build/outputs/apk/debug/app-debug.apk`.
- [ ] **Step 2: Install on device (needs your confirm)** — use `phone_install_apk` then `phone_wait_for_install` for `com.alaaalali.drift`; you tap Install.
- [ ] **Step 3: Smoke test** — open app, confirm big "Schlafen"; start, grant mic/notification permissions, confirm "Aufnahme läuft lokal" + notification.
- [ ] **Step 4: Background/lock resilience** — screen off/switch app, return, still recording; stop; session saved; only small clip wavs, no 8h raw file.
- [ ] **Step 5: Commit verification notes** — `docs/verification-m1.md`.

## Out of Scope for M1 (M2-M5 per spec)
- M2: snore-vs-speech classification, timeline/report UI, clip playback.
- M3: whisper.cpp transcription on speech clips.
- M4: Health Connect overlay + smart alarm (exact AlarmManager window/light-sleep).
- M5: trends/score, export image/PDF, notes, battery/retention polish.

## Execution Handoff

Plan complete and saved to `docs/superpowers/plans/2026-04-15-drift-m1-foundation-recording.md`.

Two execution options:
1. **Subagent-Driven (this session)** — fresh subagent per task + review, slower/controlled.
2. **Inline execution (this session, recommended)** — I execute tasks directly with verification gates; fits this single on-device shell, real toolchain/device installs, and your confirm-before-install rule.

Which approach do you want, and do you confirm M1 as the start (M1 first, then M2–M5 in this order, all features included)?
