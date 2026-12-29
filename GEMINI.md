# GEMINI.md — Armin Music Engine

Project instructions and architectural context for coding agents working on `armin-music-engine`.

## 1. Overview
- **App Name**: Armin (`com.armin.music`, `versionName = "0.1.0"`, `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`)
- **Purpose**: Offline-first Android local music player and adaptive recommendation engine combining Media3 `ExoPlayer` / `MediaSessionService`, Room SQLite persistence, WorkManager background audio feature extraction via Rust `bliss-audio` (`libarmin_audio.so` + MediaCodec 16-bit PCM WAV fallback), and built-in YouTube audio pulling via `NewPipeExtractor`.
- **Output APKs** (`base.archivesName = "Armin-v0.1.0"`):
  - Debug: `app/build/outputs/apk/debug/Armin-v0.1.0-debug.apk`
  - Release: `app/build/outputs/apk/release/Armin-v0.1.0-release.apk`

## 2. Repository Layout
```text
armin-music-engine/
├── app/
│   ├── build.gradle.kts                   # AGP 8.7.3, Kotlin 2.0.21, Compose, Media3 1.5.1, Room 2.6.1, NewPipe v0.27.1
│   ├── schemas/com.armin.music.data.db.ArminDatabase/
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml        # MAIN/LAUNCHER + APP_MUSIC + ACTION_SEND text/plain + MediaSessionService
│       │   ├── jniLibs/                   # Prebuilt libarmin_audio.so binaries
│       │   └── java/com/armin/music/
│       │       ├── ArminApplication.kt    # AppContainer + persistenceScope (SupervisorJob + Dispatchers.IO)
│       │       ├── MainActivity.kt        # Edge-to-edge UI + ACTION_SEND share URL intake
│       │       ├── data/
│       │       │   ├── audio/             # AudioAnalyzer, MetadataFallbackAnalyzer (v1), BlissAudioAnalyzer (v2 + MediaCodec WAV fallback)
│       │       │   ├── backup/            # TasteBackupCodec, TasteBackupManager (SAF JSON export/import)
│       │       │   ├── db/                # ArminDatabase (v2), Entities, Daos
│       │       │   ├── scanner/           # MediaStoreScanner (preserves stats & vectors across renames via signature matching)
│       │       │   └── youtube/           # OkHttpDownloader, YouTubeAudioExtractor (chunked Range), YouTubeMetadataStore
│       │       ├── engine/                # RecommendationEngine, RecommenderRepository, VectorMath, TimeBucket, TrackPlayReason, HomeGreetingProvider
│       │       ├── playback/              # ArminPlaybackService, PlaybackController, PlaybackTracker, MonotonicListenTracker
│       │       ├── ui/                    # Home/Search/Library (LibraryScreen, LibraryViewModel), NowPlayingSheet, SettingsDebugScreen, Theme & TrackArtwork
│       │       └── worker/                # AnalyzeLibraryWorker (WorkManager background v2 feature extractor + 180d event pruning)
│       └── test/java/com/armin/music/     # Pure JVM unit + high-volume stress tests (30 tests across 7 suites)
└── armin-audio/                           # Rust cdylib (`bliss-audio 0.14.0` symphonia-all + `jni 0.21`)
```

## 3. Core Architecture & Algorithm Invariants

### Audio Feature Versioning (`TrackEntity.featureVersion`)
- `0` (`FEATURE_VERSION_NONE`): Unprocessed; `ensureFallbackFeatures()` populates `v1` immediately after scan/import.
- `1` (`FEATURE_VERSION_METADATA`): Deterministic 32-dim vector from genre, artist, folder, album FNV-1a token hashing + log-duration Gaussian basis (`MetadataFallbackAnalyzer`).
- `2` (`FEATURE_VERSION_BLISS`): 23-dim normalized acoustic vector from native `libarmin_audio.so` (`BlissAudioAnalyzer`), falling back to `MediaExtractor` + `MediaCodec` 16-bit PCM RIFF `.wav` decoding if `symphonia` rejects container headers/giant ID3 tags.
- `VectorMath.versionSafeSimilarity()` returns `0.5f` (`NEUTRAL_SIMILARITY`) across mismatched versions or non-finite inputs, and `RecommendationEngine.updateTasteVectors()` prevents `v1` tracks from downgrading active `v2` `SESSION` or time-bucket vectors.

### Recommendation Scoring (`RecommendationEngine`)
- **Signals**:
  $$\text{score} = 0.35\,s_{\text{session}} + 0.20\,s_{\text{time}} + 0.15\,\text{trans} + 0.15\,\text{posAff} + 0.10\,\text{meta} - 0.30\,\text{skipPen} - \text{cooldown}$$
- **EWMA Taste Vectors**:
  - `SESSION`: $\alpha = 0.35$ on positive plays (`LIKED`, `REPLAYED`, `COMPLETED`), $\beta = 0.10$ negative push on `EARLY_SKIP`; expires after `45 min` (`SESSION_TIMEOUT_MS`) inactivity.
  - `TimeBucket` (`MORNING`, `AFTERNOON`, `EVENING`, `LATE_NIGHT`): slow $\alpha = 0.08$ on positive feedback only.
- **Affinity & Transitions**:
  - 30-day half-life exponential decay over a 90-day window (`LIKED: 5.0`, `REPLAYED: 4.5`, `COMPLETED: 3.0`, `MID_SKIP: -0.5`, `EARLY_SKIP: -2.5`), mapped through $\tanh$.
  - Laplace-smoothed Markov transitions (`+0.1`) weighted by reliability `(success + 1) / (attempts + 1)`. Positive/negative edges update on positive plays and `EARLY_SKIP`; `MID_SKIP` stays neutral in transitions.
  - Like-toggling is deduplicated in `RecommenderRepository.setTrackLiked` (`track.isLiked == liked` guard + 24h `LIKE_COOLDOWN_MS`).
- **Cooldown & Rediscovery**:
  - Track cooldown (`-10.0`) scales as `min(15, max(1, librarySize / 2))`; artist cooldown (`-0.25`) uses `min(2, librarySize / 4)`.
  - `80/20` rediscovery samples tracks not played for `>= 14 days` with `skipPenalty < 0.45f` and above-median session similarity (`>= median` tie fallback).
  - Queue selection uses softmax top-$K$ ($K=3, T=0.15$) with least-recently-played fallback when `activeQueueIds` or cooldown covers every track.

### Playback & Queue Safety (`ArminPlaybackService` & `PlaybackTracker`)
- `MonotonicListenTracker` accumulates `elapsedRealtime()` strictly while `isPlaying == true`, making completion immune to pausing or seek-forward abuse; ultra-short bounces (`< 500 ms`) are ignored unless looping.
- `prefetchUpcomingIfNeeded()` maintains `PREFETCH_THRESHOLD = 2` upcoming tracks in `RADIO` / `MOOD_MIX`, excludes only `currentIndex until count` (so Radio cycles smoothly past catalog size without stalling), trims history past `MAX_PAST_QUEUE_ITEMS = 25`, chains transitions along the queue tail, and guards concurrent IPC/async updates with `queueGeneration`.
- `onDestroy()` flushes active listen state on `AppContainer.persistenceScope` so Room writes survive service teardown.
- Notification playback uses single `DefaultMediaNotificationProvider` (`ID 1001`) with `R.drawable.ic_stat_armin`.

## 4. Build, Test, and Device Commands (Windows / PowerShell)

```powershell
# Set Android SDK path (if not in user env)
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
Set-Location "D:\DEV\Armin Music Algo\armin-music-engine"

# Run all JVM unit & stress tests (30 tests across 7 suites) + build debug APK
.\gradlew.bat testDebugUnitTest assembleDebug

# Build minified release APK
.\gradlew.bat assembleRelease

# Install onto USB-connected device via ADB
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb install -r "app\build\outputs\apk\debug\Armin-v0.1.0-debug.apk"
```

## 5. Conventions & Guardrails
- **Do not edit `armin-audio/src/lib.rs`** unless Cargo + Android NDK cross-compilation toolchains are explicitly installed and configured.
- **No silent downgrades**: Keep all `featureVersion` isolation checks intact when changing scoring or taste vector code.
- **Pure-Kotlin engine layer**: Keep `engine/` classes (`RecommendationEngine`, `VectorMath`, `HomeGreetingProvider`, `MonotonicListenTracker`, `TasteBackupCodec`) free of Android framework runtime dependencies so JVM tests run deterministically in `< 2s`.
- **Database changes**: Increment `ArminDatabase` version, add an explicit `Migration`, and keep Room schema JSON exported under `app/schemas/`.
