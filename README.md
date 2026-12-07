[Russian](README.ru.md) | **English**

<p align="center">
  <img src="docs/toneshelf-hero.svg" width="640" alt="ToneShelf illustrated logo with a record sleeve">
</p>

<p align="center">An offline music player for Windows, built on PixelPlayerOSS.</p>

<p align="center">
  <a href="https://github.com/Lucky1376/ToneShelf/releases"><img alt="Latest release" src="https://img.shields.io/github/v/release/Lucky1376/ToneShelf?include_prereleases&amp;sort=date&amp;style=for-the-badge&amp;label=Latest%20release&amp;logo=github&amp;color=a68beb"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/releases"><img alt="Downloads" src="https://img.shields.io/github/downloads/Lucky1376/ToneShelf/total?style=for-the-badge&amp;label=Downloads&amp;logo=github&amp;color=d2946d"></a>
  <a href="LICENSE"><img alt="License: GPL-3.0-or-later" src="https://img.shields.io/badge/license-GPL--3.0--or--later-7065ba?style=for-the-badge"></a>
</p>

<p align="center">
  <a href="https://github.com/Lucky1376/ToneShelf/releases">Download for Windows</a>
  ·
  <a href="#features">Features</a>
  ·
  <a href="#updates">Updates</a>
  ·
  <a href="#build-from-source">Build from source</a>
</p>

![ToneShelf on Windows playing Morning Satellites, with a sample album collection and a synchronized lyric above the player](docs/toneshelf-preview.webp)

<p align="center">
  <a href="docs/toneshelf-compact-library.webp"><img src="docs/toneshelf-compact-library.webp" width="38%" alt="Compact ToneShelf window with the track list and mini-player"></a>
  <a href="docs/toneshelf-compact-lyrics.webp"><img src="docs/toneshelf-compact-lyrics.webp" width="38%" alt="Compact ToneShelf window showing synchronized lyrics"></a>
</p>

## Download

The first public preview, **0.1.0**, shipped before in-app updates and profile migration. The screenshots and feature list show the current desktop development build. [Public preview notes](https://github.com/Lucky1376/ToneShelf/releases/tag/ToneShelf-v0.1.0)

The Windows x64 packages include a Java runtime. Choose an installer or the portable ZIP on the [releases page](https://github.com/Lucky1376/ToneShelf/releases).

| Package | How to use it |
| --- | --- |
| EXE setup | Run the graphical installer. |
| MSI package | Install through Windows Installer. |
| Windows x64 ZIP | Extract the entire archive and run `ToneShelf.exe`. |
| Source ZIP | Download the source for that release. |

On first launch, add a folder with music or open a single audio file. ToneShelf indexes your collection locally and plays it offline.

ToneShelf stores the library index, settings and window layout in `%LOCALAPPDATA%\ToneShelf`. On first launch it imports an existing PixelPlayerOSS Desktop profile. Music and earlier downloads stay in their original locations.

To uninstall, close the player and run `Uninstall ToneShelf.exe` next to `ToneShelf.exe` in the installation folder. Windows Installer removes the program and keeps your profile and music.

## Updates

Open **Settings → About → Check for updates**. When GitHub has a newer release, you can read its notes and download the installer. ToneShelf shows the download progress and checks the installer's SHA-256. Select **Install update** to close the player and start setup.

**Notify me about updates on startup** is on by default. You can turn it off in **About** and continue to check manually.

<details>
  <summary>Show the About screen</summary>

  <img src="docs/toneshelf-updates.webp" alt="ToneShelf About screen with the installed version, update status, and startup notification switch">
</details>

## Features

- **Library.** Browse albums in a grid or list, explore an artist's releases by year, and set your own artist photos. Search across titles, albums and artists. Sort tracks, keep favorites, import or export M3U playlists, and see your listening history.
- **Playback.** Start a track directly from the queue or drag to reorder it. Shuffle, repeat, or use a sleep timer. Use gapless playback, crossfade and a ten-band equalizer. Switch audio output from the player or control playback from the Windows media panel.
- **Lyrics and tags.** Follow the current lyric above the player or open the full text. Play synchronized embedded lyrics, LRC or TTML. Edit timing, tags and cover art, or enable LRCLIB search.
- **Windows layout.** Use the side panel in a wide window or the mini-player in a narrow one. Choose a light or dark Material 3 Expressive theme, set an accent color, and minimize to the tray. The interface is available in English, Russian and Simplified Chinese.
- **Your music servers.** Connect to Navidrome or another Subsonic server, or to Jellyfin, for streaming and downloads. Deezer artist photos and MusicBrainz lookups are optional.

## Build from source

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
