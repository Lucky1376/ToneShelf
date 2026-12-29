[Русский](toneshelf-android-release.ru.md) · **English**

# Release ToneShelf for Android

The `android` and `android-*` branches keep the Android project at the root. The [combined branch](https://github.com/Lucky1376/ToneShelf/tree/toneshelf) keeps it under `android/`. Use the workflows at the repository root. Start with the [release checklist](RELEASE.md).

## Preserve installed copies

- Keep `org.toneshelf`, API 30 and both ABIs. In [gradle.properties](../gradle.properties), match the desktop version and increase the code. ToneShelf 1.0.0 used `10007`. The first 1.1.0 used `10100`. The replacement uses `10101` so both versions can update in place.
- Check [Room migrations](../app/src/main/java/org/toneshelf/data/database/Migrations.kt) against [exported schemas](../app/schemas/). A bookmark from version 6 keeps its start time after migration to version 7. Its new end time is initially empty.
- Keep the original signing key. Actions reads the PKCS#12 keystore and its password from the existing repository secrets in the signing step. A new key would prevent upgrades. Never commit signing material.

## Build and publish

1. A push to an Android branch runs [Build ToneShelf Android](https://github.com/Lucky1376/ToneShelf/actions/workflows/android-build.yml) with JDK 21, SDK 37.0 and Build Tools 36.0.0. The unsigned APKs verify the build. Only signed APKs are suitable for updates.
2. Merge all platforms into `toneshelf`. Tag the verified commit `ToneShelf-v1.1.0`. The [release workflow](https://github.com/Lucky1376/ToneShelf/blob/toneshelf/.github/workflows/desktop-build.yml) calls the Android build with signing enabled, verifies the files and attaches both APKs, desktop builds, source archive and SHA256SUMS to one release.
3. For each of `arm64-v8a` and `armeabi-v7a`, compare the APK with the previous release. Run `apksigner verify --print-certs` and `aapt2 dump badging` on both files. The expected SHA-256 certificate fingerprint is `6fd8b64af754f0f03544d1e1647e5e56da1c9704c1d2f275cfcdf78dd553c267`.
4. Test upgrades from both 1.0.0 and the first 1.1.0 on isolated devices. Run `adb install -r ToneShelf-Android-1.1.0-arm64-v8a-10101.apk` for ARM64. For 32-bit ARM use the `armeabi-v7a` file. Open the app and check the library, settings and a saved bookmark. Preserve application data throughout.

For a signed rehearsal, a maintainer can run **Build ToneShelf Android** manually on a trusted commit with **Sign with the ToneShelf update key** enabled. Keep the matching R8 mapping from that run for crash diagnosis.
