# Third-Party Notices · Сторонние компоненты

PixelPlayerOSS is licensed under the GNU General Public License v3.0 (GPL-3.0). The app also includes third-party libraries and font assets. This file records source and license evidence useful for app-store and F-Droid review.

PixelPlayerOSS распространяется по GNU GPL v3.0. В таблицах указаны источники библиотек и шрифтов, а также сведения об их лицензиях.

## Bundled Font Assets · Шрифты

| Asset / Файл | Upstream / Проект | License / Лицензия |
| --- | --- | --- |
| `app/src/main/res/font/gflex_variable.ttf` | Google Sans Flex, `https://fonts.google.com/specimen/Google+Sans+Flex/license?preview.script=Latn` | SIL Open Font License 1.1 |
| `app/src/main/res/font/genre_variable.ttf` | Roboto Flex, `https://github.com/googlefonts/roboto-flex` | SIL Open Font License 1.1 |

The OFL text is included in `app/src/main/assets/licenses/texts/OFL-1.1.txt`, next to the full text of every other license the app shows under Licenses & attribution.

Текст OFL и других лицензий входит в приложение. Шрифты перечислены в разделе лицензий.

## Bundled Smart Mix Data Assets · Встроенные данные для миксов

| Asset / Файл | Source / Источник | License / Лицензия |
| --- | --- | --- |
| `app/src/main/assets/nlp/artist-genres.txt` | Artist-to-genre labels derived from Wikidata, `https://www.wikidata.org` | CC0 1.0 (public domain dedication) |
| `app/src/main/assets/nlp/concepts.txt` | Word-to-genre-family/mood concept table, generated offline with a locally run language model and shipped as static, reviewable text | Distributed under the project license (GPL-3.0) |

Both files are read only on the device by the offline Smart Mix engine. The app makes no network request and runs no AI model to use them.

Данные о жанрах получены из Wikidata. Таблица связей слов с жанрами и настроениями подготовлена заранее. Офлайн-миксы читают эти файлы на устройстве без сети и запуска языковой модели.

## Native/Binary Runtime Artifacts · Нативные библиотеки в APK

| Artifact / Артефакт | APK / Библиотека | Upstream / Источник | License / Лицензия |
| --- | --- | --- | --- |
| `org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1` | `libffmpegJNI.so` | `https://github.com/jellyfin/jellyfin-androidx-media` | Maven POM declares GPL-3.0 |
| `io.github.kyant0:taglib:1.0.6` | `libtaglib.so` | `https://github.com/Kyant0/taglib` | Maven POM declares Apache-2.0 |
| `androidx.graphics:graphics-shapes:1.1.0` | `libandroidx.graphics.path.so` | `https://android.googlesource.com/platform/frameworks/support` | Google Maven POM declares Apache-2.0 |

The Jellyfin FFmpeg decoder bundled in the APK is GPL-3.0, consistent with the PixelPlayerOSS source license (GPL-3.0).

Декодер FFmpeg от Jellyfin в APK распространяется по GPL-3.0.

## JitPack Artifacts · Зависимости из JitPack

| Artifact / Артефакт | Usage / Назначение | Upstream / Источник | License / Лицензия |
| --- | --- | --- | --- |
| `com.github.racra:smooth-corner-rect-android-compose:v1.0.0` | Direct / Прямая зависимость Compose UI | `https://github.com/racra/smooth-corner-rect-android-compose` | POM/upstream declare MIT |
| `com.github.philburk:jsyn:3f6b44b853bccc0d2e3027104d575fcc5ccb6d4e` | Transitive / Транзитивная зависимость `androidx.media3:media3-exoplayer-midi` | `https://github.com/philburk/jsyn` | POM declares Apache-2.0 |

## Main Library License Families · Группы библиотек и лицензии

| Family / Группа | Examples / Примеры | License / Лицензия |
| --- | --- | --- |
| AndroidX and Jetpack Compose | Activity, AppCompat, Benchmark, Compose, Glance, Hilt extensions, Lifecycle, Media3, Navigation, Paging, Room, Security, WorkManager | Apache-2.0, AOSP/AndroidX source |
| Google libraries | Material Components, Gson, Guava transitive pieces, KSP/Gradle plugin ecosystem pieces where applicable | Apache-2.0 or compatible Google-published licenses |
| JetBrains/Kotlin libraries | Kotlin stdlib, coroutines, serialization, immutable collections | Apache-2.0 |
| QR invitations / QR-приглашения | CameraX 1.5.2, ZXing Core 3.5.4 | Apache-2.0 |
| Square libraries | OkHttp, Retrofit | Apache-2.0 |
| Ktor/Netty | Ktor server CIO/core, Netty transitive libraries | Apache-2.0 |
| Audio and metadata / Звук и теги | JAudioTagger, Vorbis Java | LGPL/MPL/BSD-family upstream licenses. Verify current POMs when versions change |
| UI utilities / Интерфейс | Accompanist, Coil, Capturable, CodeView, Reorderable, Wavy Slider | Apache-2.0/MIT or compatible licenses. Verify current POMs when versions change |
| Text and search / Текст и поиск | Kuromoji, pinyin4j | Apache-2.0/BSD-style licenses. Verify current POMs when versions change |
| Security and compatibility / Безопасность и совместимость | Bouncy Castle, Commons Lang, HttpClient, JDOM2, jose4j | MIT/Apache-2.0/Bouncy Castle/JDOM-style licenses. Verify current POMs when versions change |

Run a dependency/license review again whenever `gradle/libs.versions.toml` changes.

[Dependency review](docs/DEPENDENCY_LICENSES.md) · При изменении `gradle/libs.versions.toml` повторите [проверку лицензий](docs/DEPENDENCY_LICENSES.md).
