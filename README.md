# Armin - The Music Engine

![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-34C77B?style=flat-square)
![Version](https://img.shields.io/badge/Version-v0.2.0-EB5E55?style=flat-square)
![License](https://img.shields.io/badge/License-MIT-blue?style=flat-square)
![Tests](https://img.shields.io/badge/Tests-41%20Passing-34C77B?style=flat-square)

An **offline-first Android music player** with an **on-device recommendation engine** and built-in **YouTube audio importing** — no cloud account, no ads, and zero tracking.

Armin listens to your acoustic taste (calibrated `bliss-rs` + `MediaCodec` WAV fallback), time-of-day habits, and song-to-song transitions to keep the queue feeling right, notifies you when new APK releases arrive, and lets you pull new songs straight from YouTube whenever you want.

> **Download**: Grab the latest **`Armin-v0.2.0-release.apk`** from [GitHub Releases](https://github.com/Prashantispacific/armin-music-engine/releases/latest) or [armin-music.netlify.app/download](https://armin-music.netlify.app/download).

---

## Everyday Use Cases

### 1. Play Your Offline Library Effortlessly
Open Armin and your local audio tracks are automatically scanned (`MediaStore`). Browse **Home**, **Search**, or **Library**, switch filter chips (**All**, **Liked**, **Rediscovered**, **Recent**), or preview curated mixes before hitting play.

### 2. Import Songs or Playlists from YouTube (`+` or Share)
- **Inside Armin**: Tap **`+`** in the top bar, paste any YouTube video or playlist URL, watch live download progress, and hit **Cancel / Cut** anytime to abort.
- **From YouTube / Browser**: Tap **Share → Armin** on any video or playlist link to grab the audio directly into `Music/Armin` with its title, artist, and thumbnail artwork automatically saved.
- **Auto-Processing**: Newly imported songs are scanned, tagged, assigned fallback features, and queued for full `bliss-rs` acoustic analysis automatically in the background.

### 3. Adaptive Radio & Time-of-Day Mixes
- Tap any track, **Armin Radio**, or your current time mix (**Morning / Afternoon / Evening / Late Night Mix**) to start an adaptive queue.
- **Reads the room**: Completes and replays strengthen the active 45-minute session (`α = 0.35`); early skips (`< 20s` or `< 20%`) steer the queue away (`β = 0.22`) and discard stale upcoming tracks to pick fresh immediately.
- **Balanced discovery & cooldowns**: Cold-start novelty bonuses surface unheard songs, `bliss-rs` vectors are zero-centered/calibrated against library bias, duplicate twins share cooldowns, and `80/20` rediscovery brings back forgotten 14+ day tracks without trapping you in loops.
- **Never stalls**: Cycles smoothly even on tiny libraries or past the end of your full catalog.

### 4. Inspect *Why* Any Song Is Playing (`ⓘ`)
Tap the compact **`ⓘ`** button on the **Now Playing** screen to view the live score breakdown behind that pick:
- Session similarity, Time-of-day match, Markov transition flow, Long-term decayed affinity, Style match, Skip penalty, Rediscovery tag, and whether `v2 bliss-rs` or `v1 metadata` features scored it.

### 5. Track Listening Time & Back Up Your Taste
Open **Settings** to view:
- **Daily & 7-Day Listening Time** charted cleanly in green (`Mon`–`Today`).
- **`bliss-rs` Audio Analysis Coverage** (`X of Y songs analyzed`) with a manual retry option if any local file fails native decoding.
- **Taste Backup Export / Import (`.json`)** via Android's document picker so you never lose your likes, play counts, transitions, or taste vectors when switching phones.

---

## Quick Start (Build from Source)

### Prerequisites
- JDK 17+
- Android SDK (`minSdk 26`, `targetSdk 35`, `compileSdk 35`)

### Build & Run Tests (Windows PowerShell)
```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"

# Run all 41 tests, Lint checks, and build Armin-v0.2.0-debug.apk
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug

# Build minified release APK (Armin-v0.2.0-release.apk)
.\gradlew.bat assembleRelease
```

### Install on a USB-Connected Android Phone
```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r "app\build\outputs\apk\release\Armin-v0.2.0-release.apk"
```

---

## Documentation & Community
- **[DESIGN.md](DESIGN.md)** — Brand mark, color palette, typography, navigation, and UI/UX guidelines.
- **[GEMINI.md](GEMINI.md)** — Developer & coding-agent reference covering Room schema, recommendation math, playback queue safety, and native Rust audio setup.
- **[CHANGELOG.md](CHANGELOG.md)** — Release history and notes.
- **[CONTRIBUTING.md](CONTRIBUTING.md)** — Local build setup and PR checklist.
- **[LICENSE](LICENSE)** — Licensed under the MIT License.
