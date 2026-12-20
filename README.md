# DRIFT

Lokale Android-Schlaf-App (Privacy-first): Nachtaufnahme (Foreground-Service), Event-Erkennung (Schnarchen/Sprechen/Geräusch), lokale Whisper-Transkription (DE, on-device), Health-Connect-Lesepfad (ehrlicher Fallback wenn nicht verfügbar), Smart-Wecker (Fenster + Spätestens-Zeit), Trends/Notizen/Export/Löschen/Retention.

## Build (Windows, Git Bash)

Voraussetzungen: Android SDK + NDK 26.3.11579264, JDK 17, Rust (arch64-linux-android), CMake/Ninja (SDK), cargo-ndk.

``bash
export ANDROID_HOME="C:\Users\Alaa/android-sdk"
export ANDROID_NDK_HOME="/ndk/26.3.11579264"
export JAVA_HOME="C:\Users\Alaa/.drift-tc/jdk17"
export PATH="/bin:C:\Users\Alaa/.cargo/bin:"
bash scripts/build-android.sh
``

uild-android.sh baut bei Bedarf den whisper.cpp-Android-Shim (scripts/build-whisper.sh) und lädt das lokale Whisper-Modell (scripts/fetch-whisper-model.sh, ggml-small-q5_1.bin, nicht committed) nach ndroid/app/src/main/assets/models/.

## Hinweise

- Alles lokal, kein Konto/Cloud/Upload. Health Connect wird nur gelesen.
- Health Connect muss auf dem Gerät installiert/verfügbar sein; sonst zeigt DRIFT „nicht verfügbar“ und der Wecker nutzt die Spätestens-Zeit.
- Transkripte sind Best-Effort; unsichere Clips werden als „unklar“ markiert.
- Debug-APK: ndroid/app/build/outputs/apk/debug/app-debug.apk.
