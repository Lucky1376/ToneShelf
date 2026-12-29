**Русский** · [English](sources.md)

# Исходники и зависимости ToneShelf

## Где вести разработку

Ветка [toneshelf](https://github.com/Lucky1376/ToneShelf/tree/toneshelf) объединяет все платформы. Код для ПК находится в [desktop/](../desktop/), для телефона — в [android/](../android/). Откройте руководство для своей платформы.

| Платформа | Рабочая ветка | Код 1.1.0 |
| --- | --- | --- |
| Windows | [Настройка среды, WiX, проверка обновления](https://github.com/Lucky1376/ToneShelf/blob/windows/README.ru.md) | [windows-v1.1.0](https://github.com/Lucky1376/ToneShelf/tree/windows-v1.1.0) |
| Linux | [Сборка, графические сеансы и упаковка](https://github.com/Lucky1376/ToneShelf/blob/linux/README.ru.md) | [linux-v1.1.0](https://github.com/Lucky1376/ToneShelf/tree/linux-v1.1.0) |
| Android | [Настройка Android Studio и сборка QA](https://github.com/Lucky1376/ToneShelf/blob/android/README.ru.md) | [android-1.1.0](https://github.com/Lucky1376/ToneShelf/tree/android-1.1.0) |

## Как устроен выпуск

После объединения веток [GitHub Actions](../.github/workflows/desktop-build.yml) собирает пакеты для Windows и Linux, запускает [сборку Android](../.github/workflows/android-build.yml) и прикрепляет к релизу архив исходников из того же тега. Контрольные суммы архива и всех 13 пакетов находятся в `SHA256SUMS`.

[История изменений](../CHANGELOG.md) · [Обновление Android](../android/docs/toneshelf-android-release.ru.md) · [Релизы](https://github.com/Lucky1376/ToneShelf/releases)

## Код и компоненты

- [PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS) — исходный проект Android и источник идей для интерфейса ПК.
- Уведомления о лицензиях и зависимостях. [Windows и Linux](../desktop/THIRD_PARTY_NOTICES.md) · [Android](../android/THIRD_PARTY_NOTICES.md) · [Проверка зависимостей Android](../android/docs/DEPENDENCY_LICENSES.md)

## Музыка и тексты

Доступность сервисов зависит от платформы и настроек пользователя.

- Документация медиасерверов. [Navidrome](https://www.navidrome.org/docs/) · [Subsonic API](https://www.subsonic.org/pages/api.jsp) · [Jellyfin](https://jellyfin.org/docs/)
- Документация источника синхронизированных текстов LRCLIB. [LRCLIB API](https://lrclib.net/docs)
- Документация онлайн-поиска для поддерживаемых ИИ-провайдеров. [OpenAI Responses API с веб-поиском](https://developers.openai.com/api/docs/guides/tools-web-search)
