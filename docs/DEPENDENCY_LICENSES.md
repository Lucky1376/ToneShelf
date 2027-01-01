# Dependency review · Проверка лицензий зависимостей

Review the release classpath after changes to the version catalog, app dependencies or Android Gradle Plugin. Compare the resolved versions with the POMs and upstream notices. The tables record the previous review and provide a starting point for the next one.

После изменений каталога версий, зависимостей приложения или Android Gradle Plugin сверьте фактические версии релизной сборки с POM и уведомлениями исходных проектов. Таблицы содержат данные предыдущей проверки. Начните с нативных библиотек в APK, транзитивных зависимостей и пакетов из JitPack.

```sh
./gradlew :app:dependencies --configuration releaseRuntimeClasspath
```

## Exact review items · Компоненты для отдельной проверки

| Coordinate / Пакет | Checks / Предмет проверки | License and source / Лицензия и источник |
| --- | --- | --- |
| `org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1` | Ships / Включает `libffmpegJNI.so`; GPL component in APK | POM declares GPL-3.0 — source `https://github.com/jellyfin/jellyfin-androidx-media` |
| `io.github.kyant0:taglib:1.0.6` | Ships / Включает `libtaglib.so` | POM declares Apache-2.0 — source `https://github.com/Kyant0/taglib` |
| `androidx.graphics:graphics-shapes:1.1.0` | Ships / Включает `libandroidx.graphics.path.so` through `graphics-shapes-android` | POM declares Apache-2.0 — source `https://android.googlesource.com/platform/frameworks/support` |
| `com.github.racra:smooth-corner-rect-android-compose:v1.0.0` | Direct / Прямая зависимость JitPack | POM/upstream declare MIT — source `https://github.com/racra/smooth-corner-rect-android-compose` |
| `com.github.philburk:jsyn:3f6b44b853bccc0d2e3027104d575fcc5ccb6d4e` | Transitive / Транзитивная зависимость `androidx.media3:media3-exoplayer-midi` | POM declares Apache-2.0 — source `https://github.com/philburk/jsyn` |

## Direct dependency families · Прямые зависимости

| Family / Группа | Dependencies / Зависимости | License and source / Лицензия и источник |
| --- | --- | --- |
| AndroidX app/platform | `androidx.core`, `androidx.appcompat`, `androidx.activity`, `androidx.profileinstaller`, `androidx.media`, `androidx.security`, `androidx.work` | Apache-2.0, AndroidX/AOSP source |
| AndroidX Compose/UI | Compose BOM, UI, UI graphics/tooling, Foundation, Animation, Material icons, Material3, ConstraintLayout Compose, Glance | Apache-2.0, AndroidX source |
| AndroidX architecture / Архитектура и данные | Lifecycle, Navigation, Paging, Room, Hilt integration, Benchmark/profile modules | Apache-2.0, AndroidX source |
| Media playback / Воспроизведение | AndroidX Media3 ExoPlayer/session/UI/MIDI/Transformer, Jellyfin FFmpeg decoder | Apache-2.0 for AndroidX · Jellyfin FFmpeg decoder GPL-3.0 |
| Dependency injection / Внедрение зависимостей | Dagger/Hilt and compilers | Apache-2.0 |
| Kotlin/KSP/serialization | Kotlin stdlib/test, coroutines, serialization, immutable collections, KSP | Apache-2.0 |
| QR invitations / QR-приглашения | CameraX 1.5.2, ZXing Core 3.5.4 | Apache-2.0 |
| Networking / Сеть | Retrofit, Gson converter, OkHttp, logging interceptor, Gson | Apache-2.0 |
| Ktor/server transitive stack | Ktor CIO/core, Netty constraints | Apache-2.0 |
| Media metadata / Обработка тегов и аудио | TagLib, JAudioTagger, Vorbis Java | TagLib Apache-2.0 — verify JAudioTagger/Vorbis Java POMs when versions change |
| UI utilities / Интерфейс | Coil, Accompanist, Capturable, CodeView, Reorderables, Wavy Slider, smooth-corner JitPack | Apache-2.0/MIT-compatible · smooth-corner is MIT |
| Text and search / Текст и поиск | Kuromoji IPADIC, pinyin4j | Apache-2.0/BSD-style — verify POMs when versions change |
| Security and compatibility / Безопасность и совместимость | Bouncy Castle, Commons Lang, JDOM2, jose4j, Apache HttpClient | Permissive library licenses — verify POMs when versions change |
| Testing / Тесты | JUnit 4/5, AndroidX test, MockK, Turbine, Truth, Room testing, coroutines test, org.json | EPL/Apache-2.0/MIT/permissive · test-only and not shipped in release APK |

## JitPack · Разрешённые группы

The groups below are enabled in [settings.gradle.kts](../settings.gradle.kts). В JitPack разрешены две группы. Первая нужна для скругления углов в Compose, вторая — для синтезатора JSyn в Media3 MIDI.

| Group / Группа | Required by / Зависимость |
| --- | --- |
| `com.github.racra` | Direct smooth corner Compose dependency |
| `com.github.philburk` | Transitive JSyn dependency from Media3 MIDI |

`FaceOnLive` is excluded. Группа `FaceOnLive` исключена.
