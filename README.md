# TV Native Player

Native Android TV player project using Kotlin, Jetpack Compose for TV, Media3/ExoPlayer and OkHttp. The project is configured for Android 14 (`targetSdk = 34`) and builds only the `armeabi-v7a` ABI.

## Requirements

- JDK 17
- Android SDK Platform 37 and Build Tools installed
- Gradle 9.6.0 (the included `gradlew` bootstrap script downloads the pinned distribution)
- Android TV device or emulator, API 26+

## Build

Linux/macOS:

```bash
chmod +x ./gradlew
./gradlew :app:assembleDebug
```

Windows:

```bat
gradlew.bat :app:assembleDebug
```

APK output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

The GitHub Actions workflow builds and tests the debug APK on pushes and pull requests. A manual workflow run also publishes the APK and SHA-256 checksum to GitHub Releases.

## Test

```bash
./gradlew :app:testDebugUnitTest
```

## ADB install

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell monkey -p com.tvplayer.nativeplayer 1
```

## Notes

- `armeabi-v7a` is enforced with `ndk.abiFilters`.
- The player selects HLS or progressive playback from the declared media MIME type; direct `.mp4`/`.m4v` and `.mkv` URLs use progressive playback with the appropriate MP4 or Matroska MIME type.
- MPEG-TS response sniffing checks sync bytes at offsets 0 and 188, accepts a terminal 188-byte single-packet segment, rejects mostly printable text responses, and does not rely on a URL suffix or CDN MIME label.
- Player settings are exposed through a `StateFlow` so the TV UI remains synchronized with persisted settings.
- Optional CinemaScope ambient glow samples the playback surface at low resolution, and night-audio DSP and video shader presets are off unless selected.
- The QR web remote is available only while the app is running on the local network. Its session URL contains a random access token; API commands require that token.
- HLS segment prewarming is limited to three upcoming segments, two concurrent requests, and a per-host cooldown.
- The activity pauses playback when it moves to the background; the Compose player clears its surface when disposed. The resolver uses a fresh in-memory CookieJar per resolve operation; resolver cookies are not passed to the playback client or persisted to disk.
- The player root only participates in focus navigation while the OSD and quick settings are hidden. The launch screen keeps the URL field out of D-pad focus until editing is explicitly entered, and applies IME insets so controls remain visible when a software keyboard opens.
- The HTML extractor accepts both `src` and lazy-loaded `data-src`, normalizes escaped JavaScript slashes and `&amp;`, prioritizes known player hosts, and filters common advertising/analytics iframe hosts. The resolver tries remaining embed candidates in order.
- The HTTP resolver does not attempt to defeat anti-bot challenges. When a site blocks automated HTTP access, the app reports the challenge instead of bypassing it.
- Use only media URLs and services that you are authorized to access. This project does not grant rights to any third-party content.
- The default entry screen is prefilled with the sample episode URL supplied in the project brief; replace it with a media URL you are authorized to access.
- The APK targets Android 14 (`targetSdk = 34`) and supports ARMv7 (`armeabi-v7a`).
