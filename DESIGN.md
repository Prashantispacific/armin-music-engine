# DESIGN.md — Armin Visual & UX Design System

Visual, brand, interaction, and interface specification for **Armin** (`com.armin.music`).

## 1. Brand Identity & Aesthetic Direction
- **Identity**: Minimal, dark-studio audiophile aesthetic with subtle Armin-inspired character branding — clean, uncluttered, tactile, and immediately legible in low-light listening sessions.
- **Tone**: Calm editorial copy (`HomeGreetingProvider`) paired with transparent, inspectable recommendation telemetry (no manipulative streaks or noisy badges).
- **Avoid**: Neon clichés, red "warning" hues on positive stats, cluttered gradients behind body text, and duplicated system media drawers.

## 2. Color System (`MusicPalette`)
Defined in `app/src/main/java/com/armin/music/ui/theme/Theme.kt`:

| Token | Hex | Usage |
| :--- | :--- | :--- |
| `Canvas` | `#101114` | Primary app background (cool obsidian-slate) |
| `SurfaceLow` | `#17191E` | Cards, Now Playing mini bar, Settings blocks, modal containers |
| `Surface` | `#20232B` | Interactive chips, elevated list cards, secondary containers |
| `SurfaceHigh` | `#2B2F3A` | Pressed/selected chips, dividers, track progress track |
| `SubtleStroke` | `#2B2F3A` | Hairline 1dp card borders |
| `TextPrimary` | `#F4F4F6` | Headings, track titles, active icons |
| `TextSecondary` | `#A4A9B6` | Artist names, durations, subtitles |
| `TextMuted` | `#6E7485` | Placeholder icons, inactive labels, helper hints |
| `Accent` | `#EB5E55` | Coral-crimson play/radio triggers, active slider thumb, center equalizer bar |
| `AccentSoft` | `#2B1C1E` | Tinted primary container backing coral accents |
| `AccentGold` | `#E2A856` | Highlights, Armin hair gold crest / secondary warm accents |
| `HealthyGreen` | `#34C77B` | Listening stats bar chart (`Today`) & positive telemetry |
| `HealthyGreenMuted` | `#28965E` | Previous days in the 7-day listening chart |
| `LikedGradient` | `#B83B5E` → `#F08A5D` | Liked Songs collection tile gradient |
| `ErrorSoft` | `#FF6B6B` | Validation/network error banners only |

Fallback artwork gradient pairs (`FallbackTones` in `TrackArtwork.kt`) use five muted studio tones (`#282828→#1A1A1A`, `#2E2722→#1B1816`, `#202D29→#161D1B`, `#292431→#19171E`, `#252932→#17191E`) so missing album art remains cohesive.

## 3. Logo & Adaptive Iconology
- **Launcher Icon**: Adaptive icon (`mipmap-anydpi-v26/ic_launcher.xml` & `ic_launcher_round.xml`) combining:
  - `ic_launcher_background`: Studio obsidian radial dial (`#242A38 → #14161D → #101114`) with a faint outer ring.
  - `ic_launcher_foreground`: Minimal geometric Armin center-parted golden bob (`#FCE498 → #E5AD55 → #C88732`), crisp `#F4F4F6` over-ear headphone band, `#EB5E55` tilted coral earcups (`±4°`), and a centered 3-bar equalizer (`#F4F4F6` outer, `#EB5E55` center).
  - `ic_launcher_monochrome` & `ic_stat_armin`: Clean monochrome vector mask for Android themed icons and the `24dp` media notification small icon.
- **In-App Mark**: `ic_armin_mark.xml` rendered via shared `ArminBrandMark` (`32dp` rounded container with `1dp` border) across Home, Library, and Settings headers.

## 4. Typography & Shapes
- **Typography (`ArminMusicTypography`)**:
  - `headlineMedium`: 26sp Bold, tight tracking `-0.4sp` (greetings, section page headers).
  - `headlineSmall`: 21sp Bold, `-0.2sp` (Spotlight / Now Playing titles).
  - `titleLarge` / `titleMedium` / `titleSmall`: 18sp / 16sp SemiBold / 15sp Medium.
  - `bodyLarge` / `bodyMedium` / `bodySmall`: 15sp / 14sp / 13sp Regular.
  - `labelMedium` / `labelSmall`: 12sp / 11sp with `fontFeatureSettings = "tnum"` (tabular numerals) so time counters, listening durations, and algo weights stay aligned without jitter.
- **Shapes (`ArminMusicShapes`)**: `extraSmall = 6.dp` (artwork thumbs), `small = 10.dp`, `medium = 14.dp` (cards & buttons), `large = 20.dp` (sheets), `extraLarge = 28.dp` (capsules/pills).

## 5. Information Architecture & User Flows
- **4-Tab Navigation (`ArminTab`)**: `Home`, `Search`, `Library`, `Settings` in a persistent bottom nav bar beneath the mini-player dock (`152.dp` bottom scroll clearance on scrollable lists so content never sits hidden under controls).
- **System Back Behavior (`BackHandler`)**:
  1. Expanded `NowPlayingSheet` / `Up Next` queue sheet collapses cleanly without leaving the app.
  2. Active collection preview or Home filter chip resets back to `All`.
  3. Non-empty Search query clears first; non-Home tabs return to `Home` before allowing app exit.
- **Home (`LibraryScreen`)**:
  - Header: `ArminBrandMark`, subtle Claude-style time-aware greeting (`HomeGreetingProvider`, e.g., *"Late hours, good headphones."*), `+` YouTube URL pull button, and `⟳` Library rescan trigger.
  - Filter Chips: `All`, `Liked`, `Rediscovered`, `Recent` (switches visible feed cleanly rather than blind auto-play).
  - Quick Mix Grid: `Liked Songs`, `Armin Radio`, `<TimeBucket> Mix` (`View mix` previews curated queue lists before playback).
  - Spotlight & Favorites: Highlighted Radio seed card and liked track list; tapping any track plays it immediately and seeds continuous `RADIO` recommendations.
- **Now Playing (`NowPlayingSheet`)**:
  - Dominant track art tint subtly backlights the top canvas (`extractMutedDominantColor`).
  - Playback controls: `Prev`, `Play/Pause`, `Next`, `Repeat-One`, `Like`, **Queue (`Up Next`)** with direct tap-to-jump (`skipToQueueItem`), and compact **`ⓘ` Algo Explainability trigger**.
  - `TrackReasonDialog`: Shows queue mode, signal breakdown (`Session`, `Time of day`, `Transition flow`, `Long-term affinity`, `Style match`, `Skip penalty`, `Rediscovery` / `LRP fallback`), and feature version (`v2 bliss-rs` vs `v1 metadata`).
- **YouTube Audio Pull Modal (`+` & Android `ACTION_SEND` Share Sheet)**:
  - Accepts single video or playlist URLs (`NewPipeExtractor` chunked HTTP `Range` download into `Music/Armin`, artwork/metadata persisted via `YouTubeMetadataStore`).
  - Displays live item count & percentage bar plus explicit **Cancel / Cut** action (`cancelYouTubeImport`) so downloads abort cleanly mid-stream.
- **Settings (`SettingsDebugScreen`)**:
  - **Listening Time**: Today & 7-day totals rendered in `HealthyGreen` (`#34C77B`) with a 7-day vertical bar chart.
  - **Engine Health**: Completion rate, early-skip rate, 7d unique tracks, `bliss-rs` coverage (`X of Y songs analyzed`) + manual **Analyze Pending Songs** retry trigger.
  - **Taste Backup**: SAF `.json` Export & Import preserving taste vectors, transitions, play events, and track stats.

## 6. System Media Integration
- Single unified notification (`DefaultMediaNotificationProvider`, `ID 1001`, `ic_stat_armin`) bound to `ArminPlaybackService`'s `MediaSession` — keeping OS Quick Settings, lock screen, and Bluetooth controls clean without duplicate notification cards.
