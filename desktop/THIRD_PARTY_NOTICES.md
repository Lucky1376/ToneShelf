# ToneShelf third-party notices · Сторонние компоненты ToneShelf

## English

ToneShelf is a desktop fork of PixelPlayerOSS under the [GPL-3.0-or-later license](../LICENSE). PixelPlayerOSS copyright © 2026 Theo Vilardo. The original PixelPlayerOSS logo is by Aureal. ToneShelf uses its own app icon and includes code and interface elements adapted from PixelPlayerOSS. The original [PixelPlayerOSS notices](https://github.com/PixelPlayerHQ/PixelPlayerOSS/blob/1664e8e636b57655a4f47dc9f3325b081cb02fc9/THIRD_PARTY_NOTICES.md) record the upstream sources.

The [SIL Open Font License text](src/main/resources/META-INF/pixelplayer-desktop/OFL-1.1.txt) accompanies the fonts in this branch and in the desktop packages.

Dependency artifacts retain their notices. Publish the exact fork source used for a release alongside the binaries, with the matching native dependency source and build scripts. Keep the FFmpeg component replaceable independently of the player.

## Русский

Настольная версия ToneShelf использует код и элементы интерфейса PixelPlayerOSS. Проект распространяется по [GPL-3.0-or-later](../LICENSE). Авторские права на PixelPlayerOSS принадлежат Theo Vilardo (© 2026). Оригинальный логотип PixelPlayerOSS разработал Aureal. У ToneShelf свой значок. [Уведомления исходного проекта](https://github.com/PixelPlayerHQ/PixelPlayerOSS/blob/1664e8e636b57655a4f47dc9f3325b081cb02fc9/THIRD_PARTY_NOTICES.md) перечисляют первоисточники.

[Текст SIL Open Font License](src/main/resources/META-INF/pixelplayer-desktop/OFL-1.1.txt) поставляется со шрифтами. Сохраняйте уведомления зависимостей. Вместе с пакетами публикуйте исходники соответствующей версии ToneShelf, нативных зависимостей и сценарии сборки. Библиотеки FFmpeg можно заменить отдельно.

## Components · Компоненты

| Component / Компонент | License and source / Лицензия и исходники |
|---|---|
| ZXing Core 3.5.4 | Apache-2.0. [Source](https://github.com/zxing/zxing) |
| Bouncy Castle 1.79 (bcpkix, bcutil, bcprov) | [Bouncy Castle Licence](https://www.bouncycastle.org/licence.html). [Source](https://github.com/bcgit/bc-java) |
| Google Sans Flex | SIL Open Font License 1.1. Copyright 2015 Google LLC. [Font source](https://github.com/googlefonts/googlesans-flex) |
| Roboto Flex | SIL Open Font License 1.1. Copyright 2017 The Roboto Flex Project Authors. [Font source](https://github.com/googlefonts/roboto-flex) |
| Kotlin 2.4.10, Coroutines, Serialization | Apache-2.0. [Kotlin](https://github.com/JetBrains/kotlin), [Coroutines](https://github.com/Kotlin/kotlinx.coroutines), [Serialization](https://github.com/Kotlin/kotlinx.serialization) |
| Compose Multiplatform 1.12.2 and Material 3 | Apache-2.0. [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform/tree/v1.12.2), [Material 3 sources](https://github.com/JetBrains/compose-multiplatform-core/tree/jb-main/compose/material3) |
| Skiko and Skia | Apache-2.0 and BSD-3-Clause. [Skiko](https://github.com/JetBrains/skiko), [Skia](https://skia.org/docs/user/license/) |
| FFmpeg 8.1.2 native binaries | LGPL-3.0-or-later for the shared builds. [FFmpeg source](https://ffmpeg.org/releases/ffmpeg-8.1.2.tar.xz), [JavaCPP Presets tag and build scripts](https://github.com/bytedeco/javacpp-presets/tree/1.5.14/ffmpeg) |
| JavaCPP 1.5.14 | Apache-2.0 or GPL-2.0 with Classpath Exception. [Source](https://github.com/bytedeco/javacpp/tree/1.5.14) |
| jaudiotagger 3.0.1 | LGPL-2.1-or-later. [Source at Maven Central](https://repo.maven.apache.org/maven2/net/jthink/jaudiotagger/3.0.1/jaudiotagger-3.0.1-sources.jar) |
| SQLite JDBC 3.54.1.0 and SQLite | Apache-2.0 and public domain, respectively. Драйвер под Apache-2.0, SQLite в общественном достоянии. [Driver source](https://github.com/xerial/sqlite-jdbc), [SQLite source](https://sqlite.org/src) |
| commonmark-java 0.30.0 | BSD-2-Clause. [License and source](https://github.com/commonmark/commonmark-java/blob/commonmark-parent-0.30.0/LICENSE.txt) |
| Java Native Access 5.18.1 | Apache-2.0 or LGPL-2.1-or-later. [Source](https://github.com/java-native-access/jna/tree/5.18.1) |
| dbus-java 5.2.2 | MIT. [Source](https://github.com/hypfvieh/dbus-java) |
| JCEF Maven 135.0.20 | Apache-2.0. VK Music and Yandex Music share a separate JCEF and Chromium download with its own notices. Для VK Музыки и Яндекс Музыки среда JCEF с Chromium и уведомлениями загружается отдельно. [JCEF Maven source and license](https://github.com/jcefmaven/jcefmaven/tree/135.0.20) |
| AppImage Type 2 runtime | MIT. Included in AppImage builds. Входит в AppImage. [Source](https://github.com/AppImage/type2-runtime/tree/20251108) |
| OpenJDK runtime | GPL-2.0 with Classpath Exception. The runtime image includes its vendor's legal notices. Уведомления поставщика входят в образ среды выполнения. [OpenJDK 21](https://github.com/openjdk/jdk21u) |
