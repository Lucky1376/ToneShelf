**Русский** | [Английский](README.md)

<p align="center">
  <img src="docs/toneshelf-hero.svg" width="640" alt="Иллюстрированный логотип ToneShelf с пластинкой">
</p>

<p align="center">Музыкальный плеер для вашей коллекции и музыкальных серверов на Windows и Linux. На базе PixelPlayerOSS.</p>

<!-- badges:top -->

<p align="center">
  <a href="https://github.com/Lucky1376/ToneShelf/releases/tag/ToneShelf-v0.4.0"><img src="docs/badges/badge-release.ru.svg" alt="Релиз: 0.4.0"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/releases"><img src="docs/badges/badge-downloads.ru.svg" alt="Скачивания: 33"></a>
  <a href="https://github.com/Lucky1376/ToneShelf/stargazers"><img src="docs/badges/badge-stars.ru.svg" alt="Звёзды: 3"></a>
  <a href="LICENSE"><img src="docs/badges/badge-license.ru.svg" alt="Лицензия: GPL-3.0+"></a>
</p>

<!-- /badges:top -->

<p align="center">
  <a href="https://github.com/Lucky1376/ToneShelf/releases">Скачать для Windows</a>
  ·
  <a href="#linux">Скачать для Linux</a>
  ·
  <a href="#галерея">Галерея</a>
  ·
  <a href="#возможности">Возможности</a>
  ·
  <a href="#обновления">Обновления</a>
  ·
  <a href="#сборка-из-исходников">Сборка из исходников</a>
</p>

![Главная ToneShelf 0.4.0 с коллажем микса дня, недавними прослушиваниями и обновлённым плеером](docs/toneshelf-preview.webp)

## Галерея

| Плейлисты | Жанры |
| :---: | :---: |
| <a href="docs/toneshelf-playlists.webp"><img src="docs/toneshelf-playlists.webp" width="420" alt="Шесть плейлистов с коллажами обложек, именами исполнителей и кнопками воспроизведения"></a> | <a href="docs/toneshelf-genres.webp"><img src="docs/toneshelf-genres.webp" width="420" alt="Восемь цветных плиток жанров с обложками под углом"></a> |

| Исполнители | Синхронный текст |
| :---: | :---: |
| <a href="docs/toneshelf-artists.webp"><img src="docs/toneshelf-artists.webp" width="420" alt="Восемь карточек исполнителей с круглыми, фигурными и скруглёнными обложками"></a> | <a href="docs/toneshelf-lyrics.webp"><img src="docs/toneshelf-lyrics.webp" width="420" alt="Синхронный текст на всё окно с выделенной текущей строкой"></a> |

<details>
  <summary>Развёрнутый и компактный плеер</summary>

<p align="center">
  <a href="docs/toneshelf-player.webp"><img src="docs/toneshelf-player.webp" width="840" alt="Плеер на всё окно с обложкой, волнистой шкалой и обновлёнными кнопками управления"></a>
</p>

<p align="center">
  <a href="docs/toneshelf-compact-player.webp"><img src="docs/toneshelf-compact-player.webp" width="38%" alt="Главная ToneShelf с миксом дня и обновлённым мини-плеером в узком окне"></a>
  <a href="docs/toneshelf-compact-lyrics.webp"><img src="docs/toneshelf-compact-lyrics.webp" width="38%" alt="Синхронный текст песни в узком окне ToneShelf"></a>
</p>

</details>

## Скачать

### Windows

В сборки для Windows x64 уже входит среда Java. Чтобы обновить установленный плеер, закройте ToneShelf и запустите новый EXE или MSI. Ниже указаны файлы текущего опубликованного релиза. [Все релизы](https://github.com/Lucky1376/ToneShelf/releases)

<!-- badges:packages -->

| Пакет | Как использовать |
| --- | --- |
| <a href="https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.4.0/ToneShelf-0.4.0.exe"><img src="docs/badges/badge-exe.svg" alt="EXE: 2"></a> | Запустите установщик. |
| <a href="https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.4.0/ToneShelf-0.4.0.msi"><img src="docs/badges/badge-msi.svg" alt="MSI: 1"></a> | Установите через Windows Installer. |
| <a href="https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.4.0/ToneShelf-0.4.0-windows-x64.zip"><img src="docs/badges/badge-zip.svg" alt="Portable ZIP: 1"></a> | Распакуйте весь архив и запустите `ToneShelf.exe`. |
| [ZIP с исходниками](https://github.com/Lucky1376/ToneShelf/releases/tag/ToneShelf-v0.4.0) | Скачайте исходники релиза. |

<!-- /badges:packages -->

При первом запуске добавьте папку с музыкой или откройте отдельный аудиофайл. ToneShelf создаёт локальный индекс коллекции и воспроизводит музыку офлайн.

ToneShelf хранит индекс медиатеки, настройки и параметры окна в `%LOCALAPPDATA%\ToneShelf`. При первом запуске плеер импортирует существующий профиль PixelPlayerOSS Desktop. Музыка и ранее скачанные треки остаются на прежних местах.

Чтобы удалить программу, закройте плеер и запустите `Uninstall ToneShelf.exe` рядом с `ToneShelf.exe` в папке установки. Windows Installer удалит программу и сохранит профиль и музыку.

### Linux

Выберите **amd64** для компьютеров с процессорами Intel или AMD и **arm64** для 64-битных ARM. В именах AppImage этим архитектурам соответствуют **x86_64** и **aarch64**. Во все пакеты для Linux входят Java и FFmpeg. [Все релизы](https://github.com/Lucky1376/ToneShelf/releases)

| Пакет | Как использовать |
| --- | --- |
| DEB | Установите через APT на Debian или Ubuntu. |
| RPM | Установите через DNF на Fedora. |
| ZIP | Распакуйте весь архив и запустите `ToneShelf/bin/ToneShelf`. |
| AppImage | Разрешите выполнение файла и запустите его. Если FUSE недоступен, используйте `--appimage-extract-and-run`. |

Аудиоустройство выбирается в системных настройках. Для значка в трее нужна панель с поддержкой StatusNotifierItem. Выберите **Настройки → Оформление → Сворачивание окна → В трей** и нажмите **Ctrl+M**, чтобы свернуть плеер. Чтобы сохранять пароли и токены, включите службу Secret Service и установите `secret-tool` (пакет `libsecret-tools` для Debian и Ubuntu или `libsecret` для Fedora и Arch).

## Обновления

На Windows откройте **Настройки → О приложении → Проверить обновления**. Если на GitHub есть более новая версия, можно прочитать список изменений и скачать установщик. ToneShelf показывает прогресс скачивания и проверяет контрольную сумму SHA-256. По кнопке **Установить обновление** плеер закроется и запустит установщик.

Переключатель **«Сообщать о новой версии при запуске»** включён по умолчанию. Его можно выключить в том же разделе и проверять обновления вручную.

На Linux закройте ToneShelf и установите или распакуйте новый пакет из релиза. Сохраните профиль пользователя, чтобы оставить медиатеку и настройки.

## Возможности

### Главная и медиатека

- Запускайте **«Микс дня»** по порядку или вперемешку прямо с главной. В коллаже микса пять обложек. Если настроен провайдер ИИ, можно по желанию собрать микс на сегодня из своей медиатеки.
- Просматривайте исполнителей, плейлисты и жанры плитками или списком. Включайте и перемешивайте плейлист с карточки или изнутри. На карточке видны коллаж из обложек и краткий список исполнителей. Плейлисты можно импортировать и экспортировать в M3U.
- Смотрите релизы исполнителя по годам. Установите своё фото или выберите источник фотографий Deezer или Wikimedia Commons через MusicBrainz.

### Плеер и тексты

- Размещайте плеер слева или справа. Разворачивайте его на всё окно или сужайте окно до мини-плеера. Кнопки в обоих режимах анимируются при нажатии. Перетяните обложку вбок и отпустите, чтобы сменить трек. Есть воспроизведение без пауз, плавные переходы, десятиполосный эквалайзер и выбор аудиовыхода Windows.
- Ищите тексты по семи источникам с отдельными переключателями. Видно, какие источники ответили, откуда пришёл результат и есть ли у него тайминги. Можно открывать встроенные тексты, LRC и TTML, править синхронизацию и записывать сохранённые тексты в поддерживаемые аудиофайлы за один проход.
- Меняйте размер текста через **Ctrl + колесо мыши**. Настройте, через сколько строк начнётся усиленное размытие и будет ли вращаться маленькая пластинка. Во вступлении и на инструментальных паузах, определяемых по таймингам, появляются анимированные ноты.

### Онлайн-поиск

- Ищите музыку в медиатеке, Soulseek и JioSaavn с одного экрана. Каждый сервис включается отдельно. **Ctrl + колесо мыши** меняет масштаб результатов.
- Запускайте результаты JioSaavn по очереди, следите за буферизацией и скачивайте текущий трек из плеера. Подгрузка обложек в поиске включается отдельно.
- Выбирайте папки для загрузок в разделе **Настройки → Онлайн-сервисы**. Для Soulseek и JioSaavn можно настроить SOCKS5- или HTTP-прокси.

### Музыкальные серверы и плейлисты от ИИ

- Воспроизводите и скачивайте музыку с Navidrome, Subsonic и Jellyfin. Локальная коллекция и индекс медиатеки доступны офлайн.
- Собирайте плейлисты по описанию из локальных треков и треков, добавленных в медиатеку с серверов. Для OpenAI и совместимых сервисов можно задать адрес, модель, таймаут и системный промпт. Используйте готовые промпты или сохраняйте свои. Для веб-поиска нужны модель и сервер с поддержкой инструмента `web_search` в Responses API.
- Перед отправкой диалог показывает адрес назначения и состав данных. В подробном режиме можно отправить до 2400 символов сохранённого или встроенного текста **на трек**. Режим экономии отбирает меньше кандидатов и исключает тексты из запроса.

ToneShelf использует Material 3 Expressive, поддерживает светлую и тёмную темы, свой цвет акцента и управление из трея. Интерфейс доступен на русском, английском и упрощённом китайском.

## Сборка из исходников

### Windows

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

### Linux

Запустите Gradle Wrapper на amd64 или arm64 с JDK 21.

```bash
./gradlew -p desktop test
./gradlew -p desktop run
./gradlew -p desktop packagePortableZip
```

Готовые файлы появятся в `desktop/build/compose/binaries/main/`. Модуль настольного приложения использует Kotlin/JVM, Compose Multiplatform, FFmpeg и SQLite.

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
