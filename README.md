[Russian](README.ru.md) | **English**

<p align="center">
  <img src="docs/toneshelf-hero.svg" width="640" alt="ToneShelf illustrated logo with a record sleeve">
</p>

<p align="center">A music player for your local collection and music servers on Linux, built on PixelPlayerOSS.</p>

[Download for Linux](#download) · [All releases](https://github.com/Lucky1376/ToneShelf/releases)

![ToneShelf on Linux with Daily Mix and albums from a demo library](docs/toneshelf-linux.webp)

## Download

[Preview 0.5.0-linux.4](https://github.com/Lucky1376/ToneShelf/releases/tag/ToneShelf-v0.5.0-linux.4) · [SHA256SUMS](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/SHA256SUMS)

Choose **amd64** for Intel or AMD PCs and **arm64** for 64-bit ARM. In AppImage filenames these are **x86_64** and **aarch64**. All packages include the Java runtime and FFmpeg.

| Package | amd64 | arm64 | How to use it |
| --- | --- | --- | --- |
| DEB | [amd64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-debian-amd64.deb) | [arm64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-debian-arm64.deb) | Install with APT on Debian or Ubuntu. |
| RPM | [amd64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-fedora-amd64.rpm) | [arm64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-fedora-arm64.rpm) | Install with DNF on Fedora. |
| ZIP | [amd64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-linux-amd64.zip) | [arm64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-linux-arm64.zip) | Extract the archive and run `ToneShelf/bin/ToneShelf`. |
| AppImage | [amd64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-x86_64.AppImage) | [arm64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-aarch64.AppImage) | Make the file executable and run it. Use `--appimage-extract-and-run` if FUSE is unavailable. |

Use your desktop settings to select an audio device. For the tray icon, use a panel that supports StatusNotifierItem and choose **Settings → Appearance → Minimize window → To the system tray**. Press **Ctrl+M** to minimize the player. For saved credentials, enable a Secret Service provider and install `secret-tool` (`libsecret-tools` on Debian or Ubuntu and `libsecret` on Fedora or Arch).

## Updates

Close ToneShelf and install or extract the new package from Releases. Keep your user profile to retain the library and settings. ToneShelf stores the profile in `$XDG_DATA_HOME/toneshelf`, which defaults to `~/.local/share/toneshelf`.

## Features

### Home and library

- Start or shuffle the **Daily Mix** from Home. Its collage uses five album covers. With an AI provider configured, you can optionally generate today's mix from your library.
- Browse artists, playlists and genres as cards or lists. Play or shuffle directly from a playlist card or its detail page. Cards show a collage of track covers and a short artist list. You can also import or export M3U playlists.
- Explore releases by year. Set your own artist image or choose Deezer or MusicBrainz–Wikimedia Commons as a photo source.

### Playback and lyrics

- Put the player on either side of the window, switch to the full-window player or resize to use the mini-player. The main and compact controls animate when pressed. Drag the cover sideways and release to change tracks. Use gapless playback, crossfade, a ten-band equalizer and system audio output.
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

Clone the `linux-v0.5.0` branch on amd64 or arm64 with JDK 21.

```bash
git clone --branch linux-v0.5.0 https://github.com/Lucky1376/ToneShelf.git
cd ToneShelf
./gradlew -p desktop test
./gradlew -p desktop run
./gradlew -p desktop packagePortableZip
```

The outputs are under `desktop/build/compose/binaries/main/`. The desktop module uses Kotlin/JVM, Compose Multiplatform, FFmpeg and SQLite.

## License and credits

ToneShelf is a fork of PixelPlayerOSS, maintained upstream by lostf1sh. Aureal designed the original PixelPlayerOSS logo. [Upstream project](https://github.com/PixelPlayerHQ/PixelPlayerOSS) · [lostf1sh](https://github.com/lostf1sh) · [Aureal](https://github.com/NPSummers)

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
