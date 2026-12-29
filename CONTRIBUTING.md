# Contributing to Armin

Thank you for helping improve **Armin**!

## Development Setup
1. Install **JDK 17+** and the **Android SDK** (`compileSdk 35`, `targetSdk 35`, `minSdk 26`).
2. Read [GEMINI.md](GEMINI.md) for the recommendation engine invariants, Room schema rules, and native `libarmin_audio.so` notes.
3. Read [DESIGN.md](DESIGN.md) for palette tokens, typography, navigation behavior, and iconography guidelines.

## Running Checks Locally (PowerShell)
```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat lintDebug testDebugUnitTest assembleDebug
```

All checks must pass with **0 Lint errors** and **0 failing tests** before opening a pull request.

## Guidelines
- Keep pure recommendation/tracking classes in `engine/` free of Android runtime dependencies so JVM unit & stress tests stay fast.
- Do not modify `armin-audio/src/lib.rs` unless updating prebuilt `jniLibs/` for all supported ABIs together.
- Bump `ArminDatabase` version and add a `Migration` with exported schema JSON whenever altering Room entities.
- Avoid duplicating helpers; add unit or stress tests for any recommendation math or playback edge-case fix.
