**Русский** | [Английский](README.md)

<p align="center">
  <img src="docs/toneshelf-hero.svg" width="640" alt="Иллюстрированный логотип ToneShelf с пластинкой">
</p>

<p align="center">Офлайн-плеер для Windows на основе PixelPlayerOSS.</p>

<p align="center">
  <a href="https://github.com/Lucky1376/ToneShelf/releases"><img alt="Последний релиз" src="https://img.shields.io/github/v/release/Lucky1376/ToneShelf?include_prereleases&amp;sort=date&amp;style=for-the-badge&amp;label=Latest%20release&amp;logo=github&amp;color=a68beb"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/releases"><img alt="Загрузки" src="https://img.shields.io/github/downloads/Lucky1376/ToneShelf/total?style=for-the-badge&amp;label=Downloads&amp;logo=github&amp;color=d2946d"></a>
  <a href="LICENSE"><img alt="Лицензия GPL-3.0-or-later" src="https://img.shields.io/badge/license-GPL--3.0--or--later-7065ba?style=for-the-badge"></a>
</p>

<p align="center">
  <a href="https://github.com/Lucky1376/ToneShelf/releases">Скачать для Windows</a>
  ·
  <a href="#возможности">Возможности</a>
  ·
  <a href="#сборка-из-исходников">Сборка из исходников</a>
</p>

<img src="docs/toneshelf-preview.webp" alt="ToneShelf на Windows с примером коллекции альбомов и панелью «Сейчас играет»">

## Скачать

В сборку для Windows x64 уже входит среда Java. Откройте [страницу релизов](https://github.com/Lucky1376/ToneShelf/releases) и выберите пакет.

| Файл | Как использовать |
| --- | --- |
| `ToneShelf-0.1.0.exe` | Запустить установщик. |
| `ToneShelf-0.1.0.msi` | Установить через Windows Installer. |
| `ToneShelf-0.1.0-windows-x64.zip` | Распаковать всю папку и запустить `ToneShelf.exe` внутри неё. |
| `ToneShelf-0.1.0-source.zip` | Скачать исходники релиза. |

При первом запуске добавьте папку с музыкой или откройте отдельный аудиофайл. ToneShelf создаёт локальный индекс коллекции и воспроизводит музыку офлайн.

При переходе с PixelPlayerOSS Desktop сначала закройте плеер. ToneShelf использует прежний профиль в `%LOCALAPPDATA%\PixelPlayerOSS\Desktop`. В нём лежат индекс медиатеки, настройки и параметры окна. Музыка остаётся в добавленных папках.

Чтобы удалить программу, закройте плеер и запустите `Uninstall ToneShelf.exe` рядом с `ToneShelf.exe` в папке установки. Windows Installer удалит программу и сохранит профиль и музыку.

## Возможности

- **Медиатека.** Альбомы в виде сетки или списка, поиск треков, альбомов и артистов по нескольким полям. Избранное, импорт и экспорт плейлистов M3U, история прослушиваний.
- **Воспроизведение.** Очередь, перемешивание, повторы, таймер сна. Воспроизведение без пауз между треками, плавные переходы и десятиполосный эквалайзер. Пауза, продолжение и смена трека через панель Windows.
- **Тексты и теги.** Синхронизация встроенных текстов, файлов LRC и TTML. Редактирование таймингов, тегов и обложек. Поиск через LRCLIB можно включить в настройках.
- **Оформление.** Material 3 Expressive, светлая и тёмная темы, цвета из обложек альбомов и собственные фотографии исполнителей.
- **Музыкальные серверы.** Воспроизведение и скачивание с Navidrome, других серверов Subsonic и Jellyfin. Фотографии исполнителей из Deezer и поиск данных в MusicBrainz доступны по желанию.

## Сборка из исходников

Клонируйте ветку `windows` и запустите Gradle Wrapper на Windows x64 с JDK 21. Ветка `main` содержит исходный проект Android и его историю.

```powershell
git clone --branch windows https://github.com/Lucky1376/ToneShelf.git
cd ToneShelf
.\gradlew.bat -p desktop test
.\gradlew.bat -p desktop run
```

Для сборки пакетов нужен WiX Toolset 3.14.1. Передайте папку с `candle.exe` и `light.exe` через параметр `-PwixToolsetDir`. [Релизы WiX](https://github.com/wixtoolset/wix3/releases/tag/wix3141rtm)

```powershell
.\gradlew.bat -p desktop "-PwixToolsetDir=C:\tools\wix" packagePortableZip packageExe packageMsi
```

Готовые файлы появятся в `desktop/build/compose/binaries/main/`. Модуль для Windows использует Kotlin/JVM, Compose Multiplatform, FFmpeg и SQLite.

## Лицензия и авторы

ToneShelf вырос из PixelPlayerOSS. Оригинальный проект поддерживает lostf1sh. Автор логотипа PixelPlayerOSS — Aureal. [Оригинальный проект](https://github.com/PixelPlayerHQ/PixelPlayerOSS) · [lostf1sh](https://github.com/lostf1sh) · [Aureal](https://github.com/NPSummers)

Проект распространяется по GNU General Public License версии 3 или более поздней (`GPL-3.0-or-later`). [Лицензия](LICENSE) · [Уведомления о зависимостях](desktop/THIRD_PARTY_NOTICES.md)

```
PixelPlayerOSS
Copyright (C) 2026 Theo Vilardo

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program.  If not, see <https://www.gnu.org/licenses/>.
```
