[Русский](toneshelf-android-release.ru.md) · **English**

# Building a ToneShelf Android release

On the shared `toneshelf` branch, the workflow is in `.github/workflows/android-build.yml` at the repository root, and the Android project is in `android/`. On Android branches where the project is at the repository root, the workflow uses the same path. The build uses JDK 21 and SDK 37.0. It reads the version and version code from the Android project's `gradle.properties`. Before releasing, check that the version code is higher than that of the previously installed APK.

## APKs for updates

1. In the Actions settings, add the `TONESHELF_ANDROID_KEYSTORE_B64` and `TONESHELF_ANDROID_KEYSTORE_PASSWORD` secrets. The first contains the PKCS#12 keystore for the original ToneShelf signing key, encoded in Base64. The second contains the password for the keystore and key.
2. Run **Build ToneShelf Android** on the target branch with **Sign with the ToneShelf update key** enabled. The workflow checks the signing certificate against previously released ToneShelf APKs.
3. Download the artifact containing the `arm64-v8a` and `armeabi-v7a` APKs, the R8 mapping file, and `SHA256SUMS`. Verify that the APK installs over the previous version, then attach the APKs and checksums to the release.

GitHub shows the manual run option when the workflow is available on the default branch. On `android-*` branches, a push triggers the build. While the workflow is on a separate branch, you can download its APKs from the build artifacts and sign them locally with the usual ToneShelf key.

Builds with signing disabled produce APKs with the `-unsigned.apk` suffix. Use them to check that the project compiles. Publish the release separately after verification.

[GitHub Actions workflow syntax](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax) · [Android SDK packages](https://developer.android.com/tools/sdkmanager)
