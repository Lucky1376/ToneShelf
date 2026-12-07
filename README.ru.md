**Русский** | [Английский](README.md)

<p align="center">
  <img src="docs/toneshelf-hero.svg" width="640" alt="Иллюстрированный логотип ToneShelf с пластинкой">
</p>

<p align="center">Офлайн-плеер для Windows на основе PixelPlayerOSS.</p>

<!-- badges:top -->

<p align="center">
  <a href="https://github.com/Lucky1376/ToneShelf/releases/tag/ToneShelf-v0.2.0"><img src="docs/badges/badge-release.ru.svg" alt="Релиз: 0.2.0"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/releases"><img src="docs/badges/badge-downloads.ru.svg" alt="Скачивания: 11"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/stargazers"><img src="docs/badges/badge-stars.ru.svg" alt="Звёзды: 2"></a>
  <a href="LICENSE"><img src="docs/badges/badge-license.ru.svg" alt="Лицензия: GPL-3.0+"></a>
</p>

<!-- /badges:top -->

<p align="center">
  <a href="https://github.com/Lucky1376/ToneShelf/releases">Скачать для Windows</a>
  ·
  <a href="#возможности">Возможности</a>
  ·
  <a href="#обновления">Обновления</a>
  ·
  <a href="#сборка-из-исходников">Сборка из исходников</a>
</p>

![ToneShelf на Windows воспроизводит Morning Satellites. Слева коллекция альбомов, справа плеер с текущей строкой текста](docs/toneshelf-preview.webp)

<p align="center">
  <a href="docs/toneshelf-compact-library.webp"><img src="docs/toneshelf-compact-library.webp" width="38%" alt="Список треков и мини-плеер ToneShelf в узком окне"></a>
  <a href="docs/toneshelf-compact-lyrics.webp"><img src="docs/toneshelf-compact-lyrics.webp" width="38%" alt="Синхронный текст песни в узком окне ToneShelf"></a>
</p>

## Скачать

В **0.2.0** появились обновления из приложения и перенос профиля. Чтобы обновиться с первого публичного превью **0.1.0**, закройте плеер и запустите новый установщик EXE или MSI.

В сборки для Windows x64 уже входит среда Java. Установщики и портативный ZIP доступны на [странице релизов](https://github.com/Lucky1376/ToneShelf/releases).

<!-- badges:packages -->

| Пакет | Как использовать |
| --- | --- |
| <a href="https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.2.0/ToneShelf-0.2.0.exe"><img src="docs/badges/badge-exe.svg" alt="EXE: 1"></a> | Запустите установщик. |
| <a href="https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.2.0/ToneShelf-0.2.0.msi"><img src="docs/badges/badge-msi.svg" alt="MSI: 0"></a> | Установите через Windows Installer. |
| <a href="https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.2.0/ToneShelf-0.2.0-windows-x64.zip"><img src="docs/badges/badge-zip.svg" alt="Portable ZIP: 0"></a> | Распакуйте весь архив и запустите `ToneShelf.exe`. |
| [ZIP с исходниками](https://github.com/Lucky1376/ToneShelf/releases/tag/ToneShelf-v0.2.0) | Скачайте исходники релиза. |

<!-- /badges:packages -->

При первом запуске добавьте папку с музыкой или откройте отдельный аудиофайл. ToneShelf создаёт локальный индекс коллекции и воспроизводит музыку офлайн.

ToneShelf хранит индекс медиатеки, настройки и параметры окна в `%LOCALAPPDATA%\ToneShelf`. При первом запуске плеер импортирует существующий профиль PixelPlayerOSS Desktop. Музыка и ранее скачанные треки остаются на прежних местах.

Чтобы удалить программу, закройте плеер и запустите `Uninstall ToneShelf.exe` рядом с `ToneShelf.exe` в папке установки. Windows Installer удалит программу и сохранит профиль и музыку.

## Обновления

Откройте **Настройки → О приложении → Проверить обновления**. Если на GitHub есть более новая версия, можно прочитать список изменений и скачать установщик. ToneShelf показывает прогресс скачивания и проверяет контрольную сумму SHA-256. По кнопке **Установить обновление** плеер закроется и запустит установщик.

Переключатель **«Сообщать о новой версии при запуске»** включён по умолчанию. Его можно выключить в том же разделе и проверять обновления вручную.

<details>
  <summary>Показать раздел «О приложении»</summary>

  <img src="docs/toneshelf-updates.webp" alt="Раздел «О приложении» ToneShelf с номером версии, статусом проверки и переключателем уведомлений при запуске">
</details>

## Возможности

- **Медиатека.** Альбомы в виде сетки или списка, релизы по годам и собственные фотографии исполнителей. Поиск по трекам, альбомам и исполнителям, сортировка, избранное, импорт и экспорт плейлистов M3U и история прослушиваний.
- **Воспроизведение.** Запускайте треки прямо из очереди и меняйте их порядок перетаскиванием. Есть перемешивание, повторы и таймер сна. В плеере доступны выбор аудиовыхода, воспроизведение без пауз, плавные переходы и десятиполосный эквалайзер. Управлять воспроизведением можно через панель Windows.
- **Тексты и теги.** Текущая строка над плеером и полный синхронный текст. Поддерживаются встроенные тексты, LRC и TTML. Можно править тайминги, теги и обложки, а также включить поиск через LRCLIB.
- **Интерфейс Windows.** Боковой плеер в широком окне и мини-плеер в узком. Светлая и тёмная темы Material 3 Expressive, выбор акцента и сворачивание в трей. Интерфейс доступен на русском, английском и упрощённом китайском.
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
