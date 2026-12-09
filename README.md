<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="112" height="112" alt="MikuSongsTracker app icon" />
</p>

<h1 align="center">MikuSongsTracker</h1>

<p align="center">
  Offline-first Android listening stats and annual Wrapped for your local MP3/FLAC library and every music player on your phone.
</p>

<p align="center">
  <a href="https://github.com/zuraruldev/MusicLocalWrapped/releases/latest">
    <img src="https://img.shields.io/github/v/release/zuraruldev/MusicLocalWrapped?label=Download%20APK&color=39C5BB&style=for-the-badge" alt="Download latest APK" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-GPL--3.0-005048?style=for-the-badge" alt="GPL-3.0 License" />
  </a>
  <a href="https://trakteer.id/zuraadev">
    <img src="https://img.shields.io/badge/Trakteer-Support%20zuraadev-BE1E2D?style=for-the-badge" alt="Support on Trakteer" />
  </a>
</p>

<p align="center">
  <img src="app/src/main/res/drawable/uwu_banner_sheet.webp" width="720" alt="MikuSongsTracker banner artwork" />
</p>

---

Streaming services give you a year-end Wrapped, while folders of downloaded MP3s, FLAC rips, Vocaloid singles, and anime OSTs get nothing. MikuSongsTracker watches Android's active media sessions locally on your device, counts real listens across local players and streaming apps alike, and builds your own mid-December Wrapped slides and shareable `1080x1920` poster.

No accounts. No cloud sync. No analytics SDKs. Everything lives in a local SQLite database on your phone.

## Preview

<p align="center">
  <img src="docs/screenshots/home.jpg" width="200" alt="Home screen showing Miku banner, monthly stats, and Explore Stats menu" />
  <img src="docs/screenshots/top-songs.jpg" width="200" alt="Top Songs ranked list with local cover art and app filter chips" />
  <img src="docs/screenshots/wrapped.jpg" width="200" alt="Wrapped tab showing current year banner and archive" />
  <img src="docs/screenshots/wrapped-poster.jpg" width="200" alt="Exported 1080x1920 Wrapped poster PNG" />
</p>

## What it does

- **Tracks local players and streaming apps together:** Reads standard Android media sessions from offline players (OPPO Music Player, Musicolet, Poweramp, Oto Music, VLC, Retro Music) alongside Spotify, YouTube Music, SoundCloud, and others. Pick exactly which apps count in Settings.
- **Counts real listens, not accidental skips:** A track is logged once you listen to at least half of it or 30 seconds, with an optional duration cap (15 / 20 / 30 min) to filter out podcasts and long mixes.
- **Today, Month, and Year views:** Inspect total hours, song counts, Top 100 songs, Top 100 artists and albums, and listening share per music app. Delete single mistakes or hide tracks and artists from future counting.
- **Automatic yearly archives:** When January 1 arrives, the new year starts fresh while previous years stay archived under the Years tab so you can browse past stats or replay older Wrappeds anytime.
- **December 15 Wrapped + `1080x1920` poster:** Opens a 5-slide listening recap using your tracks' real cover art (with high-resolution embedded tag extraction for local MP3/FLAC files) and exports a Miku-themed summary poster PNG to `Pictures/MikuSongsTracker`. You can also enable early preview in Settings to inspect the current year anytime.
- **Portable `.zip` backup and restore:** Export your play history, settings, tracked apps, ignore list, and cached cover art to a single `.zip` via Android's document picker and restore it on a new phone without duplicates.
- **MikuRay dark-teal look:** Dark `#0E1513` surfaces, `#39C5BB` / `#82D5C8` accents, scalloped badges, grouped cards, and a toggleable 30fps constellation particle banner that pauses automatically in the background and respects Android reduced motion.

## Download and install

### Direct APK (GitHub Releases)

1. Open the [Releases](https://github.com/zuraruldev/MusicLocalWrapped/releases) page.
2. Download `MikuSongsTracker-vX.Y.Z.apk` directly (Android 8.0 / API 26 or newer).
3. Tap the APK to install. You can verify the file hash against the attached `SHA256SUMS.txt`.

### Automatic updates with Obtainium

If you use [Obtainium](https://github.com/ImranR98/Obtainium):
1. Tap **Add App** and paste `https://github.com/zuraruldev/MusicLocalWrapped`.
2. Obtainium will detect the signed APK from GitHub Releases and notify you whenever a new version ships.

### Note on Google Play Protect

Because MikuSongsTracker is distributed directly outside the Play Store with an independent open-source signing key, Android may display a one-time **"Play Protect doesn't recognize this app's developer"** or **"Scan app"** dialog when you install early releases. Every official release APK is built transparently from this repository via GitHub Actions with verifiable `SHA256SUMS.txt` checksums and contains no closed-source binaries.

## Keeping background tracking reliable

Android OEM battery savers can kill background notification listeners unless you exempt the app once after installing:

1. **Notification Access (required):** Grant in the Home setup card or **Settings > Tracking & Reliability > Notification Access**.
2. **Battery Optimization (recommended):** Set MikuSongsTracker to **Unrestricted** / **Don't optimize**.
3. **OPPO / Realme (ColorOS) & Xiaomi (MIUI / HyperOS):** Enable **Auto-launch / Autostart** and lock the app in Recents if tracking stops after long idle periods. You can also turn on **Disconnect Warning** or **Quiet Persistent Status Notification** inside Settings.

## Permissions

Every permission in [`AndroidManifest.xml`](app/src/main/AndroidManifest.xml) exists for one specific feature:

| Permission | Required? | Purpose |
|---|---|---|
| Notification Access (`BIND_NOTIFICATION_LISTENER_SERVICE`) | Yes | Reads active media playback metadata (title, artist, album, app package) locally on-device. Does not read or store chat messages. |
| `READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE` (API <= 32) | Optional | Reads high-resolution embedded cover art directly from local MP3/FLAC files via `MediaMetadataRetriever`. |
| `INTERNET` | Optional | Fetches missing album cover URLs when a streaming player passes an `https://` artwork URI instead of an inline bitmap. No user data or listening history is ever sent. |
| `POST_NOTIFICATIONS` | Optional | Only used if you enable Disconnect Warning or the quiet persistent keep-alive notification on Android 13+. |
| `RECEIVE_BOOT_COMPLETED` | Automatic | Re-schedules the local disconnect health watchdog after a phone reboot. |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Opt-in | Backs the optional silent status notification for aggressive OEM battery savers. |

## Support the developer

MikuSongsTracker is free and open source under GPL-3.0. If it earns a spot on your home screen and you want to support development from Indonesia (QRIS, GoPay, OVO, DANA, ShopeePay, or local bank transfer):

<p>
  <a href="https://trakteer.id/zuraadev">
    <img src="https://img.shields.io/badge/Trakteer-Treat%20zuraadev-BE1E2D?style=for-the-badge" alt="Support zuraadev on Trakteer" />
  </a>
</p>

## Build from source

Requires JDK 17 and Android SDK 35.

```bash
# Run all unit tests
./gradlew :app:testDebugUnitTest

# Build a debug APK
./gradlew :app:assembleDebug

# Build a minified release APK (unsigned unless local signing credentials are configured)
./gradlew :app:assembleRelease
```

## Credits and license

- Licensed under the **GNU General Public License v3.0 (GPL-3.0)**. See [LICENSE](LICENSE).
- Dark Miku-teal Material 3 palette and select Hatsune Miku UI assets adapted from [MikuRay](https://github.com/HatsuneMikuUwU/MikuRay) (GPL-3.0). No V2Ray, Xray, proxy, or VPN code or permissions are included. See [CREDITS.md](CREDITS.md) for full asset attribution.
- Hatsune Miku is a character and trademark of Crypton Future Media, Inc. Visual assets are included strictly for non-commercial open-source distribution.
