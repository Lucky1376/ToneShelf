[Русский](README.ru.md) · **English**

# ToneShelf for Linux

Developer guide for the `linux-v0.5.0` branch. The desktop project uses Kotlin/JVM, Compose Multiplatform, SQLite and FFmpeg.

## Run and test

Install JDK 21 and run these commands from the repository root.

```bash
./gradlew -p desktop run
./gradlew -p desktop test
./gradlew -p desktop test --tests '*StandaloneDownloadsTest'
```

Account storage relies on a running Secret Service provider and `secret-tool`. Linux CI starts DBus and GNOME Keyring for storage tests. System dependencies and setup are in the [workflow](.github/workflows/desktop-build.yml).

## Code map

| Path | Purpose |
| --- | --- |
| [`ui/`](desktop/src/main/kotlin/pixelplayer/desktop/ui/) | Compose screens, theme, player, lists and dialogs. |
| [`PlayerModel.kt`](desktop/src/main/kotlin/pixelplayer/desktop/PlayerModel.kt) | Library, queue, playback and coordination between screens and services. |
| [`online/`](desktop/src/main/kotlin/pixelplayer/desktop/online/) | Media servers, lyrics, online sources and downloads. |
| [`platform/`](desktop/src/main/kotlin/pixelplayer/desktop/platform/) | Credential storage and OS integration. |
| [`src/test/`](desktop/src/test/) | Logic, downloads, server and update tests. |

## Packaging

```bash
./gradlew -p desktop createDistributable
./gradlew -p desktop packagePortableZip
```

Gradle creates the application image and portable archive. The [Linux packaging script](.github/scripts/package_linux.sh) prepares DEB, RPM and AppImage builds. CI runs on native amd64 and arm64 runners.

## Contributing

Use the BMad ticket when project tasks are available in your checkout. Exercise the affected flow in the application and include the relevant test results in your PR. For shared code, list each platform you checked.

Maintained by **velarance**. [License](LICENSE) · [Third-party notices](desktop/THIRD_PARTY_NOTICES.md)
