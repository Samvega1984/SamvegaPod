# SamvegaPod

[![Checks](https://github.com/Samvega1984/SamvegaPod/actions/workflows/checks.yml/badge.svg?branch=samvegapod)](https://github.com/Samvega1984/SamvegaPod/actions/workflows/checks.yml?query=branch%3Asamvegapod)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

<p align="center">
  <img src="ui/common/src/main/res/drawable-nodpi/teaser.png" alt="SamvegaPod banner" width="600">
</p>

SamvegaPod is an independent, customized fork of [AntennaPod](https://github.com/AntennaPod/AntennaPod), the open-source podcast manager for Android.

## What's Different in SamvegaPod

### Branding & Identity
- Independent app identity (`com.samvegapod.app`) with custom SamvegaPod app icon, banner, and splash screen.
- Minimum supported Android version: Android 7.0 (API 24).

### Modern Touchscreen UI & Interactions
- **Hold-and-drag subscription reordering:** Reorder subscribed podcasts in both grid and list views with persistent `Custom order` support.
- **Floating Material 3 mini-player:** Rounded card layout with quick Fast-Forward button, horizontal swipe gestures (swipe left to fast-forward, swipe right to rewind), and tactile haptic feedback.
- **Modernized full audio player:** Bottom-sheet drag handle, `Player | Show notes` segmented toggle synced with `ViewPager2`, circular Material 3 Play/Pause button, and a thumb-zone quick-action bar (Chapters, Sleep Timer, Transcript, Share).
- **Refreshed Subscriptions screen:** Quick-control chips (Sort, Filter, Grid/List toggle, Badges), rounded `MaterialCardView` tiles with `8dp` gutters, pill unread badges, and Material 3 bottom-sheet single-choice pickers for Sort and Counters.
- **Improved touch targets & haptics:** Wider queue drag handles (`32dp`) and tactile haptic feedback across playback controls, chapter scrubbing, drag-and-drop reordering, and swipe thresholds.

### Playback, Audio & Productivity Features
- **Audio enhancements & scope toggle:** Global Volume Boost and Voice Boost EQ with a Global / This-podcast scope toggle in the playback speed & audio controls dialog.
- **Chapter-aware sleep timer:** Support for `End of chapter` / chapter count sleep timers plus quick duration presets (`15m`, `30m`, `45m`, `60m`, `End of episode`).
- **Chapter auto-skip & navigation:** Automatically skip chapters matching comma-separated keywords (e.g., Sponsor, Ad, Outro), and optionally long-press skip buttons to jump between chapters.
- **In-transcript search:** Search within transcripts with match navigation.
- **Home Favorites section:** Quick access to favorited episodes directly from the Home screen.

### Upgraded Android Auto Experience
- **Customizable navigation & browsing:** Configurable start screen/tab order (with a 4-tab limit hint), optional grouped **Home** tab (**Continue listening**, **Up next**, **Latest unplayed**), browsable **Current episode chapters**, optional **Group subscriptions by tag**, custom podcast ordering with one-tap **Copy phone custom order**, grid/list layout toggle, live browse refreshes, and native progress/download badges.
- **Dedicated Now Playing controls & Up Next queue:** Independently configurable Android Auto Now Playing buttons (Speed, Favorite/Unfavorite, Previous/Next Chapter, Voice Boost toggle, Skip Episode, Sleep Timer), live active chapter title in Now Playing metadata, and a native **Up Next** queue timeline for Android Auto's Now Playing queue drawer.
- **Car Audio Profile & connectivity:** Auto-enable Voice Boost EQ and optional car-specific Volume Boost when connected to Android Auto (restored automatically on disconnect), automatic feed refresh on connect (15-minute cooldown), offline-safe Glide-cached `ArtworkContentProvider` with browse/search pagination, seamless mobile streaming bypass, configurable unqueued episode tap behavior (`Play now & add to top of queue`), and automatic transient stream retry on network dropouts.
- **Voice & steering-wheel controls:** Expanded voice assistant compatibility for Google Gemini, Google Assistant, and Android Auto with `MEDIA_PLAY_FROM_SEARCH` and `ACTION_SEARCH` activity routing, modern `shortcuts.xml` App Actions capabilities (`PLAY_MEDIA`, `GET_THING`, `OPEN_APP_FEATURE`), `LibraryParams` root hint routing (`recent`, `suggested`, `offline`), natural-language & fuzzy subscribed-podcast matching, structured media extras (`MEDIA_TITLE`, `MEDIA_ALBUM`, `MEDIA_ARTIST`, `MEDIA_PLAYLIST`, `MEDIA_FOCUS`), queue/unplayed resume fallback, in-app search fallback for unsubscribed podcasts, and **Next/Previous chapter** remapping options for hardware/steering-wheel buttons.

### Stability & Upstream Bug Fixes
- Focused fixes across chapter image caching and stream cleanup, HTTP proxy transfer-lifecycle and Range request consistency, transcript parsing/viewer resilience, sleep timer edge cases, search debouncing/clearing, and queue handling.
- Upstream AntennaPod fixes including lazy audio-effect initialization (#8937), Glide image-resizer temp-file cleanup (#9059), automatic feed refresh interval checks (#8928), chapter navigation guards while chapters load (#8904), and auto-download include/minimal-duration filter logic (#7411).
- Additional crash and reliability hardening for auto-download cache bounds, chapter/seekbar bounds and division-by-zero guards, Android Auto preference live-sync timing, word-boundary chapter auto-skip matching, late-loaded chapter sleep-timer resolution, and RxJava/transcript/player/Fragment/Activity lifecycle null-safety.

## Building SamvegaPod

### Prerequisites
- JDK 21
- Android SDK with `compileSdk 36` (`minSdk 24`, `targetSdk 36`)

### Common Commands
Build a debug APK:

```bash
./gradlew :app:assemblePlayDebug
```

Run unit tests:

```bash
./gradlew :app:testPlayDebugUnitTest
```

Run style checks, lint, and SpotBugs:

```bash
./gradlew checkstyle lint
./gradlew :app:spotbugsPlayDebug
```

Build a signed release App Bundle (requires release signing properties):

```bash
./gradlew :app:bundlePlayRelease
```

## License & Attribution

SamvegaPod is based on **AntennaPod** and is licensed under the **GNU General Public License v3.0 (GPL-3.0)**. You can find the full license text in the [LICENSE](LICENSE) file.

All credit for the original application goes to the [AntennaPod project](https://github.com/AntennaPod/AntennaPod) and its [contributors](CONTRIBUTORS.md). Note that SamvegaPod is an independent fork and is not supported by the AntennaPod team. Please report any issues with this fork on the [SamvegaPod issue tracker](https://github.com/Samvega1984/SamvegaPod/issues).

## Privacy

See the [Privacy Policy](PRIVACY.md) for details on how SamvegaPod handles data and network requests.
