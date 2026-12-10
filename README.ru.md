**Русский** | [Английский](README.md)

<p align="center">
  <img src="docs/toneshelf-hero.svg" width="640" alt="Иллюстрированный логотип ToneShelf с пластинкой">
</p>

<p align="center">Музыкальный плеер для локальной коллекции и музыкальных серверов на Linux. На базе PixelPlayerOSS.</p>

[Скачать для Linux](#скачать) · [Все релизы](https://github.com/Lucky1376/ToneShelf/releases)

![Главная ToneShelf на Linux с миксом дня и альбомами из медиатеки](docs/toneshelf-linux.webp)

## Скачать

[Превью 0.5.0-linux.4](https://github.com/Lucky1376/ToneShelf/releases/tag/ToneShelf-v0.5.0-linux.4) · [SHA256SUMS](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/SHA256SUMS)

Выберите **amd64** для компьютеров с процессорами Intel или AMD и **arm64** для 64-битных ARM. В именах AppImage этим архитектурам соответствуют **x86_64** и **aarch64**. Во все пакеты входят Java и FFmpeg.

| Пакет | amd64 | arm64 | Как использовать |
| --- | --- | --- | --- |
| DEB | [amd64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-debian-amd64.deb) | [arm64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-debian-arm64.deb) | Установите через APT на Debian или Ubuntu. |
| RPM | [amd64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-fedora-amd64.rpm) | [arm64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-fedora-arm64.rpm) | Установите через DNF на Fedora. |
| ZIP | [amd64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-linux-amd64.zip) | [arm64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-linux-arm64.zip) | Распакуйте архив и запустите `ToneShelf/bin/ToneShelf`. |
| AppImage | [amd64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-x86_64.AppImage) | [arm64](https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v0.5.0-linux.4/ToneShelf-0.5.0-linux.4-aarch64.AppImage) | Сделайте файл исполняемым и запустите его. Если FUSE недоступен, используйте `--appimage-extract-and-run`. |

Аудиоустройство выбирается в системных настройках. Для значка в трее нужна панель с поддержкой StatusNotifierItem. Выберите **Настройки → Оформление → Сворачивание окна → В трей** и нажмите **Ctrl+M**, чтобы свернуть плеер. Чтобы сохранять пароли и токены, включите службу Secret Service и установите `secret-tool` (пакет `libsecret-tools` для Debian и Ubuntu или `libsecret` для Fedora и Arch).

## Обновления

Закройте ToneShelf и установите или распакуйте новый пакет из релиза. Сохраните профиль пользователя, чтобы оставить медиатеку и настройки. Профиль хранится в `$XDG_DATA_HOME/toneshelf`, по умолчанию в `~/.local/share/toneshelf`.

## Возможности

### Главная и медиатека

- Запускайте **«Микс дня»** по порядку или вперемешку прямо с главной. В коллаже микса пять обложек. Если настроен провайдер ИИ, можно по желанию собрать микс на сегодня из своей медиатеки.
- Просматривайте исполнителей, плейлисты и жанры плитками или списком. Включайте и перемешивайте плейлист с карточки или изнутри. На карточке видны коллаж из обложек и краткий список исполнителей. Плейлисты можно импортировать и экспортировать в M3U.
- Смотрите релизы исполнителя по годам. Установите своё фото или выберите источник фотографий Deezer или Wikimedia Commons через MusicBrainz.

### Плеер и тексты

- Размещайте плеер слева или справа. Разворачивайте его на всё окно или сужайте окно до мини-плеера. Кнопки в обоих режимах анимируются при нажатии. Перетяните обложку вбок и отпустите, чтобы сменить трек. Есть воспроизведение без пауз, плавные переходы, десятиполосный эквалайзер и системный аудиовыход.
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

Клонируйте ветку `linux-v0.5.0` на amd64 или arm64 с JDK 21.

```bash
git clone --branch linux-v0.5.0 https://github.com/Lucky1376/ToneShelf.git
cd ToneShelf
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
