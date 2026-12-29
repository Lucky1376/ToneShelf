# Contributing to ToneShelf for Android · Как внести изменения в ToneShelf для Android

[Developer guide](README.md) · [Руководство разработчика](README.ru.md)

## English

Start on the [Android branch](https://github.com/Lucky1376/ToneShelf/tree/android). In `toneshelf`, first enter `android/`. Use JDK 21, SDK 37.0 and the official Kotlin style. Build the [separate QA package](README.md#build-a-separate-apk-for-a-test-phone) for a test phone.

- Follow the BMad ticket when available. Scope each pull request to one change. Describe the reason and test results. Leave co-author trailers out of commit messages and pull requests.
- Observe just the required fields of `PlayerUiState` with `map` and `distinctUntilChanged()`. Keep playback ticks out of the library screens. Read the [performance notes](app/performance_analysis.md) before changing list rendering.
- Use `ImmutableList` in Compose. Avoid copying a large queue during recomposition. Record shared stable models in `app/compose_stability.conf`. Prefer `@ViewModelScoped` for state used by one screen.
- Use `navigateSafely` for rapid taps and Timber for logs. Keep private data out of diagnostics. Put visible strings in the default and Russian resources.
- Include a migration and updated `app/schemas` for Room changes. Destructive migrations are limited to debug builds. Run the checks below. Unit tests use JUnit Jupiter.
- For a bug report, include the app version, device, Android version, source of music and reproduction steps. Follow [security reporting](SECURITY.md) for private issues.

## Русский

Начните с [ветки Android](https://github.com/Lucky1376/ToneShelf/tree/android). В общей ветке `toneshelf` сначала перейдите в каталог `android/`. Используйте JDK 21, SDK 37.0 и официальный стиль Kotlin. На тестовый телефон ставьте [отдельный пакет QA](README.ru.md#отдельная-сборка-для-телефона).

- Если есть задача BMad, сверяйтесь с ней. В одном запросе на слияние соберите одно логическое изменение, объясните причину и приведите результаты проверок. В коммитах и запросах на слияние не добавляйте служебные строки о соавторах.
- Наблюдайте за нужными полями `PlayerUiState` через `map` и `distinctUntilChanged()`. Обновление позиции не должно перерисовывать медиатеку. Перед изменениями списков прочтите [заметки о производительности](app/performance_analysis.md).
- Передавайте в Compose `ImmutableList`. Избегайте копирования всей очереди при каждой рекомпозиции. Общие стабильные модели внесите в `app/compose_stability.conf`. Для состояния одного экрана предпочтителен `@ViewModelScoped`.
- Для повторных нажатий используйте `navigateSafely`, для журналов — Timber. Исключайте из диагностики личные данные. Добавляйте строки в основные и русские ресурсы.
- При изменении Room добавьте миграцию и обновите `app/schemas`. Пересоздание базы с потерей данных допускается только в отладочных сборках. Запустите проверки ниже. Для модульных тестов используйте JUnit Jupiter.
- В отчёте об ошибке укажите версию плеера, модель, версию Android, источник музыки и шаги для повтора. Для конфиденциальных сообщений см. [безопасность](SECURITY.md).

## Checks · Проверки

```sh
./gradlew :app:compileDebugKotlin :app:lintDebug :app:testDebugUnitTest
./gradlew :app:testDebugUnitTest --tests '*AppReleaseSourceTest'
```
