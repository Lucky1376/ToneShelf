# Changelog

## 1.0.0

<a name="en"></a>

### What's new in 1.0.0

After 0.4.0, ToneShelf expands from Windows to Linux and Android. The desktop app adds VK Music integration and a unified downloads section, makes Navidrome easier to listen to offline, and displays synchronized lyrics down to individual words. The mobile app brings over key desktop features, including offline downloads and AI playlists built from your library, and more.

#### Windows and Linux

- **VK Music.** Sign in through the built-in browser to open your tracks and playlists or search the catalog. Play, queue, and download music right in ToneShelf.
- **Downloads in one place.** Tracks downloaded from your music server, Soulseek, JioSaavn, and VK Music appear on one screen. JioSaavn downloads now do a better job of preserving track titles, artists, and cover art.
- **Navidrome offline.** Server playlists appear in your library. Download individual tracks or entire collections, choose the quality you want, and listen to saved copies when the server is unavailable.
- **Word-by-word lyrics.** The full player and compact panel highlight words when word-level timestamps are available. Search results show whether lyrics are synced by word or by line.
- **AI mixes and playlists.** The mix creator has an animated preview. Refine your request, play the mix from the preview, give it a name, and save it.
- **Library and listening stats.** Search results update more smoothly, large lists are processed in the background, and the stats screen shows a chart, play counts, and rankings for tracks and artists. Track details now show the file path or stream source.
- **Updates and packages.** On Windows, release notes appear in the update dialog. Portable builds now verify the package before updating. Linux has a native file picker, a desktop menu entry, and updates with checksum verification.

#### Android

- **ToneShelf for your phone.** Built on PixelPlayerOSS, with extensive feature improvements, fixes, and optimizations.
- **Player and lyrics.** Improved artwork transitions, the mini-player, and transitions between screens. You can enable a compact lyrics widget above the player. When searching for synchronized lyrics, you can manually refine the title and artist.
- **AI playlists and Daily Mix.** Choose a model, use a saved prompt, and preview the mix before saving. ToneShelf considers your entire eligible library when building an AI playlist, including tracks from your server.
- **JioSaavn and Soulseek.** Both services are available in mobile search. Play JioSaavn tracks from the results, add them to the queue, or download them from the player. Soulseek supports search and downloads after you sign in or register.
- **Navidrome.** Downloaded tracks and their artwork are stored for offline playback. Choose original quality or MP3 and set the number of simultaneous downloads.
- **Backups and updates.** Export settings as <code>.tnpl</code> and import compatible PixelPlayerOSS <code>.pxpl</code> backups. The in-app updater shows APK download progress and verifies the signature before installation.

#### And much more, now available on every platform!

#### Credits

**rizza** · Windows and Android<br>
**velarance** · Linux<br>
The Android app is based on PixelPlayerOSS, maintained by **lostf1sh**. [ToneShelf project](https://github.com/Lucky1376/ToneShelf) · [PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS)

---

<a name="ru"></a>

### Что нового в 1.0.0

После 0.4.0 ToneShelf расширяется с Windows на Linux и Android. На компьютере появились интеграция с VK Музыкой и общий раздел загрузок, Navidrome удобнее слушать без сети, а плеер показывает синхронизированные тексты вплоть до отдельных слов. Мобильное приложение повторяет главные фишки десктопных версий, офлайн-загрузки, ИИ-плейлисты из медиатеки и не только.

#### Windows и Linux
- **VK Музыка.** Войдите в аккаунт через встроенный браузер, откройте свои треки и плейлисты или найдите музыку в каталоге. Воспроизведение, очередь и скачивание доступны прямо в ToneShelf.
- **Загрузки в одном разделе.** Скачанные треки с музыкального сервера, Soulseek, JioSaavn и VK Музыки собраны на одном экране. Для JioSaavn улучшено сохранение названий, исполнителей и обложек в скачанных файлах.
- **Navidrome без сети.** Серверные плейлисты доступны в медиатеке. Скачивайте отдельные треки или целые подборки, выбирайте нужное качество и слушайте сохранённые копии при недоступном сервере.
- **Тексты по словам.** Большой плеер и компактная панель подсвечивают слова при наличии соответствующих таймингов. В результатах поиска видно, синхронизирован текст по словам или по строкам.
- **Миксы и плейлисты с ИИ.** Окно подборки получило анимированный предпросмотр. Можно уточнить запрос, запустить результат из предпросмотра, дать подборке название и сохранить её.
- **Медиатека и статистика.** Поиск плавнее обновляет выдачу, обработка больших списков выполняется в фоне, а экран статистики показывает график, число прослушиваний и рейтинги треков и артистов. В сведениях о треке теперь видны путь к файлу или источник потока.
- **Обновления и пакеты.** На Windows описание релиза отображается прямо в окне обновления. Для переносимых сборок добавлена проверка пакета перед обновлением. На Linux доступны нативный выбор файлов, запуск из меню рабочего стола и обновления с проверкой контрольных сумм.

#### Android

- **ToneShelf для телефона.** В основу лёг PixelPlayerOSS с масштабными доработками функционала, исправлениями и оптимизацией.
- **Плеер и тексты.** Доработаны смена обложек, мини-плеер и переходы между экранами. Компактный виджет текста можно включить над плеером. При поиске синхронизированного текста можно вручную уточнить название и исполнителя.
- **ИИ-плейлисты и микс дня.** Выбирайте модель, используйте сохранённый запрос и просматривайте подборку перед сохранением. При составлении ИИ-плейлиста ToneShelf рассматривает всю подходящую медиатеку, включая серверные треки.
- **JioSaavn и Soulseek.** Оба сервиса доступны в мобильном поиске. Треки JioSaavn можно слушать из выдачи, ставить в очередь и скачивать из плеера. Soulseek поддерживает поиск и скачивание после входа/регистрации.
- **Navidrome.** Скачанные треки и их обложки хранятся для офлайн-воспроизведения. Можно выбрать оригинальное качество или MP3 и настроить число одновременных загрузок.
- **Резервные копии и обновления.** Настройки экспортируются в формате <code>.tnpl</code>. Поддерживается импорт совместимых копий PixelPlayerOSS <code>.pxpl</code>. Встроенное обновление показывает ход загрузки APK и проверяет подпись перед установкой.

#### И еще много чего другого уже доступно на всех платформах!

#### Авторы

**rizza** · Windows и Android<br>
**velarance** · Linux<br>
В основе Android-версии лежит PixelPlayerOSS, который поддерживает **lostf1sh**. [Проект ToneShelf](https://github.com/Lucky1376/ToneShelf) · [PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS)

---

## 0.5.0

### English

- ToneShelf adds desktop builds for Linux amd64 and arm64 in DEB, RPM, ZIP and AppImage formats.
- The listening statistics screen shows plays, unique tracks and highlights for the selected period.
- Windows displays formatted release notes in its update dialog.
- Navidrome playlists appear in the library. ToneShelf restores the server connection on startup, downloads playlist tracks for offline listening and plays downloaded copies from disk when available.

### Русский

- Добавлены сборки ToneShelf для Linux amd64 и arm64 в форматах DEB, RPM, ZIP и AppImage.
- Экран статистики показывает прослушивания, число разных треков и итоги за выбранный период.
- В Windows описание релиза отображается с форматированием в диалоге обновления.
- Плейлисты Navidrome отображаются в медиатеке. ToneShelf восстанавливает подключение при запуске, скачивает треки из плейлистов и воспроизводит скачанные копии с диска.
