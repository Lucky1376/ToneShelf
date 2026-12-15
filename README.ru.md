**Русский** · [English](README.md)

# ToneShelf для Linux

Руководство по разработке для активной ветки `linux-v0.5.0`. Настольный проект использует Kotlin/JVM, Compose Multiplatform, SQLite и FFmpeg.

## Запуск и тесты

Установите JDK 21 и выполните команды из корня репозитория.

```bash
./gradlew -p desktop run
./gradlew -p desktop test
./gradlew -p desktop test --tests '*StandaloneDownloadsTest'
```

Для авторизации сервисов нужен работающий Secret Service и `secret-tool`. Для тестов хранилища в Linux CI запускаются DBus и GNOME Keyring. Список системных пакетов и сценарий запуска приведены в [workflow](.github/workflows/desktop-build.yml).

## Карта исходников

| Каталог | Назначение |
| --- | --- |
| [`ui/`](desktop/src/main/kotlin/pixelplayer/desktop/ui/) | Экраны Compose, тема, плеер, списки и диалоги. |
| [`PlayerModel.kt`](desktop/src/main/kotlin/pixelplayer/desktop/PlayerModel.kt) | Медиатека, очередь, воспроизведение и связь между экранами и сервисами. |
| [`online/`](desktop/src/main/kotlin/pixelplayer/desktop/online/) | Медиасерверы, тексты, онлайн-источники и загрузки. |
| [`platform/`](desktop/src/main/kotlin/pixelplayer/desktop/platform/) | Хранилище учётных данных и адаптация к ОС. |
| [`src/test/`](desktop/src/test/) | Проверки логики, загрузок, сервера и сценариев обновления. |

## Упаковка

```bash
./gradlew -p desktop createDistributable
./gradlew -p desktop packagePortableZip
```

Gradle создаёт приложение и переносимый архив. DEB, RPM и AppImage собирает [скрипт упаковки Linux](.github/scripts/package_linux.sh). В CI предусмотрены собственные runner для amd64 и arm64.

## Как внести изменения

Начните с задачи BMad, если каталог задач доступен в рабочей копии. Проверьте изменённый сценарий из обычного приложения, запустите подходящие тесты и перечислите результаты в описании PR. Для изменений общего кода укажите, какие платформенные проверки выполнены.

Ветку ведёт **velarance**. [Лицензия](LICENSE) · [Сторонние компоненты](desktop/THIRD_PARTY_NOTICES.md)
