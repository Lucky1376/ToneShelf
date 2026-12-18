**Русский** · [English](README.md)

<p align="center">
  <img src="assets/toneshelf-android-icon.svg" width="104" alt="Значок ToneShelf для Android">
</p>

# ToneShelf для Android

Руководство по разработке для ветки `android-1.1.0`. Пакет приложения — `org.toneshelf`, минимальная версия — Android 11 (API 30). Проект использует Kotlin, Compose Material 3 Expressive, Media3, Room и Hilt.

## Подготовка окружения

Установите JDK 21, Android SDK Platform 17 (`platforms;android-37.0`) и Build Tools 36.0.0. Откройте корень Android-проекта в Android Studio. В общей ветке `toneshelf` этот проект находится в `android/`. На Windows вместо `./gradlew` используется `gradlew.bat`.

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:connectedDebugAndroidTest
```

Для последней команды нужен подключённый телефон или эмулятор. APK появляется в `app/build/outputs/apk/debug/`.

### Отдельная сборка для телефона

```bash
./gradlew :app:assembleDebug -Ptoneshelf.pixelQa=true -Ppixelplayer.enableAbiSplits=true
```

Выберите APK нужной архитектуры. Опция QA использует отдельный пакет `org.toneshelf.qa` и отключает отладку. Для работы с отладчиком соберите обычный debug-вариант.

## Где менять код

| Что меняется                               | Где начать                                                                                                       |
| ------------------------------------------ | ---------------------------------------------------------------------------------------------------------------- |
| Экраны, настройки, библиотека              | [presentation/screens](app/src/main/java/org/toneshelf/presentation/screens/)                      |
| Плеер, мини-виджет и тексты                | [presentation/components](app/src/main/java/org/toneshelf/presentation/components/)                |
| Сетевые источники и история поиска текстов | [LyricsRepositoryImpl.kt](app/src/main/java/org/toneshelf/data/repository/LyricsRepositoryImpl.kt) |
| Генерация плейлистов и микса               | [AiMix.kt](app/src/main/java/org/toneshelf/data/playlist/AiMix.kt)                                 |
| Резервные копии `.tnpl` и `.pxpl`          | [data/backup](app/src/main/java/org/toneshelf/data/backup/)                                        |
| Строки и графика                           | [app/src/main/res](app/src/main/res/)                                                                            |
| Тесты                                      | [Модульные](app/src/test/) · [На устройстве](app/src/androidTest/)                                               |

Исходники Kotlin используют пространство имён `org.toneshelf`. Идентификатор приложения задаётся отдельно в [app/build.gradle.kts](app/build.gradle.kts).

## Проверка правок

- Для интерфейса пройдите обычный сценарий на телефоне. Проверьте, что при открытом мини-плеере и клавиатуре доступны нижние действия.
- Для плеера и текстов проверьте паузу, перемотку, переходы между треками и длинный список. Для резервных копий используйте тестовые настройки и проверяйте выбранные разделы после импорта.
- Строки интерфейса добавляйте через ресурсы. Обновляйте базовую и русскую локализации. Ближайшие проверки и ограничения фиксируйте в задаче BMad, если она доступна в рабочей копии.

## Разработка интеграций с музыкальными сервисами

Страница входа Яндекс Музыки открывается в Android System WebView. Коллекция, поиск и плеер работают в ToneShelf. Для полного воспроизведения нужен аккаунт с Яндекс Плюсом.

## Релизная сборка

```bash
./gradlew :app:assembleRelease -Ppixelplayer.enableAbiSplits=true -Ppixelplayer.disableReleaseSigning=true
```

Release APK собираются для `arm64-v8a` и `armeabi-v7a`. Версия и код задаются в [gradle.properties](gradle.properties). Параметры CI, исходный ключ обновления и проверка подписи описаны в [инструкции для релиза](docs/toneshelf-android-release.ru.md).

Android-версию ToneShelf ведёт **rizza**. [Исходный PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS) · [Лицензия GPL-3.0-or-later](LICENSE) · [Лицензии сторонних компонентов](THIRD_PARTY_NOTICES.md)
