# Phase

A clean, lightweight local music player for Android. Organize and play your device's music library offline, with playlists, listening history, and stats stored locally.

- **Website & download:** https://pfjloss.github.io/phase/
- **Latest release:** [Releases](https://github.com/pfjloss/phase/releases/latest)

## Features

- **Local playback:** MP3, FLAC, AAC/M4A, ALAC, WAV/PCM, Opus, and Ogg, with background playback and system media controls.
- **Library & playlists:** Home, History, Artists, Recent Albums, Albums, Songs, and custom playlists (including Favorites) with search and sorting.
- **Playback controls:** Queue management, Play Next, shuffle, repeat / repeat one, sleep timer (countdown or end of song), smooth 1:1 vertical drag-to-dismiss in Now Playing, and a quick heart toggle for Favorites.
- **Interface & themes:** System, Light, Dark, and OLED Dark themes with 5 accent colors, ambient backgrounds, translucent bars, dynamic palette from album art, haptic feedback toggle, configurable animation levels, and an optional launch animation (Android 12+).
- **Language selector (Android 13+):** Switch between **System**, **English**, and **Español** directly from Settings with a smooth, theme-aware fade transition.
- **Audio & metadata:** Source format and sample rate indicator (FLAC/PCM), high-res floating-point PCM output when supported by the device, local monthly and all-time listening stats, file sharing, and reversible metadata editing without modifying audio files.

## Requirements

- Android 10 or later (API 29).
- `arm64-v8a` or `x86_64` architecture.
- No internet connection required and no internet permission requested.

## Installation

1. Download [`Phase-1.0.0.apk`](https://github.com/pfjloss/phase/releases/download/v1.0.0/Phase-1.0.0.apk) (`5.3 MB`) from [Phase 1.0.0](https://github.com/pfjloss/phase/releases/tag/v1.0.0) or via the [website](https://pfjloss.github.io/phase/).
2. Open the APK on your device and allow installation from that source if Android prompts you.
3. Confirm the installation.

**Verify download (optional):**
- **SHA-256:** `985573b21a4698a75867f177b28d04edc111e24fd36cab57086ef9a78d2825c2`

## Build from source

Requirements (from `build.gradle`):
- **JDK:** 17
- **Android SDK:** `compileSdk 37` (minor API level 1), `minSdk 29`, `targetSdk 35`
- **Build stack:** Gradle wrapper (`./gradlew`), Android Gradle Plugin `9.3.1`, Kotlin `2.4.21`, KSP `2.3.16`

Build a debug APK:

```bash
./gradlew assembleDebug
```

Prebuilt native libraries (`src/main/jniLibs/{arm64-v8a,x86_64}/libqueue.so`) are included. To rebuild them from `queue.rs`, install Rust with `rustup`, add the `aarch64-linux-android` and `x86_64-linux-android` targets, and run:

```bash
bash native.sh
```

Note: release signing keys are not included in this repository. A locally signed build cannot update an APK signed with a different key.

## License

Phase is licensed under the **GNU General Public License v3.0 (GPLv3)**. See [LICENSE](LICENSE) for details.

### Third-party notices
- **Inter** font (`src/main/res/font/inter.ttf`) — Copyright 2020 The Inter Project Authors, licensed under the **SIL Open Font License 1.1** (`src/main/assets/Inter-OFL.txt`).

## Support

To report bugs or suggest features, open an issue in this repository.
