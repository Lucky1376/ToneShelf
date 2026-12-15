**Русский** · [English](README.md)

<p align="center">
  <img src="docs/toneshelf-hero.svg" width="920" alt="Баннер ToneShelf">
</p>

<h1 align="center">ToneShelf</h1>
<p align="center">Музыкальная медиатека и плеер для Windows, Linux и Android.</p>
<p align="center"><a href="https://github.com/Lucky1376/ToneShelf/releases">Открыть релизы</a> · <a href="#downloads">Выбрать платформу</a></p>

## ToneShelf на компьютере

<table>
  <tr><th>Windows</th><th>Linux</th></tr>
  <tr>
    <td><img src="docs/toneshelf-preview.webp" width="530" alt="Главная ToneShelf и плеер на Windows"></td>
    <td><img src="docs/toneshelf-linux.webp" width="530" alt="Главная ToneShelf с альбомами на Linux"></td>
  </tr>
</table>

## ToneShelf на Android

<p align="center">
  <img src="android/assets/toneshelf-icon.webp" width="82" alt="Значок приложения ToneShelf">
</p>
<p align="center">
  <img src="docs/screenshots/android-home.webp" width="225" alt="Микс дня и мини-плеер ToneShelf на Android">
  <img src="docs/screenshots/android-ai-playlist.webp" width="225" alt="Создание плейлиста с ИИ в ToneShelf на Android">
</p>

## Возможности

- **Своя медиатека.** Собирайте локальные файлы, сортируйте музыку по альбомам, исполнителям и жанрам. Подключайте Navidrome, Subsonic или Jellyfin, чтобы слушать коллекцию с сервера.
- **Тексты в такт.** Открывайте встроенные тексты или ищите совпадения онлайн. При наличии пословных таймингов слова подсвечиваются по ходу песни. Синхронизированный текст доступен в полном плеере и компактной панели.
- **Микс дня и плейлисты.** Возвращайтесь к знакомым трекам с миксом дня или составьте плейлист с ИИ через настроенного провайдера. Проверьте подборку перед сохранением.
- **Оформление и загрузки.** Подберите тему, настройте очередь и сохраняйте музыку для офлайн-прослушивания там, где это поддерживает выбранный источник.

<a name="downloads"></a>

## Как выбрать сборку

| Платформа | Что выбрать |
| --- | --- |
| Windows | Для x64 доступен установщик или переносимый ZIP. |
| Linux | Выберите amd64 или arm64. Подойдут DEB, RPM, AppImage или переносимый ZIP для вашего дистрибутива. |
| Android | Нужен Android 11 или новее. Для современных телефонов обычно подходит APK arm64-v8a. Android пока в предрелизной разработке. |

Доступные сборки и контрольные суммы указаны на странице каждого опубликованного релиза. [Релизы ToneShelf](https://github.com/Lucky1376/ToneShelf/releases)

## Авторы, лицензия и исходники

**rizza** ведёт Windows и Android. **velarance** ведёт Linux. В основе проекта PixelPlayerOSS, который поддерживает lostf1sh. Оригинальный знак PixelPlayerOSS разработал Aureal. [PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS)

ToneShelf распространяется по GPL-3.0-or-later. [Лицензия](LICENSE) · [Документация источников](docs/sources.md)

Руководства для разработчиков находятся в платформенных ветках.

- [Windows · `windows-v0.5.0`](https://github.com/Lucky1376/ToneShelf/tree/windows-v0.5.0)
- [Linux · `linux-v0.5.0`](https://github.com/Lucky1376/ToneShelf/tree/linux-v0.5.0)
- [Android · `android-1.0.0`](android/README.md) — копия руководства из локальной Android-ветки.
