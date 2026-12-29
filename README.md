[Русский](README.ru.md) · **English**

<h1 align="center"><img src="docs/toneshelf-hero.svg" width="920" alt="ToneShelf"></h1>
<p align="center"><strong>A Material 3 Expressive music player for Windows, Linux and Android</strong><br>
Play music from your folders, your home server and your favorite services.</p>

<!-- badges:top -->

<p align="center">
  <a href="https://github.com/Lucky1376/ToneShelf/releases/tag/ToneShelf-v1.1.0"><img src="docs/badges/badge-release.svg?v=f22cbd3417c3" alt="Release: 1.1.0"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/releases"><img src="docs/badges/badge-downloads.svg?v=c4911a0f9aa7" alt="Downloads: 126"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/stargazers"><img src="docs/badges/badge-stars.svg?v=23676dcbae34" alt="Stars: 4"></a>
  <a href="LICENSE"><img src="docs/badges/badge-license.svg?v=e01c58b49c59" alt="License: GPL-3.0+"></a>
  <a href="https://lucky1376.github.io/ToneShelf/"><img src="docs/badges/badge-website.svg" alt="Website"></a>
</p>

<!-- /badges:top -->

<p align="center"><a href="https://github.com/Lucky1376/ToneShelf/releases"><strong>Download ToneShelf</strong></a> · <a href="#downloads">Which file do I need?</a> · <a href="#sources">Source code</a></p>

## On your computer

<p align="center">
  <a href="docs/screenshots/1.1.0/desktop-fullscreen-en.webp"><img src="docs/screenshots/1.1.0/desktop-fullscreen-en.webp" width="343" alt="Northern Lights in the full-screen player. Animated artwork on the left and lyrics with the current word highlighted on the right"></a>
  <a href="docs/screenshots/1.1.0/desktop-library-en.webp"><img src="docs/screenshots/1.1.0/desktop-library-en.webp" width="405" alt="Windows album library with Northern Lights playing in the sidebar"></a>
</p>

Put on a favorite song and give the player the whole screen. Press **F11** on your computer. On your phone, open **Player studio** and choose **Stand mode**.<br>
Try **Live cover** on desktop or **Living cover** on Android. The petals in the screenshot above come from the artwork itself. They move with the music.

- **Find a song.** Press **Ctrl+K** and start typing a title or artist. In Settings, change the shortcut or let it open search from other apps.
- **Keep the player in view.** Move the mini-player to your second monitor or float just the current lyric line over other windows.
- **Make F11 your own.** Hold **Ctrl** and scroll over the artwork to resize it. Right-click to change its shape.
- **Build your collection.** Add a music folder. Tracks in your VK Music, JioSaavn and Soulseek download folders also appear in search and on artist pages.

## On your phone

<p align="center"><img src="docs/toneshelf-android-icon.svg" width="116" alt="ToneShelf for Android"></p>

<p align="center">
  <a href="docs/screenshots/1.1.0/android-home-en.webp"><img src="docs/screenshots/1.1.0/android-home-en.webp" width="144" alt="Android home screen with Your Mix and Northern Lights by North in the mini-player"></a>
  <a href="docs/screenshots/1.1.0/android-library-en.webp"><img src="docs/screenshots/1.1.0/android-library-en.webp" width="144" alt="Android library showing albums and their covers in a grid"></a>
  <a href="docs/screenshots/1.1.0/android-player-en.webp"><img src="docs/screenshots/1.1.0/android-player-en.webp" width="148" alt="Android player with flower-shaped artwork and a wavy seek bar"></a>
  <a href="docs/screenshots/1.1.0/android-lyrics-en.webp"><img src="docs/screenshots/1.1.0/android-lyrics-en.webp" width="148" alt="Android lyrics with word-by-word highlighting"></a>
  <a href="docs/screenshots/1.1.0/android-card-en.webp"><img src="docs/screenshots/1.1.0/android-card-en.webp" width="148" alt="Android track card editor with two lines of lyrics and the cover on a light background"></a>
</p>

**Want to send a friend a couple of lines?** Press and hold the first line in the lyrics. Pick up to four lines in the card editor, change the background and resize the artwork. Save the card as a PNG or send it straight to your chat.

Open **Player studio** and try Afterglow and Flower. Afterglow carries part of the picture beyond its edges. Flower picks two colors from the cover for its petals. Adjust how much they move and save your favorite combinations in My styles.

_These screenshots show ToneShelf 1.1.0 on Windows and Android playing the demo track “Northern Lights” by North. Select any image to open it at full size._

## What did you play that day?

Remember what you listened to on the way home from a concert? Open the **listening calendar**, pick the date and play the whole day in order. If you played one song three times on the way home, you'll hear it three times again.

- **Time machine** brings back the music you used to play on repeat.
- **Taste map** shows how your listening habits changed. Your stats also show when you first heard an artist, your personal records and your listening streaks.
- **ToneShelf Wrapped** looks back at your month and year. See which artists you played the most and which albums kept drawing you back.

Stats and Wrapped count local files and music from your personal servers. Plays from music services are excluded, including downloaded tracks when ToneShelf can identify their source.

## Where your music lives

| Source | What you can do in ToneShelf |
| --- | --- |
| Files on your device | Play FLAC, MP3, AAC, M4A, Ogg and WAV. Browse albums, artists, genres and folders. |
| Navidrome, Subsonic and Jellyfin | Connect your server and take music offline for a trip. Choose the quality of Navidrome downloads. |
| Yandex Music | Start My Wave, like songs and build playlists. Full tracks require Yandex Plus. |
| VK Music | Browse your music, playlists and For You recommendations. Playback and downloads depend on what VK makes available. |
| JioSaavn and Soulseek | Play JioSaavn tracks from search or download them. You need a Soulseek account to search and download there. |

<details>
<summary><strong>More about sound, lyrics, playlists and settings</strong></summary>

- **Moments.** Found a solo you love? Mark its start and end on the waveform, name the section and turn on A–B repeat.
- **Sound.** Set up the equalizer for your speakers and headphones. Try gapless playback or crossfade between tracks. Available options depend on your device.
- **Lyrics.** Use embedded lyrics, import LRC or TTML files, or search LRCLIB, BetterLyrics, lrc.red, Paxsenix, KuGou, NetEase and Lyrics.ovh. Word-by-word highlighting works with lyrics that include timestamps for each word.
- **Playlists.** Import M3U files, put on your Daily Mix or make a smart playlist of favorites you haven't heard in a while. You can also connect your own AI provider and preview its picks before saving.
- **Library checkup.** Find possible duplicates, missing covers and files the player can no longer locate. You decide what to fix.
- **Connections.** Choose an HTTP or SOCKS5 proxy for supported requests. On Android you can bypass the proxy automatically while a VPN is active.
- **Android backups.** Export your settings as a `.tnpl` file or import a compatible `.pxpl` archive from PixelPlayerOSS or PixelPlayer.

</details>

<a name="system"></a>
<a name="downloads"></a>

## Which file do I need?

| Platform | Requirements | File on the [releases page](https://github.com/Lucky1376/ToneShelf/releases) |
| --- | --- | --- |
| Windows | Windows 10 or 11, x64, at least 8 GB of RAM | EXE or MSI to install, ZIP for a portable copy |
| Linux | x86-64 (`amd64`) or ARM64 (`arm64`) | DEB for Debian and Ubuntu, RPM for Fedora, AppImage or ZIP |
| Android | Android 11 (API 30) or later | APK for your device architecture, `arm64-v8a` or `armeabi-v7a` |

Linux release checks cover Debian 12, Ubuntu 24.04 LTS and Fedora 44. You'll find checksums in `SHA256SUMS` alongside the downloads.

<a name="sources"></a>

## Credits and source code

**rizza** develops the Windows and Android apps. **velarance** develops the Linux app.<br>
ToneShelf for Android is a fork of [PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS), maintained by **lostf1sh**. The Windows and Linux player was written from scratch, inspired by PixelPlayerOSS. **Aureal** designed the original PixelPlayerOSS mark.

[GPL-3.0-or-later](LICENSE) · [Sources and dependencies](docs/sources.md)

| Platform | Version 1.1.0 | Development | All branches |
| --- | --- | --- | --- |
| Windows | [windows-v1.1.0](https://github.com/Lucky1376/ToneShelf/tree/windows-v1.1.0) | [windows](https://github.com/Lucky1376/ToneShelf/tree/windows) | [Windows branches](https://github.com/Lucky1376/ToneShelf/branches/all?query=windows) |
| Linux | [linux-v1.1.0](https://github.com/Lucky1376/ToneShelf/tree/linux-v1.1.0) | [linux](https://github.com/Lucky1376/ToneShelf/tree/linux) | [Linux branches](https://github.com/Lucky1376/ToneShelf/branches/all?query=linux) |
| Android | [android-1.1.0](https://github.com/Lucky1376/ToneShelf/tree/android-1.1.0) | [android](https://github.com/Lucky1376/ToneShelf/tree/android) | [Android branches](https://github.com/Lucky1376/ToneShelf/branches/all?query=android) |
