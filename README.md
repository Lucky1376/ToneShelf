[Русский](README.ru.md) · **English**

<p align="center">
  <img src="docs/toneshelf-hero.svg" width="640" alt="ToneShelf">
</p>

<!-- badges:top -->

<p align="center">
  <a href="https://github.com/Lucky1376/ToneShelf/releases/tag/ToneShelf-v0.4.0"><img src="docs/badges/badge-release.svg" alt="Release: 0.4.0"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/releases"><img src="docs/badges/badge-downloads.svg" alt="Downloads: 35"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/stargazers"><img src="docs/badges/badge-stars.svg" alt="Stars: 3"></a>
  <a href="LICENSE"><img src="docs/badges/badge-license.svg" alt="License: GPL-3.0+"></a>
</p>

<!-- /badges:top -->

# ToneShelf

A music player for your own collection. Play local files, connect your music server and follow lyrics in time with the track. ToneShelf brings Windows, Linux and Android into one project with an expressive Material 3 interface.

[Releases](https://github.com/Lucky1376/ToneShelf/releases) · [Android README](android/README.md)

## Choose your platform

| Platform | Builds | Source |
| --- | --- | --- |
| Windows | x64 installer and portable ZIP | [Desktop](desktop/) |
| Linux | DEB, RPM, AppImage and portable ZIP for amd64 and arm64 | [Desktop](desktop/) |
| Android | ARM64 and 32-bit ARM APKs for Android 11+. Android is in development | [Android](android/) |

The releases page lists published downloads. Choose an asset for your platform and architecture, and compare its checksum with `SHA256SUMS` when included.

![ToneShelf on Linux with Daily Mix and albums](docs/toneshelf-linux.webp)

## Listen your way

- Play local music and connect servers such as Navidrome, Subsonic or Jellyfin. Browse albums, artists, genres and playlists.
- Follow synced lyrics with word highlighting when the source provides word timestamps. Search supported sources, import lyrics and save them in compatible files.
- Discover tracks with Daily Mix and create playlists with a configured AI provider. The preview lets you review the result before saving.
- Use the relevant online services, downloads and artwork settings for your platform. Android setup, APKs and library backup are covered in the [Android guide](android/README.md).

## Published downloads

<!-- badges:packages -->

| Package | Where to get it |
| --- | --- |
| Windows and Linux | [ToneShelf Releases](https://github.com/Lucky1376/ToneShelf/releases) |

<!-- /badges:packages -->

## Build from source

Install JDK 21. Run the desktop app from the repository root.

```bash
./gradlew -p desktop test
./gradlew -p desktop run
```

On Windows use `gradlew.bat`. On Linux packaging and credentials depend on your distribution and its desktop services. See the [package build](.github/workflows/desktop-build.yml) for the formats prepared by CI.

Android builds from the `android/` directory and uses Android SDK Platform 17. See the [Android release guide](android/docs/toneshelf-android-release.md) for SDK setup, ABI splits and package signing.

## Credits and license

**rizza** maintains Windows and Android. **velarance** maintains Linux. ToneShelf is based on [PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS), maintained upstream by lostf1sh. The original PixelPlayerOSS mark is by Aureal.

ToneShelf is distributed under [GPL-3.0-or-later](LICENSE). Third-party notices are available for [desktop](desktop/THIRD_PARTY_NOTICES.md) and [Android](android/THIRD_PARTY_NOTICES.md).
