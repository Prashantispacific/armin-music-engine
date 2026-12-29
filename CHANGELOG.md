# Changelog

All notable changes to **Armin** are documented in this file.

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
