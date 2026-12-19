**Русский** · [English](README.md)

# ToneShelf для Windows

Руководство по разработке для активной ветки `windows-v1.1.0`. Настольный проект использует Kotlin/JVM, Compose Multiplatform, SQLite и FFmpeg.

[Скачать ToneShelf 1.1.0 для Windows x64](https://github.com/Lucky1376/ToneShelf/releases/tag/v1.1.0)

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
.\gradlew.bat -p desktop "-PwixToolsetDir=C:\path\to\WiX" packageExe packageMsi
```

Для EXE и MSI нужен WiX, который поддерживает JDK упаковки. Переносимый архив собирается задачей `packagePortableZip`. Параметры CI и имена артефактов перечислены в [workflow](.github/workflows/desktop-build.yml).

## Как внести изменения

Начните с задачи BMad, если каталог задач доступен в рабочей копии. Проверьте изменённый сценарий из обычного приложения, запустите подходящие тесты и перечислите результаты в описании PR. Для изменений общего кода укажите, какие платформенные проверки выполнены.

Ветку ведёт **rizza**. [Лицензия](LICENSE) · [Сторонние компоненты](desktop/THIRD_PARTY_NOTICES.md)
