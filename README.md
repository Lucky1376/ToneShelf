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
  <a href="#build-from-source">Build from source</a>
</p>

<img src="docs/toneshelf-preview.webp" alt="ToneShelf on Windows with a sample album collection and the Now Playing panel">

## Download

The Windows x64 release includes its own Java runtime. Open [GitHub Releases](https://github.com/Lucky1376/ToneShelf/releases) and choose a package.

| File | How to use it |
| --- | --- |
| `ToneShelf-0.1.0.exe` | Run the graphical installer. |
| `ToneShelf-0.1.0.msi` | Install through Windows Installer. |
| `ToneShelf-0.1.0-windows-x64.zip` | Extract the entire folder and run `ToneShelf.exe` inside it. |
| `ToneShelf-0.1.0-source.zip` | Download the source used for the release. |

On first launch, add a folder with music or open a single audio file. ToneShelf indexes your collection locally and plays it offline.

If you're migrating from PixelPlayerOSS Desktop, close the player before running the installer. ToneShelf uses the existing profile at `%LOCALAPPDATA%\PixelPlayerOSS\Desktop`. It contains the library index, settings and window layout. Your music files stay in the folders you added.

To uninstall, close the player and run `Uninstall ToneShelf.exe` next to `ToneShelf.exe` in the installation folder. Windows Installer removes the program and keeps your profile and music.

## Features

- **Library.** Browse albums in a grid or a list. Find tracks, albums and artists by combining terms from different fields. Keep favorites, import or export M3U playlists, and see your listening history.
- **Playback.** Arrange the queue, shuffle or repeat, and set a sleep timer. Use gapless playback, crossfade and a ten-band equalizer. Pause, resume and skip from the Windows media panel.
- **Lyrics and tags.** Follow synchronized embedded lyrics, LRC or TTML. Edit timing and tags, change cover art, and search LRCLIB when you enable it.
- **Appearance.** Material 3 Expressive, light and dark themes, colors from album covers, and custom artist photos.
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
