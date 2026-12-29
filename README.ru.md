**Русский** · [English](README.md)

# ToneShelf для Windows

Руководство по разработке для ветки `windows-v1.1.0`. Настольный проект использует Kotlin/JVM, Compose Multiplatform, SQLite и FFmpeg.

## Запуск и тесты

Установите JDK 21 и выполните команды из корня репозитория.

```powershell
.\gradlew.bat -p desktop run
.\gradlew.bat -p desktop test
.\gradlew.bat -p desktop test --tests '*StandaloneDownloadsTest'
```

Для разработки мультимедийные зависимости загружает Gradle. Для установки и обновлений проверяйте упаковку на Windows x64, а для интерфейсных изменений используйте обычный запуск приложения.

## Карта исходников

| Каталог | Назначение |
| --- | --- |
| [`ui/`](desktop/src/main/kotlin/pixelplayer/desktop/ui/) | Экраны Compose, тема, плеер, списки и диалоги. |
| [`PlayerModel.kt`](desktop/src/main/kotlin/pixelplayer/desktop/PlayerModel.kt) | Медиатека, очередь, воспроизведение и связь между экранами и сервисами. |
| [`online/`](desktop/src/main/kotlin/pixelplayer/desktop/online/) | Медиасерверы, тексты, онлайн-источники и загрузки. |
| [`platform/`](desktop/src/main/kotlin/pixelplayer/desktop/platform/) | Хранилище учётных данных и адаптация к ОС. |
| [`src/test/`](desktop/src/test/) | Проверки логики, загрузок, сервера и сценариев обновления. |

## Упаковка

```powershell
.\gradlew.bat -p desktop "-PwixToolsetDir=C:\path\to\WiX" packageExe packageMsi packagePortableZip
```

В GitHub Actions для EXE и MSI используется WiX 3.14.1. Переносимый архив собирается задачей `packagePortableZip`. Параметры CI и имена артефактов перечислены в [файле сборки](.github/workflows/desktop-build.yml).

## Что проверить перед релизом

- Переключите текст и очередь во время воспроизведения. В **F11** проверьте масштаб обложки, синхронизацию по словам и выход через **Esc**.
- Включите быстрый поиск из других приложений и сверните ToneShelf в трей. Нажмите **Ctrl+K** и наберите запрос без щелчка мышью. Перенесите мини-плеер на другой монитор и измените его размер.
- Включите пропуск нажатий в плавающей строке. Проверьте, что щелчок получает окно под ней. Верните управление в настройках оформления.

Профиль хранится в `%LOCALAPPDATA%\ToneShelf`. Для экспериментов используйте отдельный каталог с аргументом `--profile=<путь>`. У EXE и MSI общий `windowsUpgradeCode` в [build.gradle.kts](desktop/build.gradle.kts). Сохраните его при обновлении. [Проверка обновления](.github/scripts/check_windows_upgrade.ps1) запускается только на одноразовой машине Windows в Actions.

[Изменения](CHANGELOG.md) · [Скачать сборку](https://github.com/Lucky1376/ToneShelf/releases/latest) · [Все платформы](https://github.com/Lucky1376/ToneShelf/blob/toneshelf/README.ru.md)

## Как внести изменения

Начните с задачи BMad, если каталог задач доступен в рабочей копии. Проверьте изменённый сценарий из обычного приложения, запустите подходящие тесты и перечислите результаты в описании PR. Для изменений общего кода укажите, какие платформенные проверки выполнены.

Ветку ведёт **rizza**. [Лицензия](LICENSE) · [Сторонние компоненты](desktop/THIRD_PARTY_NOTICES.md)
