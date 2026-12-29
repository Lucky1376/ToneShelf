[Русский](sources.ru.md) · **English**

# ToneShelf source and dependencies

## Where to develop

The [toneshelf branch](https://github.com/Lucky1376/ToneShelf/tree/toneshelf) combines all platforms. Find the desktop project under [desktop/](../desktop/) and the mobile project under [android/](../android/). Start with your platform guide.

| Platform | Development branch | 1.1.0 sources |
| --- | --- | --- |
| Windows | [Setup, WiX and upgrade checks](https://github.com/Lucky1376/ToneShelf/blob/windows/README.md) | [windows-v1.1.0](https://github.com/Lucky1376/ToneShelf/tree/windows-v1.1.0) |
| Linux | [Building, display sessions and packaging](https://github.com/Lucky1376/ToneShelf/blob/linux/README.md) | [linux-v1.1.0](https://github.com/Lucky1376/ToneShelf/tree/linux-v1.1.0) |
| Android | [Android Studio and QA builds](https://github.com/Lucky1376/ToneShelf/blob/android/README.md) | [android-1.1.0](https://github.com/Lucky1376/ToneShelf/tree/android-1.1.0) |

## How releases work

After the branches merge, [GitHub Actions](../.github/workflows/desktop-build.yml) builds Windows and Linux packages, calls the [Android workflow](../.github/workflows/android-build.yml) and attaches a source archive from the same tag. The release includes `SHA256SUMS` for the archive and all 13 packages.

[Changelog](../CHANGELOG.md) · [Android upgrades](../android/docs/toneshelf-android-release.md) · [Releases](https://github.com/Lucky1376/ToneShelf/releases)

## Code and components

- [PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS) is the upstream Android project and inspired the desktop interface.
- [Windows and Linux notices](../desktop/THIRD_PARTY_NOTICES.md) · [Android notices](../android/THIRD_PARTY_NOTICES.md) · [Android dependency review](../android/docs/DEPENDENCY_LICENSES.md)

## Music and lyrics

Service availability depends on the platform and your settings.

- Media server documentation. [Navidrome](https://www.navidrome.org/docs/) · [Subsonic API](https://www.subsonic.org/pages/api.jsp) · [Jellyfin](https://jellyfin.org/docs/)
- Documentation for LRCLIB, a source of synchronized lyrics. [LRCLIB API](https://lrclib.net/docs)
- Web search documentation for supported AI providers. [OpenAI Responses API with web search](https://developers.openai.com/api/docs/guides/tools-web-search)
