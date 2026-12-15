# DRIFT — Design (v1)

## Intent / Warum
DRIFT ist eine Android-Schlaf-App, die nachts lokal mithört und morgens ehrlich zeigt, was passiert ist: Schnarchen, Sprechen, und (bestmöglich) was gesagt wurde. Dazu verbindet sie sich mit Health Connect, damit Schlafphasen/Puls aus Uhr/Wearable im selben Report liegen und der Wecker im leichten Schlaf klingeln kann. Alles bleibt auf dem Gerät. Kein Konto, keine Cloud, kein Upload von Audio oder Gesundheitsdaten.

Warum neu bauen: alte Accounts/Laptop sind weg, alte App/Repo/Website sind weg. DRIFT wird von Grund auf neu gebaut.

## Ziele
- Eine Nacht zuverlässig aufnehmen (auch bei Display aus / Doze) und als Session speichern.
- Schnarchen und Sprechen erkennen, als Timeline mit Zeitstempeln und abspielbaren Event-Clips zeigen.
- Gesprochene Clips on-device transkribieren (best effort) und den Text zum Clip anzeigen.
- Health-Connect-Daten (Schlaf-Sessions/Phasen, Herzfrequenz; SpO2/Atemrate wenn vorhanden) einlesen und in derselben Timeline/Report anzeigen.
- Smart-Wecker: Weckfenster + Spätestens-Zeit; weckt im Leichtschlaf (Health-Connect-Signal) oder, wenn keine Datenquelle da ist, sanft im Fenster – sonst spätestens zur Endzeit.
- So wenig Ressourcen wie möglich: CPU/Akku/RAM/Speicher durch VAD-Gate, kleine quantisierte Modelle, Event-Clips statt 8h-Rohdaten.
- Simple und intuitiv: große klare Aktionen, ruhiger Nacht-Screen, ehrlicher Status.

## Nicht-Ziele (v1)
- Keine Cloud, kein Konto, kein Sync, kein Teilen/Upload.
- Keine medizinische Diagnose (kein „Schlafapnoe“, keine Behandlungsempfehlung) – nur beobachtete Ereignisse/Signale.
- Keine durchgehende 8-Stunden-Roh-Audio-Datei als Produktfeature.
- Kein iOS (Android zuerst). Kein Social.

## Anti-Ziele (Wäre ein Misserfolg, auch wenn es „funktioniert“)
- Audio oder Gesundheitsdaten verlassen das Gerät.
- Aufnahme stoppt unbemerkt in der Nacht / Wecker klingelt nicht zuverlässig.
- App frisst spürbar Akku oder Speicher ohne Nutzen.
- UI verwirrend im Halbschlaf oder voller unnötiger Animationen.
- App behauptet Schlafphasen/Transkript als sicher, obwohl keine/unsichere Daten vorliegen.

## Constraints
- **Plattform:** Android (minSdk realistisch 26+, target aktuell). Gerät: Alaas Handy (arm64).
- **Privacy:** alles lokal (App-Storage). Kein Netzwerk für Kernfunktion. Export nur explizit durch Nutzer.
- **Ressourcen:** Audio-Thread echtzeit-sicher (kein Alloc/GC im Callback). ML nur bei VAD-Treffer. Quantisierte kleine Modelle. Event-Clips (z. B. 10–30 s Fenster um Ereignis), Ringpuffer im RAM. Retention-Limit + Auto-Cleanup.
- **Zuverlässigkeit:** Mikrofon-`ForegroundService` mit sichtbarer Notification; exakter Alarm (`AlarmManager`/`SCHEDULE_EXACT_ALARM`); Akku-Optimierung-Ausnahme erklären/anfragen. Wecker feuert auch bei geschlossenem Prozess.
- **Ehrlichkeit:** Quelle/Verfügbarkeit von Health-Connect-Daten anzeigen. Transkript mit Konfidenz, bei Unsicherheit „unklar“. Kein Fake-Schlafphasenwert.
- **Sprache Transkript:** DE-first (Standardmodell klein/quantisiert). EN/AR als best-effort wenn vom gewählten Modell unterstützt; Modell wählbar/tauschbar (kein harter Lock-in).

## Ansätze (wie bauen)

### A) Voll nativ Kotlin/Compose
- Plus: beste Android-Integration, schnell zu bauen, schöne UI.
- Minus: Audio/ML/VAD in JVM/NNAPI weniger effizient; „maximal Rust“/beste Performance im Kern nicht erfüllt.
- Urteil: verworfen als Hauptarchitektur.

### B) 100% Rust auch UI (Tauri/Dioxus mobil)
- Plus: maximal Rust.
- Minus: Android-Politur, ForegroundService/Alarme/Permissions/Health-Connect-Integration und UI-Reife riskanter; Performance-Gewinn am UI-Rand irrelevant.
- Urteil: verworfen.

### C) Rust-Engine + dünne Jetpack-Compose-UI (GEWÄHLT)
- Plus: beste Performance im harten Teil (Audio/VAD/ML/DB) durch Rust (kein GC, echtzeit-tauglich) + beste native UI/UX und zuverlässigste Systemintegration durch Compose/Android.
- Minus: zwei Schichten + JNI/UniFFI-Binding.
- Urteil: gewählt. Entspricht „beste Performance + beste UI/UX, Stack egal“ und hält die ganze Intelligenz in Rust.

## Design

### Architektur
- **Rust-Core (`drift-core`, cdylib, Android arm64-v8a + x86_64):**
  - Audio-Capture (16 kHz mono PCM) über AAudio/Oboe-Binding; Ringpuffer.
  - VAD (Silero-VAD o. ä. leicht) als Gate.
  - Schnarch-Detektor (Energie/Spektral-Features + kleines Klassifikationsmodell/Schwellen, kalibrierbar) → Snore-Events.
  - Sprech-Detektor (VAD+Sprachwahrscheinlichkeit) → Sprech-Event + Clip.
  - Transkription: whisper.cpp (gguf, quantisiert, kleines Modell, DE-first) nur auf Sprech-Clips.
  - DB: SQLite (rusqlite) für Sessions/Events/Transkripte/Settings.
  - Event/Session-Logik, Clip-Schreiber, Retention/Cleanup.
  - Exponiert via UniFFI eine klare API (start/stop session, poll state, list sessions/events, read transcript, settings).
- **Android-App (Kotlin, Jetpack Compose, Material 3):**
  - UI-Screens + Navigation.
  - ForegroundService (type microphone) steuert die Rust-Engine.
  - AlarmManager für exakten Wecker; Notification/Actions (Stop/Snooze/Wach).
  - Health-Connect-Client: liest Schlaf/Phasen/Herz/SpO2/Atemrate; schreibt nichts; korreliert nach session_id/zeit.
  - Permission-Onboarding, Akku-Optimierung-Hinweis.
  - Keine Business-Logik-Duplizierung: UI zeigt Rust-State.

### Datenmodell (v1)
- `session(id, start_at, end_at, status, audio_source, notes)`
- `event(id, session_id, type[snore|speech|noise], t_start, t_end, confidence, intensity, clip_path nullable)`
- `transcript(id, event_id, text, lang, confidence, status[ok|unclear])`
- `health_sample/session_ref` (eingelesene Health-Connect-Refs/zusammengefasste Phasen pro Session, lokal gecached)
- `settings(window_start, window_end, latest_wake, smart_enabled, sensitivity, retention_days, model_id, health_connect_enabled)`

### UX / UI (Emil-Prinzipien)
- **Nacht (häufig, kritisch):** ein großer „Schlafen“-Button (volle Breite, min. 72 dp hoch). Sofortige Reaktion, kein Lade-Delay. Press-Feedback: beim Drücken sofort `scale(0.97)` (nur `transform`, 120–160 ms, `ease-out`), beim Loslassen zurück. Während der Aufnahme klare Anzeige „Aufnahme läuft lokal“ + Stop-Button; Status nur, wenn Service+Engine wirklich laufen (nie Fake-„nimmt auf“). Nacht-Screen dunkel/ruhig (fast schwarz), wenig Licht, große Touch-Ziele, keine unnötige Bewegung.
- **Morgen (seltener Wow):** Report-Karte (Dauer, Schnarchzeit, Sprechmomente, Weckzeit) + Timeline (Zeitachse, Marker, Health-Phasen-Band). Tippen auf Marker = Clip abspielen / Transkript lesen. Bewegung nur zur Orientierung: 120–220 ms (max. 300 ms), `ease-out`, nur `transform`/`opacity`, keine Deko-Loops.
- **Ehrlich:** „Nimmt auf“-Notification immer sichtbar. Datenquelle anzeigen („Schlafphasen von Health Connect“ / „keine Schlafphasen verfügbar – Wecker nutzt Fallback“). Transkript kann „unklar“ sein. Leere Zustände klar benennen („Noch keine Nacht aufgenommen“).
- **Simple:** wenige Screens, klare Worte, kein Fachjargon. Dark, hoher Kontrast, große Typo. Eine Akzentfarbe: gedämpftes Türkis `#4DB6A3` (ruhig, nachts gut lesbar) auf fast-schwarzem Grund (`#0E1116` Fläche, `#151A21` Karten).
- **A11y:** große Targets (min. 48 dp, primär 72 dp), Screenreader-Labels, Kontrast geprüft, keine Info nur durch Farbe.

### Screens (v1)
1. **Home/Nacht:** Schlafen-Button, nächster Wecker, letzter Report-Kurzstatus.
2. **Aufnahme läuft:** Timer, Puls/Level dezent, Stop, Hinweis „nimmt lokal auf“.
3. **Morgen-Report:** Zusammenfassung + Timeline (Schnarchen/Sprechen + Health-Phasen) + Clips/Transkripte.
4. **Wecker:** Fenster, Spätestens, Smart an/aus, Klingelton/Lautstärke, Snooze.
5. **Trends:** letzte Nächte (Dauer, Schnarchminuten, Events) – lokal.
6. **Einstellungen/Privacy:** Berechtigungen/Health-Connect, Modell, Retention, „alle Daten löschen“, Export.

### Ressourcen-Budget (Ziele, am Gerät zu verifizieren)
- Kein 8h-Rohfile: nur Event-Clips + DB. Clip-Retention begrenzen (Default z. B. 14 Nächte / Größenlimit).
- VAD-Gate: teure Erkennung/Transkription nur bei Treffer.
- Modell quantisiert/klein; Inferenz nur auf kurzen Clips, nicht live auf Vollstream.
- Messpunkt: Akkuverbrauch pro Nacht und Speicherwachstum pro Nacht im Test festhalten.

## Reihenfolge / Meilensteine (alles drin)
1. **M1 Fundament + Aufnahme:** Projekt-Skelett (Compose+Rust/UniFFI), DB, Permissions-Onboarding, FGS-Nachtaufnahme, Ringpuffer+VAD-Gate, Event-Clip-Speicherung, stabile Session.
2. **M2 Erkennung + Report:** Schnarch/Sprech-Detektion, Timeline-UI, abspielbare Clips, Morgen-Karte.
3. **M3 Transkript:** whisper.cpp on-device auf Sprech-Clips, Transkript-UI mit Konfidenz/„unklar“.
4. **M4 Health Connect + Smart-Wecker:** HC-Lesen (Phasen/Puls) + Overlay im Report; Smart-Wecker (Leichtschlaf im Fenster, Fallback, exakter Alarm, Snooze/Wach).
5. **M5 Feinschliff:** Wochen-Trends/Score, Export (Bild/PDF) + Notizen pro Nacht, Retention/Akku-Politur, leere Zustände, Fehlertexte.

## Risiken / Mitigation
- **Android killt Service** → korrekter microphone-FGS + dauerhafte Notification + Akku-Opt-Out-Flow + realer Nacht-Test. (größtes Risiko)
- **Wecker unzuverlässig** → exakter Alarm + eigener Alarm-Flow + Testmatrix (Doze/geschlossen).
- **Transkript ungenau (Dialekt/Mischsprache)** → best-effort, Konfidenz, Clip bleibt Quelle; Modell tauschbar.
- **Kein Wearable/keine HC-Daten** → ehrlicher Fallback, kein Fake.
- **Modellgröße/Akku** → quantisiert, klein, nur auf Events.

## Offene Punkte (Builder muss entscheiden/prüfen)
- Konkrete Modellwahl (Silero VAD-Variante, Schnarch-Klassifikator, Whisper-gguf Größe) nach Akku/Größe-Test auf Zielgerät.
- Exakte Health-Connect-Datentypen je nach Verfügbarkeit (SleepSession/Stages, HeartRate, SpO2, RespiratoryRate).
- Alarm-Tonquelle (System/gebündelt) und Lautstärke-Rampe.
- Mindest-Android-Version final nach HC/FGS-Anforderungen.

## Handoff
- Status: bereit für Implementierungsplan (M1 zuerst), nach Freigabe dieses Dokuments.
- Nächster ECC-Lane: `writing-plans` (danach Umsetzung M1→M5), `tdd-workflow`/`verification-loop` pro Scheibe.
