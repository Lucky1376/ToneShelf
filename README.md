[Русский](README.ru.md) · **English**

<p align="center">
  <img src="docs/toneshelf-hero.svg" width="920" alt="ToneShelf banner">
</p>

<h1 align="center">ToneShelf</h1>
<p align="center">A Material 3 Expressive music library and player for Windows, Linux and Android.</p>

<!-- badges:top -->

<p align="center">
  <a href="https://github.com/Lucky1376/ToneShelf/releases/tag/ToneShelf-v1.0.0"><img src="docs/badges/badge-release.svg?v=6f08764e1971" alt="Release: 1.0.0"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/releases"><img src="docs/badges/badge-downloads.svg?v=968801f8fc5b" alt="Downloads: 66"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/stargazers"><img src="docs/badges/badge-stars.svg?v=23676dcbae34" alt="Stars: 4"></a>
  <a href="LICENSE"><img src="docs/badges/badge-license.svg?v=e01c58b49c59" alt="License: GPL-3.0+"></a>
</p>

<!-- /badges:top -->

<p align="center"><a href="https://github.com/Lucky1376/ToneShelf/releases">Browse releases</a> · <a href="#system">System requirements</a></p>

## Desktop

<p>Screenshots were taken on Windows.</p>

<p align="center">
  <a href="docs/toneshelf-preview.webp"><img src="docs/toneshelf-preview.webp" width="405" alt="Windows · home and player" title="Windows · home and player"></a>
  <a href="docs/toneshelf-artists.webp"><img src="docs/toneshelf-artists.webp" width="405" alt="Windows · artists" title="Windows · artists"></a>
</p>

<p align="center">Home and player　 /　 Artists</p>

<p align="center">
  <a href="docs/toneshelf-lyrics.webp"><img src="docs/toneshelf-lyrics.webp" width="405" alt="Desktop · synchronized lyrics" title="Desktop · synchronized lyrics"></a>
  <a href="docs/toneshelf-player.webp"><img src="docs/toneshelf-player.webp" width="405" alt="Desktop · full-window player" title="Desktop · full-window player"></a>
</p>

<p align="center">Synchronized lyrics　 /　 Full-window player</p>

<p align="center">
  <a href="docs/toneshelf-playlists.webp"><img src="docs/toneshelf-playlists.webp" width="405" alt="Desktop · playlists" title="Desktop · playlists"></a>
  <a href="docs/toneshelf-genres.webp"><img src="docs/toneshelf-genres.webp" width="405" alt="Desktop · genres" title="Desktop · genres"></a>
</p>

<p align="center">Playlists　 /　 Genres</p>

## Android

<p align="center"><img src="docs/toneshelf-android-icon.svg" width="96" alt="ToneShelf adaptive Android icon"></p>

<p align="center">
  <a href="docs/screenshots/android-home-en.webp"><img src="docs/screenshots/android-home-en.webp" width="218" alt="Android · Daily Mix" title="Android · Daily Mix"></a>
  <a href="docs/screenshots/android-player-en.webp"><img src="docs/screenshots/android-player-en.webp" width="218" alt="Android · Player" title="Android · Player"></a>
  <a href="docs/screenshots/android-lyrics-en.webp"><img src="docs/screenshots/android-lyrics-en.webp" width="218" alt="Android · Word-by-word lyrics" title="Android · Word-by-word lyrics"></a>
</p>

<p align="center">Daily Mix　 /　 Player　 /　 Word-by-word lyrics</p>

<p align="center">
  <a href="docs/screenshots/android-ai-playlist-en.webp"><img src="docs/screenshots/android-ai-playlist-en.webp" width="218" alt="Android · AI playlist" title="Android · AI playlist"></a>
  <a href="docs/screenshots/android-lyrics-search-en.webp"><img src="docs/screenshots/android-lyrics-search-en.webp" width="218" alt="Android · Lyrics search" title="Android · Lyrics search"></a>
  <a href="docs/screenshots/android-navidrome-en.webp"><img src="docs/screenshots/android-navidrome-en.webp" width="218" alt="Android · Navidrome" title="Android · Navidrome"></a>
</p>

<p align="center">AI playlist　 /　 Lyrics search　 /　 Navidrome</p>

## Features

### Design and controls

- **Material 3 Expressive.** For fans of Material Design 3. Colors can follow album artwork or the system theme. Customize the accent, light and dark themes, and player appearance.
- **Motion.** Animated screen and artwork transitions, responsive controls, a wavy progress bar, and word-by-word highlighting.
- **Player layouts.** The desktop app has large and compact player views with a lyrics widget. On Android, the mini-player expands to full screen, and you can also enable a compact lyrics widget above the artwork.

### Playback and audio

- Play local MP3, FLAC, AAC, Ogg, WAV and M4A files. Manage your queue, repeat, shuffle and sleep timer.
- Adjust the equalizer, crossfade and gapless transitions. Available audio output modes depend on the platform and device.

### Library, mixes and playlists

- Browse by album, artist, genre and folder. Save favorites and see listening history and stats.
- Listen to Daily Mix based on your history and make playlists by hand. Import M3U playlists and choose artist photo sources including Deezer and Wikimedia.
- Connect an AI provider with your own endpoint, select a model and save prompts. ToneShelf can compose a playlist or Daily Mix from your library and let you review it before saving.

### Lyrics

- Read embedded lyrics and import LRC and TTML. Choose from seven online sources, including LRCLIB and BetterLyrics. You can enable multiple sources and save the match you want.
- Follow smooth line or word highlighting when the corresponding timestamps are available. Animated notes mark intros and long instrumental breaks.
- Adjust text size, alignment, blur, and sync offset. Write saved lyrics into supported audio files.

### Online services and downloads

- **VK Music.** On Windows and Linux, connect your VK account to browse your library and playlists, search, play, and download music. It will also be available on Android in the future.
- **Navidrome, Subsonic, and Jellyfin.** Connect your music server, sync its catalog, and save supported tracks for offline playback. You can choose the audio quality for Navidrome downloads. Navidrome plays count toward listening history and stats and can influence Daily Mix.
- **JioSaavn and Soulseek.** Play JioSaavn tracks from search, add them to the queue, or download them. Soulseek supports search and downloads and requires an account. On desktop you can create a Soulseek account in the app and choose download folders.
- **Alternative connection.** If a service is unavailable through your usual connection, configure a SOCKS5 or HTTP proxy for supported requests. On Android, you can configure ToneShelf to bypass the proxy while a VPN is active.

### Settings and backups

- Customize appearance, audio, lyrics sources, art, download folders, and connected accounts. On Android, you can export settings as `.tnpl` and import compatible `.pxpl` archives from PixelPlayerOSS or PixelPlayer.

<a name="system"></a>

## System requirements

| Platform | OS version and architecture |
| --- | --- |
| Windows | Windows 10 or 11, x64, with at least 8 GB of RAM. |
| Linux | x86-64 (`amd64`) or ARM64 (`arm64`). The release workflow includes checks on Debian 12, Ubuntu 24.04 LTS, and Fedora 44. |
| Android | Android 11 (API 30) or later. Choose the APK for your device architecture (`arm64-v8a` or `armeabi-v7a`). |

<a name="downloads"></a>

## Installation

Download the version for your system from the releases page. The page also lists file checksums. [Download ToneShelf](https://github.com/Lucky1376/ToneShelf/releases)

## Credits, license, and source

The authors are **rizza** (Windows and Android) and **velarance** (Linux). ToneShelf for Android is a fork of PixelPlayerOSS, maintained by lostf1sh. The Windows and Linux versions of ToneShelf were written from scratch, inspired by PixelPlayerOSS. Aureal designed the original PixelPlayerOSS mark. [PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS)

ToneShelf is distributed under GPL-3.0-or-later. [License](LICENSE) · [Source documentation](docs/sources.md)

### For developers

- **Windows** · [Development branch](https://github.com/Lucky1376/ToneShelf/tree/windows) · [1.0.0](https://github.com/Lucky1376/ToneShelf/tree/windows-v1.0.0) · [Branches Windows](https://github.com/Lucky1376/ToneShelf/branches/all?query=windows)
- **Linux** · [Development branch](https://github.com/Lucky1376/ToneShelf/tree/linux) · [1.0.0](https://github.com/Lucky1376/ToneShelf/tree/linux-v1.0.0) · [Branches Linux](https://github.com/Lucky1376/ToneShelf/branches/all?query=linux)
- **Android** · [Development branch](https://github.com/Lucky1376/ToneShelf/tree/android) · [1.0.0](https://github.com/Lucky1376/ToneShelf/tree/android-1.0.0) · [Branches Android](https://github.com/Lucky1376/ToneShelf/branches/all?query=android)
