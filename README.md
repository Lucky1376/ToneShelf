[Русский](README.ru.md) · **English**

<p align="center">
  <img src="docs/toneshelf-hero.svg" width="920" alt="ToneShelf banner">
</p>

<h1 align="center">ToneShelf</h1>
<p align="center">A Material 3 Expressive music library and player for Windows, Linux and Android.</p>

<!-- badges:top -->
<p align="center">
  <a href="https://github.com/Lucky1376/ToneShelf/releases/latest"><img src="https://raw.githubusercontent.com/Lucky1376/ToneShelf/windows/docs/badges/badge-release.svg" height="32" alt="Latest release"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/releases"><img src="https://raw.githubusercontent.com/Lucky1376/ToneShelf/windows/docs/badges/badge-downloads.svg" height="32" alt="Downloads"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/stargazers"><img src="https://raw.githubusercontent.com/Lucky1376/ToneShelf/windows/docs/badges/badge-stars.svg" height="32" alt="Stars"></a>
  <a href="LICENSE"><img src="https://raw.githubusercontent.com/Lucky1376/ToneShelf/windows/docs/badges/badge-license.svg" height="32" alt="License"></a>
</p>
<!-- /badges:top -->

<p align="center"><a href="https://github.com/Lucky1376/ToneShelf/releases">Browse releases</a> · <a href="#downloads">Choose a platform</a></p>

## Windows and Linux

<p align="center">
  <a href="docs/toneshelf-preview.webp"><img src="docs/toneshelf-preview.webp" width="405" alt="Windows · home and player" title="Windows · home and player"></a>
  <a href="docs/toneshelf-linux.webp"><img src="docs/toneshelf-linux.webp" width="405" alt="Linux · home and library" title="Linux · home and library"></a>
</p>

<p align="center">Windows · home and player　 /　 Linux · library</p>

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
  <a href="docs/screenshots/android-home.webp"><img src="docs/screenshots/android-home.webp" width="218" alt="Android · Daily Mix" title="Android · Daily Mix"></a>
  <a href="docs/screenshots/android-player.webp"><img src="docs/screenshots/android-player.webp" width="218" alt="Android · full player" title="Android · full player"></a>
  <a href="docs/screenshots/android-lyrics.webp"><img src="docs/screenshots/android-lyrics.webp" width="218" alt="Android · lyrics" title="Android · lyrics"></a>
</p>

<p align="center">Daily Mix　 /　 Player　 /　 Synchronized lyrics</p>

<p align="center">
  <a href="docs/screenshots/android-ai-playlist.webp"><img src="docs/screenshots/android-ai-playlist.webp" width="218" alt="Android · AI playlist" title="Android · AI playlist"></a>
  <a href="docs/screenshots/android-lyrics-settings.webp"><img src="docs/screenshots/android-lyrics-settings.webp" width="218" alt="Android · lyrics settings" title="Android · lyrics settings"></a>
  <a href="docs/screenshots/android-proxy.webp"><img src="docs/screenshots/android-proxy.webp" width="218" alt="Android · alternative connection" title="Android · alternative connection"></a>
</p>

<p align="center">AI playlist　 /　 Lyrics settings　 /　 Alternative connection</p>

## Features

### Design and controls

- **Material 3 Expressive.** Colors follow the album art or your system theme. Customize the accent, light and dark themes, and player appearance.
- **Motion.** Animated screen and artwork transitions, responsive controls, a wavy progress bar and word-by-word highlighting.
- **Player layouts.** Desktop offers large and compact player views. On Android the mini-player expands to a full-screen view with an optional lyrics panel above the artwork.

### Playback and audio

- Play local MP3, FLAC, AAC, Ogg, WAV and M4A files. Manage your queue, repeat, shuffle and sleep timer.
- Adjust the equalizer, crossfade and gapless transitions. Available audio output modes depend on the platform and device.

### Library, mixes and playlists

- Browse by album, artist, genre and folder. Save favorites and see listening history and stats.
- Listen to Daily Mix based on your history and make playlists by hand. Import M3U playlists and choose artist photo sources including Deezer and Wikimedia.
- Connect an AI provider with your own endpoint, select a model and save prompts. ToneShelf can compose a playlist or Daily Mix from your library and let you review it before saving.

### Lyrics

- Read embedded lyrics or import LRC and TTML. Select multiple online sources such as LRCLIB, Better Lyrics or Kugou and pick the right match.
- Follow line and word highlighting when timestamps are available. Animated notes mark intros and long instrumental breaks.
- Adjust text size, alignment, blur and sync offset. Write saved lyrics into supported audio files.

### Online services and downloads

- **VK Music on Windows and Linux.** Connect your account and listen to your music from VK in ToneShelf.
- **Navidrome, Subsonic and Jellyfin.** Connect your own music server and save supported tracks for offline playback.
- **JioSaavn and Soulseek.** Search from the app. Queue and download JioSaavn tracks and choose where downloads go.
- **Alternative connection.** Choose SOCKS5 or HTTP for supported requests. On Android, you can bypass the alternative connection while a VPN is active.

### Settings and backups

- Customize appearance, audio, lyrics sources, art, download folders and connected accounts. Android supports `.tnpl` backups and can import compatible `.pxpl` backups.

<a name="downloads"></a>

## Choose a build

| Platform | Which file to use |
| --- | --- |
| Windows | Use the x64 installer or portable ZIP. |
| Linux | Choose amd64 or arm64, then DEB, RPM, AppImage or ZIP. |
| Android | Android 11 or later. Most current phones use the arm64-v8a APK. Android is in prerelease development. |

Packages and checksums are listed on each published release page. [ToneShelf releases](https://github.com/Lucky1376/ToneShelf/releases)

## Credits, license and source

**rizza** maintains Windows and Android. **velarance** maintains Linux. ToneShelf is based on PixelPlayerOSS, maintained by lostf1sh. Aureal designed the original PixelPlayerOSS mark. [PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS)

ToneShelf is distributed under GPL-3.0-or-later. [License](LICENSE) · [Source documentation](docs/sources.md)

### For developers

- **Windows** · [Release branch](https://github.com/Lucky1376/ToneShelf/tree/windows) · [Windows branches](https://github.com/Lucky1376/ToneShelf/branches/all?query=windows)
- **Linux** · [Linux release branches](https://github.com/Lucky1376/ToneShelf/branches/all?query=linux)
- **Android** · [Android release branches](https://github.com/Lucky1376/ToneShelf/branches/all?query=android) · [Developer guide](android/README.md)
