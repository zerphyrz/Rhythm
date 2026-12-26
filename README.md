<div align="center">

<img src="assets/icon.png" alt="ZeroMix" width="140">

# ZeroMix

**Your Music, Your Mix.** A local music player for Android with a studio-style speed changer.

[![API Level](https://img.shields.io/badge/API-26%2B-4285f4?style=flat-square&logo=android&logoColor=white)](https://android-arsenal.com/api?level=26)
[![License](https://img.shields.io/badge/License-GPL_v3-4285f4?style=flat-square)](docs/LICENSE)

</div>

ZeroMix is based on [Rhythm](https://github.com/cromaguy/Rhythm) by Anjishnu Nandi (Team ChromaHub). It keeps Rhythm's
player, lyrics, equalizer and library engine, and adds a new interface and a new tempo, pitch and loop engine.

## Speed changer

Open it from the side menu or from the player.

| Control | Range | Notes |
| :--- | :--- | :--- |
| **Tempo** | 25% to 300% | Changes the speed and leaves the pitch alone. |
| **Pitch** | -12 to +12 semitones | Changes the key and leaves the speed alone. |
| **Loop** | A (start) to B (finish) | Set both points on the waveform. The jump from B back to A has no gap. |

Tempo and pitch are processed by [Signalsmith Stretch](https://github.com/Signalsmith-Audio/signalsmith-stretch) in
native code. On devices whose processor type has no native build (32-bit x86), ZeroMix uses Android's Sonic processor.

## Interface

- Home, Songs, Albums, Playlists and Artists tabs, with a search bar and a side menu
- Folder browsing, sorting, and grids that adapt to phones and tablets
- Light and dark themes, a pure black option, and your own accent and highlight colours

## Audio

- Opus, FLAC, ALAC, WAV, AIFF, MP3, AAC, OGG Vorbis, DSD and more
- Gapless playback, crossfade and ReplayGain
- 10-band equalizer with AutoEQ headphone profiles
- Synced lyrics and home screen widgets

Tags of Opus files can be read but not edited.

## Build

You need JDK 17 or newer, the Android SDK and the Android NDK.

```bash
./gradlew :app:assembleGithubDebug
```

The APKs are written to `app/build/outputs/apk/github/debug/`. More detail is in [Build Variants](docs/BUILD_VARIANTS.md).

ZeroMix has its own application ID (`io.github.zerphyrz.zeromix`), so it installs next to Rhythm and does not replace it.

## 🛠 Technology Stack

Built with modern tools and clean architecture:

* **UI & Design:** Jetpack Compose, Material 3, Glance Widgets, Coil, AndroidX Palette.
* **Audio Engine:** Media3 ExoPlayer, Signalsmith Stretch, FFmpeg Decoder, JAudioTagger.
* **Architecture:** MVVM + Clean Architecture, 100% Kotlin, Kotlin Coroutines + Flow.
* **Data & Network:** Room + SQLite, Retrofit, OkHttp, Gson.
* **Build & Management:** AGP, Kotlin, WorkManager, LeakCanary.

## 🏆 Credits

**Original Rhythm developer and architect:** [Anjishnu Nandi](https://github.com/cromaguy)

**Huge Thanks To:**
* [Izzy](https://github.com/IzzySoft) - IzzyOnDroid repository management
* [linsui](https://github.com/linsui) & [Licaon_Kter](https://github.com/licaon-kter) - F-Droid repository management
* [theovilardo](https://github.com/theovilardo) - Guide & PixelPlayer's Lead Dev
* [Nick](https://github.com/nift4) - Guide & Gramophone's Maintainer
* [Alex](https://github.com/Paxsenix0) - Lyrically API's Lead Dev
* [vivi](https://github.com/vivizzz007) - Guide & Lead Developer of Vivi Music
* The **Google Material Design Team**, **AOSP**, **JetBrains**, and the fantastic **Open Source Community**.
* [Signalsmith Audio](https://github.com/Signalsmith-Audio) - Signalsmith Stretch (MIT)

You can support the original developer on [Ko-fi](https://ko-fi.com/anjishnunandi).

## License

[GNU General Public License v3.0](docs/LICENSE). Original work © 2024-2026 Anjishnu Nandi and the Rhythm contributors.
