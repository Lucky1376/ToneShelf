[Русский](README.ru.md) · **English**

# ToneShelf for Windows

Developer guide for the `windows-v1.1.0` branch. The desktop project uses Kotlin/JVM, Compose Multiplatform, SQLite and FFmpeg.

## Run and test

Install JDK 21 and run these commands from the repository root.

```powershell
.\gradlew.bat -p desktop run
.\gradlew.bat -p desktop test
.\gradlew.bat -p desktop test --tests '*StandaloneDownloadsTest'
```

Gradle resolves media dependencies for development. Check packaging on Windows x64 and use the normal application launch to review UI changes.

## Code map

| Path | Purpose |
| --- | --- |
| [`ui/`](desktop/src/main/kotlin/pixelplayer/desktop/ui/) | Compose screens, theme, player, lists and dialogs. |
| [`PlayerModel.kt`](desktop/src/main/kotlin/pixelplayer/desktop/PlayerModel.kt) | Library, queue, playback and coordination between screens and services. |
| [`online/`](desktop/src/main/kotlin/pixelplayer/desktop/online/) | Media servers, lyrics, online sources and downloads. |
| [`platform/`](desktop/src/main/kotlin/pixelplayer/desktop/platform/) | Credential storage and OS integration. |
| [`src/test/`](desktop/src/test/) | Logic, downloads, server and update tests. |

## Packaging

```powershell
.\gradlew.bat -p desktop "-PwixToolsetDir=C:\path\to\WiX" packageExe packageMsi packagePortableZip
```

EXE and MSI packaging needs WiX 3.14.1 in CI. Use `packagePortableZip` for the portable build. CI options and artifact names are in the [workflow](.github/workflows/desktop-build.yml).

## Release checks

- Toggle lyrics and the queue during playback. In **F11**, check cover scaling, word timing and **Esc**.
- Enable search from other apps, minimize to the tray and type right after pressing **Ctrl+K**. Move the mini-player to another monitor and resize it.
- Enable click-through for floating lyrics. Check that the underlying window gets the click, then turn it off in Appearance.

The profile lives in `%LOCALAPPDATA%\ToneShelf`. Use `--profile=<path>` for isolated test data. Keep the shared EXE and MSI `windowsUpgradeCode` in [build.gradle.kts](desktop/build.gradle.kts) stable. The [installer upgrade test](.github/scripts/check_windows_upgrade.ps1) runs only on a disposable Windows machine in Actions.

[Changes](CHANGELOG.md) · [Download](https://github.com/Lucky1376/ToneShelf/releases/latest) · [All platforms](https://github.com/Lucky1376/ToneShelf/tree/toneshelf)

## Contributing

Use the BMad ticket when project tasks are available in your checkout. Exercise the affected flow in the application and include the relevant test results in your PR. For shared code, list each platform you checked.

Maintained by **rizza**. [License](LICENSE) · [Third-party notices](desktop/THIRD_PARTY_NOTICES.md)
