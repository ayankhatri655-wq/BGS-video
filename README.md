# BGS Video — Native Android Video & Audio Downloader

A VidMate-inspired Android app built with **Kotlin**, **Jetpack Compose (Material 3)**, and **`youtubedl-android`** (`yt-dlp` + `FFmpeg`).

## Features
- **Link Analysis**: Paste any link or use Android's **Share → BGS Video** to fetch video metadata, thumbnail, creator, and duration.
- **Format & Quality Selection**:
  - **Video (MP4)**: `Best`, `1080p`, `720p`, `480p`, `360p`
  - **Audio (MP3)**: `320 kbps`, `192 kbps`, `128 kbps`
- **Live Download Queue**: Real-time progress bar, ETA, cancellation, and one-tap **Play** / **Delete**.
- **Scoped Storage Ready**: Exports finished media directly to `Downloads/VidDrop` via `MediaStore` (no broad storage permission required on Android 10+).
- **In-App Engine Updater**: Update `yt-dlp` extractors directly from the top app bar.

## Building an APK
- **Android Studio**: Open this repository and click **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
- **GitHub Actions**: Every push to `main` builds and uploads `BGS-Video-debug-apk` via [`.github/workflows/build.yml`](.github/workflows/build.yml).
