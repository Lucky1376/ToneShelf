**Русский** · [English](README.md)

<p align="center">
  <img src="docs/toneshelf-hero.svg" width="640" alt="ToneShelf">
</p>

<!-- badges:top -->

<p align="center">
  <a href="https://github.com/Lucky1376/ToneShelf/releases/tag/ToneShelf-v0.4.0"><img src="docs/badges/badge-release.ru.svg" alt="Релиз: 0.4.0"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/releases"><img src="docs/badges/badge-downloads.ru.svg" alt="Скачивания: 35"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/stargazers"><img src="docs/badges/badge-stars.ru.svg" alt="Звёзды: 3"></a>
  <a href="LICENSE"><img src="docs/badges/badge-license.ru.svg" alt="Лицензия: GPL-3.0+"></a>
</p>

<!-- /badges:top -->

# ToneShelf

Плеер для своей музыкальной коллекции. Слушайте файлы, подключайте медиасервер и следите за текстом в такт песне. ToneShelf объединяет Windows, Linux и Android в одном проекте с интерфейсом Material 3 Expressive.

[Релизы](https://github.com/Lucky1376/ToneShelf/releases) · [Руководство для Android](android/README.md)

## Выберите платформу

| Платформа | Сборки | Исходники |
| --- | --- | --- |
| Windows | x64, установщик и переносимый ZIP | [Desktop](desktop/) |
| Linux | DEB, RPM, AppImage и переносимый ZIP для amd64 и arm64 | [Desktop](desktop/) |
| Android | APK для ARM64 и 32-битного ARM, Android 11 и новее. Версия в разработке | [Android](android/) |

Доступные сборки опубликованы на странице релизов. Выберите файл для своей платформы и архитектуры. Если к релизу приложен `SHA256SUMS`, по нему можно сверить контрольную сумму.

![ToneShelf на Linux с миксом дня и альбомами](docs/toneshelf-linux.webp)

## Возможности

- Слушайте локальную музыку и подключайте Navidrome, Subsonic или Jellyfin. Открывайте альбомы, исполнителей, жанры и плейлисты из медиатеки.
- Следите за синхронизированным текстом. Если у источника есть отметки времени по словам, они подсвечиваются по ходу песни. Тексты можно искать, импортировать или записывать в совместимые аудиофайлы.
- Слушайте микс дня и составляйте плейлисты через настроенного ИИ-провайдера. Перед сохранением можно посмотреть подборку.
- Настраивайте онлайн-сервисы, загрузки и источники обложек. Возможности конкретной версии, установка APK и резервные копии описаны в [руководстве Android](android/README.md).

## Доступные загрузки

<!-- badges:packages -->

| Пакет | Где скачать |
| --- | --- |
| Windows и Linux | [Релизы ToneShelf](https://github.com/Lucky1376/ToneShelf/releases) |

<!-- /badges:packages -->

## Сборка

Установите JDK 21. Из корня репозитория запустите настольное приложение или тесты.

```bash
./gradlew -p desktop test
./gradlew -p desktop run
```

На Windows используется `gradlew.bat`. Для Linux зависимости пакетов и хранилища паролей зависят от дистрибутива. Форматы пакетов и команды сборки описаны в [workflow для настольных версий](.github/workflows/desktop-build.yml).

Android собирается из каталога `android/` с Android SDK Platform 17. Настройка SDK, архитектуры APK и выпуск обновления описаны в [инструкции Android](android/docs/toneshelf-android-release.md).

## Авторы и лицензия

**rizza** ведёт Windows и Android, **velarance** ведёт Linux. ToneShelf основан на [PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS), который поддерживает lostf1sh. Оригинальный знак PixelPlayerOSS разработал Aureal.

ToneShelf распространяется по [GPL-3.0-or-later](LICENSE). Лицензии сторонних компонентов доступны для [Windows и Linux](desktop/THIRD_PARTY_NOTICES.md) и [Android](android/THIRD_PARTY_NOTICES.md).
