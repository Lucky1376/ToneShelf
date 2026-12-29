# ToneShelf · Сайт / Website

[lucky1376.github.io/ToneShelf](https://lucky1376.github.io/ToneShelf/) · [По-русски](#ru) · [English](#en)

<a id="ru"></a>

## Разработка

Ветка `site` нужна для разработки. В `toneshelf` переносим проверенные исходники в тот же каталог `site/`. Сайт работает в браузере без серверной логики. Музыка, обложки, шрифты и снимки интерфейса загружаются с самого сайта. При открытии страницы музыка не запускается.

Клонируйте репозиторий целиком. Галерея использует снимки из [docs/screenshots/1.1.0](../docs/screenshots/1.1.0). Нужен Node.js 22.18 или новее. Из корня репозитория выполните команды ниже.

```sh
cd site
npm ci
npm run dev
```

- `npm test` проверяет треки, битрейт, синхронизацию текста, очередь, формы обложек обеих платформ и выбор сборки.
- `npm run build` проверяет TypeScript и создаёт статические файлы в `site/dist/`. Для проверки запустите `npm run preview`.
- При изменении сайта или снимков экрана в `toneshelf` [GitHub Actions](../.github/workflows/site-pages.yml) запускает тесты, собирает сайт и публикует только `site/dist/` на GitHub Pages. В сборки плеера и архив исходников приложения сайт не входит.

### Как заменить музыку

1. В `public/audio/` лежат пять инструментальных демо по 24 секунды. Текст показывает, как работает синхронизация. Для замены используйте только MP3-фрагменты, разрешённые для публикации.
2. Обновите [src/tracks.ts](src/tracks.ts). Имя файла без расширения совпадает с `id`. Укажите название, исполнителя, темп, цвета и изображения. В `lines` задайте время начала каждой строки в секундах от начала фрагмента. Первую строку начните с нуля. Количество строк в обеих версиях должно совпадать.
3. Выполните `npm run peaks` с FFmpeg в PATH или задайте переменную `FFMPEG` с путём к исполняемому файлу. Добавьте обновлённый [src/peaks.json](src/peaks.json) к изменениям. Готовая шкала появляется до загрузки звука.
4. Проверьте оба вида плеера, переключение языка и перемотку в браузере. Для языка можно добавить `?lang=ru` или `?lang=en` к адресу.

Для нового релиза сверьте версию, код APK и имена файлов в [src/release.ts](src/release.ts) с опубликованным релизом. Обновите подсказки в [src/Download.vue](src/Download.vue). Сайт не опрашивает API GitHub.

<a id="en"></a>

## Development

Develop on `site` and bring the reviewed sources into the same `site/` directory on `toneshelf`. The website runs entirely in the browser. Audio, artwork, fonts and screenshots are served as static files. Playback starts only on user input.

Clone the whole repository. The gallery uses [docs/screenshots/1.1.0](../docs/screenshots/1.1.0). With Node.js 22.18 or newer, run the commands below from the repository root.

```sh
cd site
npm ci
npm run dev
```

- `npm test` checks the tracks, bitrate, timed lyrics, queue, cover shapes for both platforms and download selection.
- `npm run build` checks TypeScript and generates static files in `site/dist/`. Use `npm run preview` to check the output.
- When the site or screenshots change on `toneshelf`, [GitHub Actions](../.github/workflows/site-pages.yml) runs the tests, builds the site and publishes only `site/dist/` to GitHub Pages. The app builds and source archive exclude the website.

### Replace the music

1. The five 24-second instrumentals in `public/audio/` use example text to demonstrate lyric timing. Use only MP3 excerpts cleared for publication when replacing them.
2. Update [src/tracks.ts](src/tracks.ts). Match each `id` to the MP3 filename without the extension. Set the title, artist, tempo, colors and images. Each `lines` value is the start of a line in seconds relative to the excerpt. Start at zero and provide one line per timestamp in both languages.
3. Run `npm run peaks` with FFmpeg on PATH or set the `FFMPEG` environment variable to its executable. Include the updated [src/peaks.json](src/peaks.json) in the change. The waveform renders before the audio loads.
4. Try both player layouts, switch languages and seek through the clips in a browser. Append `?lang=ru` or `?lang=en` to choose a language.

For a new release, check the version, APK code and filenames in [src/release.ts](src/release.ts) against the published assets. Update the install notes in [src/Download.vue](src/Download.vue). The site never polls the GitHub API.

## Лицензии / Licenses

[ToneShelf](../LICENSE) · [Google Sans Flex](public/fonts/OFL.txt) · [Vue](public/licenses/Vue.txt) · [Material Design Icons](public/licenses/MaterialDesignIcons.txt) · [Apache 2.0](public/licenses/Apache-2.0.txt)
