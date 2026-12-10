[Russian](README.ru.md) | **English**

<p align="center">
  <img src="docs/toneshelf-hero.svg" width="640" alt="ToneShelf illustrated logo with a record sleeve">
</p>

<p align="center">A music player for your local collection and music servers on Windows and Linux, built on PixelPlayerOSS.</p>

<!-- badges:top -->

<p align="center">
  <a href="https://github.com/Lucky1376/ToneShelf/releases/tag/ToneShelf-v0.4.0"><img src="docs/badges/badge-release.svg" alt="Release: 0.4.0"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/releases"><img src="docs/badges/badge-downloads.svg" alt="Downloads: 33"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/stargazers"><img src="docs/badges/badge-stars.svg" alt="Stars: 3"></a>
  <a href="LICENSE"><img src="docs/badges/badge-license.svg" alt="License: GPL-3.0+"></a>
</p>

<!-- /badges:top -->

<p align="center">
  <a href="https://github.com/Lucky1376/ToneShelf/releases">Download for Windows</a>
  ·
  <a href="#linux">Download for Linux</a>
  ·
  <a href="#gallery">Gallery</a>
  ·
  <a href="#features">Features</a>
  ·
  <a href="#updates">Updates</a>
  ·
  <a href="#build-from-source">Build from source</a>
</p>

![ToneShelf 0.4.0 Home with the Daily Mix collage, recently played tracks and the updated Now Playing panel](docs/toneshelf-preview.webp)

## Gallery

| Playlists | Genres |
| :---: | :---: |
| <a href="docs/toneshelf-playlists.webp"><img src="docs/toneshelf-playlists.webp" width="420" alt="Six playlist cards with cover collages, artist names, and play and shuffle buttons"></a> | <a href="docs/toneshelf-genres.webp"><img src="docs/toneshelf-genres.webp" width="420" alt="Eight genre tiles with color gradients and angled record covers"></a> |

| Artists | Synchronized lyrics |
| :---: | :---: |
| <a href="docs/toneshelf-artists.webp"><img src="docs/toneshelf-artists.webp" width="420" alt="Eight artist cards with circular, scalloped and rounded artwork"></a> | <a href="docs/toneshelf-lyrics.webp"><img src="docs/toneshelf-lyrics.webp" width="420" alt="Full-window synchronized lyrics with the active line in focus"></a> |

<details>
  <summary>Full-window and compact player</summary>

<p align="center">
  <a href="docs/toneshelf-player.webp"><img src="docs/toneshelf-player.webp" width="840" alt="Full-window player with album art, a wavy seek bar and the updated playback controls"></a>
</p>

<p align="center">
  <a href="docs/toneshelf-compact-player.webp"><img src="docs/toneshelf-compact-player.webp" width="38%" alt="Compact ToneShelf Home with the Daily Mix and updated mini-player"></a>
  <a href="docs/toneshelf-compact-lyrics.webp"><img src="docs/toneshelf-compact-lyrics.webp" width="38%" alt="Compact ToneShelf window showing synchronized lyrics"></a>
</p>

</details>

## Download

### Windows

The Windows x64 packages include a Java runtime. To update an existing installation, close ToneShelf and run the new EXE or MSI. The current public downloads are listed below. [Releases](https://github.com/Lucky1376/ToneShelf/releases)

<!-- badges:packages -->

| Package | How to use it |
| --- | --- |
| <a href="https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.4.0/ToneShelf-0.4.0.exe"><img src="docs/badges/badge-exe.svg" alt="EXE: 2"></a> | Run the graphical installer. |
| <a href="https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.4.0/ToneShelf-0.4.0.msi"><img src="docs/badges/badge-msi.svg" alt="MSI: 1"></a> | Install through Windows Installer. |
| <a href="https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.4.0/ToneShelf-0.4.0-windows-x64.zip"><img src="docs/badges/badge-zip.svg" alt="Portable ZIP: 1"></a> | Extract the entire archive and run `ToneShelf.exe`. |
| [Source ZIP](https://github.com/Lucky1376/ToneShelf/releases/tag/ToneShelf-v0.4.0) | Download the source for that release. |

<!-- /badges:packages -->

On first launch, add a folder with music or open a single audio file. ToneShelf indexes your collection locally and plays it offline.

ToneShelf stores the library index, settings and window layout in `%LOCALAPPDATA%\ToneShelf`. On first launch it imports an existing PixelPlayerOSS Desktop profile. Music and earlier downloads stay in their original locations.

To uninstall, close the player and run `Uninstall ToneShelf.exe` next to `ToneShelf.exe` in the installation folder. Windows Installer removes the program and keeps your profile and music.

### Linux

Choose **amd64** on Intel or AMD PCs and **arm64** on 64-bit ARM. In AppImage filenames these are **x86_64** and **aarch64**. Every Linux package includes Java and FFmpeg. [Releases](https://github.com/Lucky1376/ToneShelf/releases)

| Package | How to use it |
| --- | --- |
| DEB | Install through APT on Debian or Ubuntu. |
| RPM | Install through DNF on Fedora. |
| ZIP | Extract the whole archive and run `ToneShelf/bin/ToneShelf`. |
| AppImage | Mark the file executable and run it. Use `--appimage-extract-and-run` when FUSE is unavailable. |

Use your desktop settings to select an audio device. For the tray icon, use a panel that supports StatusNotifierItem and choose **Settings → Appearance → Minimize window → To the system tray**. Press **Ctrl+M** to minimize the player. For saved credentials, enable a Secret Service provider and install `secret-tool` (`libsecret-tools` on Debian or Ubuntu and `libsecret` on Fedora or Arch).

## Updates

On Windows, open **Settings → About → Check for updates**. When GitHub has a newer release, you can read its notes and download the installer. ToneShelf shows the download progress and checks the installer's SHA-256. Select **Install update** to close the player and start setup.

**Notify me about updates on startup** is on by default. You can turn it off in **About** and continue to check manually.

On Linux, close ToneShelf and install or extract the new package from Releases. Keep your user profile to retain the library and settings.

## Features

### Home and library

- Start or shuffle the **Daily Mix** from Home. Its collage uses five album covers. With an AI provider configured, you can optionally generate today's mix from your library.
- Browse artists, playlists and genres as cards or lists. Play or shuffle directly from a playlist card or its detail page. Cards show a collage of track covers and a short artist list. You can also import or export M3U playlists.
- Explore releases by year. Set your own artist image or choose Deezer or MusicBrainz–Wikimedia Commons as a photo source.

### Playback and lyrics

- Put the player on either side of the window, switch to the full-window player or resize to use the mini-player. The main and compact controls animate when pressed. Drag the cover sideways and release to change tracks. Use gapless playback, crossfade, a ten-band equalizer and Windows audio output selection.
- Search up to seven lyrics sources. Choose providers individually and see which have finished, where each result came from and whether it has timing. Open embedded lyrics, LRC and TTML, edit timings, or write saved lyrics to supported audio files in one pass.
- Hold **Ctrl** and scroll over the lyrics to resize them. Choose how close stronger blur starts and whether the small record spins. Animated notes appear during the intro and instrumental gaps identified by timed lyrics.

### Online search

- Search your library, Soulseek and JioSaavn from the same screen. Enable each service separately and use **Ctrl + mouse wheel** to resize search results.
- Play JioSaavn results as a queue, see when a track buffers and download it from the player. Cover art in search has its own switch.
- Choose download folders in **Settings → Online services**. Soulseek and JioSaavn can use a SOCKS5 or HTTP proxy.

### Music servers and AI playlists

- Stream or download from Navidrome, Subsonic and Jellyfin. Local music and the library index are available offline.
- Build a playlist from a description using local tracks and tracks indexed from your servers. Choose OpenAI or an OpenAI-compatible connection and set the endpoint, model, timeout and system prompt. Save your own prompts or use a preset. Web search is optional and requires a model and endpoint that support the Responses API `web_search` tool.
- The playlist dialog shows the selected destination and data types before you send the request. Detailed mode can include up to 2,400 characters of saved or embedded lyrics **per track**. Economy mode selects a smaller group of candidates and omits the lyrics.

ToneShelf uses a Material 3 Expressive theme with light and dark modes, custom accents and tray controls. The interface is available in English, Russian and Simplified Chinese.

## Build from source

### Windows

Clone the `windows` branch and run the Gradle wrapper on Windows x64 with JDK 21. The `main` branch holds the upstream Android project and its history.

```powershell
git clone --branch windows https://github.com/Lucky1376/ToneShelf.git
cd ToneShelf
.\gradlew.bat -p desktop test
.\gradlew.bat -p desktop run
```

For distribution packages, use WiX Toolset 3.14.1. Pass the directory containing `candle.exe` and `light.exe` as `-PwixToolsetDir`. [WiX releases](https://github.com/wixtoolset/wix3/releases/tag/wix3141rtm)

```powershell
.\gradlew.bat -p desktop "-PwixToolsetDir=C:\tools\wix" packagePortableZip packageExe packageMsi
```

### Linux

Run the Gradle wrapper on amd64 or arm64 with JDK 21.

```bash
./gradlew -p desktop test
./gradlew -p desktop run
./gradlew -p desktop packagePortableZip
```

The outputs are under `desktop/build/compose/binaries/main/`. The desktop module uses Kotlin/JVM, Compose Multiplatform, FFmpeg and SQLite.

## License and credits

ToneShelf is a Windows fork of PixelPlayerOSS, maintained upstream by lostf1sh. Aureal designed the original PixelPlayerOSS logo. [Upstream project](https://github.com/PixelPlayerHQ/PixelPlayerOSS) · [lostf1sh](https://github.com/lostf1sh) · [Aureal](https://github.com/NPSummers)

The project is distributed under the GNU General Public License, version 3 or later (`GPL-3.0-or-later`). [License](LICENSE) · [Third-party notices](desktop/THIRD_PARTY_NOTICES.md)

```
PixelPlayerOSS
Copyright (C) 2026 Theo Vilardo

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program.  If not, see <https://www.gnu.org/licenses/>.
```
