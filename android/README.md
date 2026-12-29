[Русский](README.ru.md) · **English**

<p align="center">
  <img src="assets/toneshelf-android-icon.svg" width="104" alt="ToneShelf app icon for Android">
</p>

# ToneShelf for Android

Developer guide for `android/` in [the combined ToneShelf project](../README.md). The app uses the `org.toneshelf` package ID and requires Android 11 (API 30) or later. It is built with Kotlin, Compose Material 3 Expressive, Media3, Room, and Hilt.

## Set up the environment

Install JDK 21, the Android 17 SDK platform (`platforms;android-37.0`), and Build Tools 36.0.0. Open the Android project directory in Android Studio. In the shared `toneshelf` branch, the project is under `android/`. On Windows, use `gradlew.bat` in place of `./gradlew`.

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:connectedDebugAndroidTest
```

The last command requires a connected phone or emulator. The APK is written to `app/build/outputs/apk/debug/`.

### Build a separate APK for a test phone

```bash
./gradlew :app:assembleDebug -Ptoneshelf.pixelQa=true -Ppixelplayer.enableAbiSplits=true
```

Choose the APK for your device architecture. The QA option uses the separate package ID `org.toneshelf.qa` and disables debugging. Use the standard debug build if you need a debugger.

To compare two players on one phone, add `-Ptoneshelf.studioQa=true` to the QA command. It builds `org.toneshelf.qa.studio`. Both QA variants install alongside the release.

## Where to make changes

| Area | Where to start |
| --- | --- |
| Screens, settings, and library | [presentation/screens](app/src/main/java/org/toneshelf/presentation/screens/) |
| Player, mini widget, and lyrics | [presentation/components](app/src/main/java/org/toneshelf/presentation/components/) |
| Online providers and lyrics search history | [LyricsRepositoryImpl.kt](app/src/main/java/org/toneshelf/data/repository/LyricsRepositoryImpl.kt) |
| Playlist and mix generation | [AiMix.kt](app/src/main/java/org/toneshelf/data/playlist/AiMix.kt) |
| `.tnpl` and `.pxpl` backups | [data/backup](app/src/main/java/org/toneshelf/data/backup/) |
| Strings and artwork | [app/src/main/res](app/src/main/res/) |
| Studio, stand mode, track cards and moments | [presentation/studio](app/src/main/java/org/toneshelf/presentation/studio/) |
| Audio waveform | [Waveform.kt](app/src/main/java/org/toneshelf/data/service/player/Waveform.kt) |
| Recaps, calendar and history | [data/stats](app/src/main/java/org/toneshelf/data/stats/) |
| Updates and migrations | [data/update](app/src/main/java/org/toneshelf/data/update/) · [Migrations.kt](app/src/main/java/org/toneshelf/data/database/Migrations.kt) |
| Tests | [Unit tests](app/src/test/) · [On-device tests](app/src/androidTest/) |

Kotlin source files use the `org.toneshelf` namespace. The app ID is set separately in [app/build.gradle.kts](app/build.gradle.kts).

## Verify your changes

- Exercise UI changes on a phone. Make sure actions near the bottom remain accessible with the mini-player and keyboard open.
- For playback and lyrics, check pause, seeking, track changes, and long lists. For backups, use test settings and verify the selected sections after import.
- Add UI strings to the resources. Update the default and Russian translations. Record follow-up checks and limitations in BMad if its project tasks are available in your checkout.

## Music services development

Yandex Music opens its sign-in page in Android System WebView. Library browsing, search, and playback are part of ToneShelf. Full playback requires an account with Yandex Plus.

Test [VK Music](app/src/main/java/org/toneshelf/data/vkmusic/) and [Yandex Music](app/src/main/java/org/toneshelf/data/yandexmusic/) with a test account. Plays from music services, including recognized downloads, must stay out of statistics. Use local music or your own media server to verify Wrapped.

## Check the unsigned build

```bash
./gradlew :app:assembleRelease -Ppixelplayer.enableAbiSplits=true -Ppixelplayer.disableReleaseSigning=true
```

Release APKs are built for `arm64-v8a` and `armeabi-v7a`. Set the version and version code in [gradle.properties](gradle.properties). CI settings, the update signing key, and signature verification are covered in the [release guide](docs/toneshelf-android-release.md).

[Changes](CHANGELOG.md) · [Contributing](CONTRIBUTING.md) · [Privacy](PRIVACY.md) · [Security](SECURITY.md) · [Releases](https://github.com/Lucky1376/ToneShelf/releases/latest)

ToneShelf for Android is maintained by **rizza**. [Upstream PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS) · [GPL-3.0-or-later license](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md)
