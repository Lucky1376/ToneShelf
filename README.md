# ToneShelf для Android

ToneShelf собирает локальную музыку и подключённые медиасерверы в одной медиатеке. Android-версия развивает PixelPlayerOSS и использует Material 3 Expressive.

**В разработке** · Android 11 и новее · пакет `org.toneshelf`

[Релизы ToneShelf](https://github.com/Lucky1376/ToneShelf/releases) · [Исходный PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS)

## Что есть в Android-версии

- **Медиатека и плеер.** Альбомы, исполнители, жанры, плейлисты, очередь, статистика, эквалайзер и оформление по обложке.
- **Тексты.** Встроенные тексты, LRC и TTML, параллельный поиск по выбранным источникам и пословная подсветка, если источник передаёт тайминги. Компактная панель текста в плеере и пакетная запись сохранённых текстов в поддерживаемые аудиофайлы.
- **Сервисы.** Navidrome и другие серверы Subsonic, Jellyfin, поиск и загрузки JioSaavn и Soulseek. Для поддерживаемых запросов можно настроить альтернативное подключение.
- **ИИ-плейлисты и микс дня.** Свой адрес совместимого сервера, выбор модели, сохранённые промпты и предпросмотр. Для веб-поиска нужен провайдер с поддержкой Responses API и `web_search`.
- **Резервные копии.** Экспорт в `.tnpl` и импорт совместимых резервных копий ToneShelf и PixelPlayerOSS `.pxpl`.

## Установка

Когда Android-релиз появится на GitHub, выберите APK нужной архитектуры. Для большинства современных телефонов подходит `arm64-v8a`. Для устройств с 32-битным ARM предусмотрен `armeabi-v7a`. Для обновления установленного ToneShelf нужен APK `org.toneshelf` с тем же сертификатом.

## Сборка

Установите **JDK 21**, Android SDK Platform 17 (`platforms;android-37.0`) и Build Tools 36.0.0. Команды выполняются из каталога с Android-проектом и его Gradle Wrapper. В общей ветке он находится в `android/`.

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease -Ppixelplayer.enableAbiSplits=true -Ppixelplayer.disableReleaseSigning=true
```

В Windows используется `gradlew.bat`. APK находятся в `app/build/outputs/apk/release/`. Для установки release-APK нужна подпись.

В GitHub Actions откройте **Build ToneShelf Android** и выберите нужную ветку. Обычная сборка сохраняет неподписанные APK для обеих архитектур, карту R8 и контрольные суммы. Для проверки готового обновления включите **Sign with the ToneShelf update key**. Настройка подписания описана в [инструкции для релиза](docs/toneshelf-android-release.md).

## Авторы и лицензия

Android-версию ToneShelf ведёт **rizza**. Исходный PixelPlayerOSS поддерживает **lostf1sh**. [Лицензия GPL-3.0-or-later](LICENSE) · [Лицензии сторонних компонентов](THIRD_PARTY_NOTICES.md)
