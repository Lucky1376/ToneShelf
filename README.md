[Русский](README.ru.md) · **English**

# ToneShelf for Linux

Developer guide for the `linux-v1.1.0` branch. Maintained by **velarance**.

[Download for Linux](https://github.com/Lucky1376/ToneShelf/releases/latest) · [Changes](CHANGELOG.md) · [All platforms](https://github.com/Lucky1376/ToneShelf/tree/toneshelf)

## Build from source

Clone the `linux-v1.1.0` branch on amd64 or arm64 with JDK 21.

```bash
git clone --branch linux-v1.1.0 https://github.com/Lucky1376/ToneShelf.git
cd ToneShelf
./gradlew -p desktop test
./gradlew -p desktop run
./gradlew -p desktop packagePortableZip
```

The outputs are under `desktop/build/compose/binaries/main/`. The desktop module uses Kotlin/JVM, Compose Multiplatform, FFmpeg and SQLite.

## Code and release checks

- [platform/](desktop/src/main/kotlin/pixelplayer/desktop/platform/) handles X11, Hyprland, the Wayland portal and MPRIS. Test **Ctrl+K** from the tray and verify the binding is released on exit. Keep **Ctrl+M** for minimizing to the tray.
- In [ui/](desktop/src/main/kotlin/pixelplayer/desktop/ui/), test **F11** on a second monitor and move floating windows between displays at different scales. Check the system media position during A–B repeat.
- [GitHub Actions](.github/workflows/desktop-build.yml) runs tests in a D-Bus session with GNOME Keyring. The [packaging script](.github/scripts/package_linux.sh) prepares DEB, RPM, ZIP and AppImage builds for both architectures. Include your desktop session and architecture in test reports.

<details>
<summary>Installation, updates and Linux controls</summary>

## Download

Linux packages for amd64 and arm64 are available on the [release page](https://github.com/Lucky1376/ToneShelf/releases/latest). Each release includes `SHA256SUMS`. All Linux packages include the Java runtime and FFmpeg.

| Package | How to use it |
| --- | --- |
| DEB | Install with APT on Debian or Ubuntu. |
| RPM | Install with DNF on Fedora. |
| ZIP | Extract the archive and run `ToneShelf/bin/ToneShelf`. |
| AppImage | Make the file executable and run it. Use `--appimage-extract-and-run` if FUSE is unavailable. |

Choose **amd64** for Intel or AMD PCs and **arm64** for 64-bit ARM. In AppImage filenames these are **x86_64** and **aarch64**.

Use your desktop settings to select an audio device. For the tray icon, use a panel that supports StatusNotifierItem and choose **Settings → Appearance → Minimize window → To the system tray**. Press **Ctrl+M** to minimize the player. For saved credentials, enable a Secret Service provider and install `secret-tool` (`libsecret-tools` on Debian or Ubuntu and `libsecret` on Fedora or Arch).

## Updates

Open **Settings → About → Check for updates** to find and download a compatible stable update. You can also enable startup notifications there. Open a verified DEB or RPM in the system installer or use the displayed APT or DNF command. For ZIP, open the download folder and extract the archive to a folder of your choice.

For AppImage, choose **Run new version**. ToneShelf saves the new AppImage under its versioned release filename and keeps the previous file available for rollback. If you manage your own launcher, update it to the new path shown in About.

If you are using `0.5.0-linux.4`, download and install or extract the first compatible stable build with the updater manually. Keep your user profile to retain your library and settings. It is stored in `$XDG_DATA_HOME/toneshelf`, which defaults to `~/.local/share/toneshelf`. [GitHub Releases](https://github.com/Lucky1376/ToneShelf/releases)

## Features

### Controls in Linux 1.1.0

- Press **Ctrl+K** in ToneShelf to find a track, open settings or view **ToneShelf Wrapped**. You can change the search shortcut. **Ctrl+M** is reserved for the tray.
- To search from another app or the tray, turn on **Settings → Appearance → Quick search → Open from other apps**. On X11 and Lua-based Hyprland, ToneShelf reserves the shortcut until you quit. Other Wayland desktops need a GlobalShortcuts portal and may ask you to confirm the binding.
- During playback, type **Floating mini player** or **Floating lyric line** in Quick search. Press **F11** to open the full-screen player with its visualizer and **Esc** to return.
- Drag an edge or corner to resize a floating window. If it saved an oversized layout, reset its size in **Settings → Appearance**. With multiple monitors, floating windows and Quick search use an opaque theme background so they stay responsive when moved between screens.
- In **Settings → Appearance → Second screen**, choose a monitor and click **Open second screen**. On Hyprland, the list includes the connector names reported by XWayland. Press **Esc** to close the full-screen player.
- To sign in to VK Music and Yandex Music, install the embedded Chromium browser when prompted. Clicking through floating lyrics is available only on Windows.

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

</details>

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
