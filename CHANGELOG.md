# Changelog

All notable changes to **Armin** are documented in this file.

## [0.2.0] - 2026-12-30

### Added
- **Bliss Vector Calibration (`FeatureSpaceCalibrator`)**: Per-dimension damped z-score projection across `v2 bliss-rs` vectors eliminates directional cone compression, restoring full acoustic separation across genres and automatically rebuilding `SESSION` / `TimeBucket` vectors from 90-day `play_events`.
- **In-App Self-Updater**: Periodic 12-hour background update check (`CheckUpdateWorker`) against `version.json`, push update notifications with direct **Install update** + **Download page** actions, SHA-256 verified APK downloader, `FileProvider` installer (`AppUpdateInstaller`), and a Settings **App Updates** card.
- **Cold-Start Discovery & Multi-Artist Intelligence (`TrackMetadataNormalizer`)**: Unplayed track novelty boosts (`+0.10` / `+0.04`), soft exponential recency fatigue, parsed multi-artist tokens (`feat.`, `ft.`, `x`, `,`, `&`), YouTube category/generic folder stripping, and duplicate-twin suppression.
- **New Monochrome Brand Mark**: Updated vector emblem across launcher icons, notification small icon, and in-app headers.

### Changed
- **`QueueMode.MOOD_MIX` Distinction**: Weighted `MOOD_MIX` toward `timeBucketTaste` (`0.40× time + 0.16× session`) so Morning, Afternoon, Evening, and Late Night mixes diverge meaningfully from Radio (`0.38× session + 0.18× time`).
- **Echo-Chamber & Skip Tuning**: Confidence-damped Markov transitions (`√(edgeOk/3)`), stronger negative skip steering (`SESSION_SKIP_BETA = 0.22`), 14-day skip half-life with 1-skip grace margin (`SKIP_GRACE_WEIGHT = 1.25`), mid-skip exclusion from skip penalties, and `SOFTMAX_TEMPERATURE = 0.08` across top-4 candidates (`>= 12` non-cooldown).

### Fixed
- **Live Prefetch & Instant Skip Pivot (`ArminPlaybackService`)**: Reduced lookahead to 1 upcoming item (`PREFETCH_THRESHOLD = 0`) and cleared speculative upcoming items before flushing manual skips so `EARLY_SKIP` updates `SESSION` before picking the replacement track.
- **Backup JSON Hardening (`TasteBackupManager` / `TasteBackupResolver`)**: Excluded internal calibration markers from export, prioritized available/most-played tracks during signature resolution, added `±2.5s` fuzzy title matching, and guarded taste vectors against stale timestamps, downgrades, or dimension mismatches.
- **PCM Fallback Guard (`BlissAudioAnalyzer`)**: Increased `MediaCodec` decode timeout to `60s` with a `128 MB` cache free-space check and `APPEND_OR_REPLACE` analysis scheduling after YouTube imports.
- **Expanded Verification**: Grew JVM test suite to **41 tests across 9 suites**, including bliss-cone starvation simulation and backup duplicate-resolution coverage.

## [0.1.0] - 2026-12-30

### Added
- **On-Device Recommendation Engine**: 30-day half-life decayed play affinity, EWMA session (`45 min` reset) and time-of-day (`Morning`, `Afternoon`, `Evening`, `Late Night`) taste vectors, Laplace-smoothed Markov song transitions, dynamic library cooldown scaling, and `80/20` rediscovery sampling.
- **Acoustic Feature Pipeline (`bliss-rs` + `MediaCodec` fallback)**: Native Rust `bliss-audio` (`libarmin_audio.so`) analysis paired with Android `MediaExtractor`/`MediaCodec` 16-bit PCM WAV fallback for tracks with large embedded ID3 headers or container quirks.
- **YouTube Audio Importer (`NewPipeExtractor v0.27.1`)**: In-app `+` URL/playlist dialog with live progress and Cancel/Cut support, plus Android `ACTION_SEND` Share Sheet integration saving `.m4a` audio, metadata, and artwork locally under `Music/Armin`.
- **Explainability & Listening Analytics**: Compact `ⓘ` signal breakdown dialog on Now Playing, personalized `HomeGreetingProvider` prompts, and Settings charts tracking today's and 7-day listening minutes in green alongside engine coverage stats.
- **Taste Backup & Restore**: SAF JSON export/import preserving taste vectors, Markov transitions, track likes/counts, and play history across installs.
- **Brand Identity & Stress Suite**: Custom Armin-inspired vector adaptive launcher icon and header mark, plus a 30-test JVM unit and high-volume stress test suite (`RecommendationStressTest`).

### Fixed
- Prevented Radio/Mood Mix queues from stalling once playback touches all songs in a library.
- Chained multi-step prefetch transitions along the queue tail with artist spacing and `queueGeneration` race fencing.
- Fixed `REPEAT_MODE_ONE` manual skip next-track resolution and ensured final listen state flushes reliably on service shutdown.
- Eliminated duplicate player cards in the Android notification drawer and resolved all Compose/resource Lint errors.
