<div align="center">
  <img src="docs/logo.png" alt="Meso Link Logo" width="92" height="92" />
  <h1>Meso Link</h1>
  <p><strong>Modern Android Video & Audio Downloader</strong></p>
  <p>
    <a href="https://github.com/soumen-akash/meso-link/releases/download/v2.3.0/MesoLink-2.3.0-arm64-v8a.apk">
      <img src="https://img.shields.io/badge/Download%20APK%20(arm64)-v2.3.0%20%C2%B7%2055.1%20MB-5B4EFF?style=for-the-badge&logo=android&logoColor=white" alt="Download arm64 APK" />
    </a>
    <a href="https://github.com/soumen-akash/meso-link/releases/latest">
      <img src="https://img.shields.io/badge/Releases-Latest-0891B2?style=for-the-badge" alt="Latest Release" />
    </a>
    <img src="https://img.shields.io/badge/Android-7.0%2B-7C6CFF?style=for-the-badge" alt="Android 7.0+" />
  </p>
  <br />
  <img src="docs/screenshots/meso-link-showcase.jpg" alt="Meso Link App Showcase" width="100%" />
</div>

<br />

**Meso Link** is a native Android app for downloading social media videos and extracting audio tracks from links, built with Kotlin, Jetpack Compose, Media3 ExoPlayer, and `yt-dlp` + `FFmpeg`.

---

## Screenshots

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/home-screen.jpg" alt="Home Screen" width="280" /><br />
      <sub><b>Home & Auto Platform Detection</b></sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/download-options.jpg" alt="Download Options Popup" width="280" /><br />
      <sub><b>Format, Quality & Save Location Sheet</b></sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/downloads-progress.jpg" alt="Downloads Queue & ETA" width="280" /><br />
      <sub><b>Live Download Progress & Time Left (ETA)</b></sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/library-player.jpg" alt="Library & Built-In Player" width="280" /><br />
      <sub><b>Separate Video/Audio Library & Built-In Player</b></sub>
    </td>
  </tr>
</table>

---

## Features

- **Global Link Paste & Auto Platform Detection**
  - Paste any link on the Home screen or share directly from other apps (`ACTION_SEND`).
  - Smart clipboard link banner automatically spots copied video URLs when opening the app.
  - Resolves shortened & share URLs (such as Facebook `/share/` and `fb.watch`, Instagram `/share/`, `vm.tiktok.com`, `t.co`, `threads.com`, and `t.snapchat.com`) and identifies the platform and media type.
- **Supported Platforms**
  - YouTube (Videos, Shorts, Music)
  - Instagram (Reels, Stories, Posts)
  - Facebook (Videos, Reels, Stories, Watch)
  - TikTok, Threads, X / Twitter, Snapchat (Spotlight, Stories)
  - Reddit, Pinterest, Vimeo, Twitch, SoundCloud, and general web video links
- **Format, Resolution & Duration Sheet**
  - Skeleton shimmer loading preview while resolving video metadata, thumbnail, and duration.
  - **Quick Save Best MP4 Now** button to start downloading immediately without waiting.
  - Selectable video formats (**MP4**, **WebM**, **MKV**) and resolutions (**Best Quality**, **4K 2160p**, **2K 1440p**, **1080p Full HD**, **720p HD**, **480p**, **360p**) with estimated file sizes.
  - Automatic universal **H.264 + AAC** optimization for MP4 downloads so videos play smoothly across Android apps and galleries.
- **Audio Extraction**
  - Convert any video link directly to audio (**MP3 320k / 192k / 128k**, **M4A Original**, or **OPUS**).
  - Optional cover image and metadata embedding from the source video thumbnail.
- **Real-Time Progress Bar & Time Remaining (ETA)**
  - Live download percentage, transfer speed (`MB/s`), stage status, and estimated time left (`ETA`).
  - Runs cleanly in the background using an Android `ForegroundService` (`dataSync`) with live notification progress and cancellation controls.
- **Flexible Save Locations**
  - **Downloads** (`Downloads/MesoLink`)
  - **Movies & Music** (`Movies/MesoLink` for video, `Music/MesoLink` for audio)
  - **Custom Folder** via Android's Storage Access Framework (`OpenDocumentTree`)
- **Separate Video & Audio Library + Built-In Players**
  - Dedicated **Videos** and **Audio** tabs with counts, instant search, and responsive phone/tablet grid layout.
  - Built-in **Media3 ExoPlayer** video dialog (`1x / 1.5x / 2x` speed, mute toggle, seek bar, and automatic FFmpeg compatibility fallback) and modal **Audio Player** with artwork and `±10s` skip controls.
  - Share saved files or open them in external apps anytime.
- **Adaptive Glassmorphic UI & Performance**
  - Clean **Auto / Dark / Light** glassmorphism with smooth spring animations, skeleton shimmer loaders, and custom adaptive launcher icon.
  - Memory-capped thumbnail cache (`LruCache`) with `onTrimMemory` eviction and automatic staging cache cleanup.

---

## Download & Install

1. Download the APK matching your phone from the [Releases page](https://github.com/soumen-akash/meso-link/releases/latest):
   - **Most Android phones (64-bit, Android 8–15)**: **[MesoLink-2.3.0-arm64-v8a.apk](https://github.com/soumen-akash/meso-link/releases/download/v2.3.0/MesoLink-2.3.0-arm64-v8a.apk)** (`~55.1 MB`)
   - **Older 32-bit Android phones**: **[MesoLink-2.3.0-armeabi-v7a.apk](https://github.com/soumen-akash/meso-link/releases/download/v2.3.0/MesoLink-2.3.0-armeabi-v7a.apk)** (`~48.8 MB`)
2. Open the APK on your Android device and allow installation from your browser/file manager when prompted.

---

## Tech Stack & Project Structure

- **UI**: Kotlin, Jetpack Compose (Material 3), adaptive glassmorphic theme (`ui/theme`, `ui/components`, `ui/screens`)
- **Playback**: AndroidX Media3 `ExoPlayer` & `PlayerView` (`1.3.1`)
- **Media Extraction & Processing**: Multi-engine resolver combining `NewPipeExtractor` (`v0.26.1`), `OkHttp` (`4.12.0`), `Jsoup` (`1.18.3` / `1.22.1`), `youtubedl-android` (`0.18.1` with bundled `yt-dlp 2026.12.12`, `FFmpeg`, QuickJS), and native platform extractors (`NewPipeEngine.kt`, `PlatformExtractors.kt`, `UrlResolver.kt`, `FFmpegHelper.kt`, `MediaEngine.kt`)
- **Storage & Background Tasks**: `MediaStore` / SAF (`StorageRouter.kt`), `ForegroundService` (`DownloadForegroundService.kt`)

---

## Build & Test

Requires **Android SDK 34**, **Java 17+**, and **Gradle 8.7+**:

```bash
gradle :app:testDebugUnitTest :app:assembleRelease
```

The split release APKs are generated under:
`app/build/outputs/apk/release/` (`app-arm64-v8a-release.apk` & `app-armeabi-v7a-release.apk`)
