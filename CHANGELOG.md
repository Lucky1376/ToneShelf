# Changelog

## 1.1.0

<a name="en"></a>

### What's new in 1.1.0
Play a favorite song. Press **F11** on your computer or choose **Stand mode** on your phone.<br>
We redesigned full-screen playback and brought it to Android. Try **Live cover** to see petals cut from the artwork move to the beat.<br>
Want to sing along? Open the lyrics beside the cover. The controls fade away as the words light up.

#### Yandex Music comes to ToneShelf
**Windows, Linux and Android** now support Yandex Music. Sign in under Music services and play My Wave.<br>
Hear something good? Like it or save it to a playlist. You can even make a private one.<br>
Full playback requires Yandex Plus.

#### VK Music is now on Android
Explore My Music, playlists, For You and the VK catalog. The sign-in window closes when VK confirms access.<br>
Choose a download folder. ToneShelf saves the title, artist, album and artwork when available.<br>
Playback and downloads depend on the stream VK provides.

**Desktop VK search** now covers albums, artists and playlists. Filter by your own music or explore For You.<br>
Use several VK accounts? Check the track preview before connecting to make sure VK opened the right one.

##### Search and artist pages in both services
- Search results now appear as you type.
- Playing a collaboration? Pick which artist to visit right from the player.
- Find top tracks, albums and singles on artist pages. Yandex Music lists guest appearances separately.

#### Play back a whole day
What did you play on the way home on the first day of summer? Open the new **listening calendar** in Stats.<br>
Pick June 1 to play that day again.<br>
Played one song five times in a row? You'll hear it five times. **Time Machine** keeps every repeat in order.

- **ToneShelf Wrapped** now recaps each month. Yearly recaps debut on desktop and get more detail on Android.
- See **records and streaks**, first listens by artist, albums you returned to and your most skipped songs.
- Explore **musical eras** on the new **taste map**. Replay old favorites or see who recorded together on desktop.

**Stats and Wrapped** count local tracks and your own Navidrome, Subsonic and Jellyfin libraries.<br>
We exclude music services, including downloads we can trace to a service.

#### Put your favorite part on repeat
In **Moments**, mark both ends of a guitar solo, name it and switch on **A–B repeat**. Fine-tune either end to 0.1 seconds.<br>
The new **Waveform** seek bar shows exactly where the instruments fall quiet and come back in.<br>
On Android, hold to zoom in. Add an end time to any old bookmark to loop it.

#### Share the line that stuck with you
Open **Track card** in the player. Keep the cover, title and artist or add up to four lines. On Android, hold a lyric to start.<br>
Choose a background, palette, text size and optional quote marks. Save a PNG or share it on your phone.

- All platforms support square, 4:5, 9:16 and 16:9 cards.
- On desktop, we also added 3:4 and 2:3. Set the shorter edge to 720, 1080 or 1440 pixels.

#### What's new in the library
**Set your own smart playlist rules.** Try favorites you haven't heard in a while. Preview before saving.<br>
**Library check** flags possible duplicates, missing covers, incomplete tags and missing files. It leaves every file untouched.

#### More on Windows and Linux

##### One player, two monitors
Keep the player on a second monitor or float a single lyric line above your work. Use the cover, a color from it or your own background color.<br>
Hover over the new **mini-player** to reveal controls or pin it open. Resize either window from an edge or corner.

##### Make F11 your own
- Try ten visualizers and a live background. Adjust how much each reacts to the beat.
- Put the lyrics on either side of the cover. Show one line or the entire song, then adjust size, alignment and blur.
- Hold **Ctrl** and scroll over the cover to resize it. Right-click to change its shape.
- Save artwork, theme, lyrics and effects in **My styles**. Move styles between computers as JSON.

##### Keep music and controls within reach
- **Ctrl+K** finds songs, albums, artists, playlists and settings. Change the shortcut or let it work outside ToneShelf while it runs.
- New **sound profiles** recall volume, EQ and effects as you switch outputs.
- **Game mode** cuts animation. Set an F11 frame limit from 24 to 144 fps.

##### Downloads now appear in your library
Songs from Soulseek, JioSaavn and VK Music now appear in search and on artist pages without adding the folder yourself.

- Rescan with just download folders. Overlapping paths no longer duplicate files.
- Fixed FLAC tag saving. Renaming a track now preserves the album artist.
- Playlists keep artist credits on untagged downloads. New embedded artwork replaces stale VK images.
- Embedding lyrics no longer makes a track disappear from Downloads.

##### Other desktop improvements
- Restored the track list and playback buttons on VK artist pages that showed only albums.
- Reduced stutter when opening lyrics and the queue for the first time. Large libraries reuse artist and album indexes.
- Updated download rows and the highlight for the current track. Long artist names no longer stretch album cards.
- Fixed clipped play and pause labels, jittery switches and buttons that stayed highlighted after a click.
- Return to a recent VK or Yandex Music track faster thanks to playback buffering.
- Both services now share one Chromium install. Preview its source and size first.
- The update dialog now displays images and download buttons from release notes.

##### Windows only
- Floating lyrics can now pass mouse clicks to the window underneath.
- Fixed Chromium installation and quick search focus. Type as soon as you press **Ctrl+K**.

##### Linux only
- Open search from the tray or other apps. On X11 and Hyprland with Lua, the shortcut works while ToneShelf is running. Other Wayland sessions require the GlobalShortcuts portal.
- Reserved **Ctrl+M** for minimizing to the tray. Improved tray handling and keyring error messages.
- Fixed full-screen placement and floating window resizing. On multi-monitor setups, floating windows and search use an opaque background to prevent black frames.
- Fixed track metadata and playback position during A–B repeat in system media controls via MPRIS.

#### More on Android

##### Player studio
Album art moves to the music in the main player. Try **Afterglow** to extend the picture beyond its edges or **Flower** for petals in two colors from the cover.<br>
Also new in **Player studio** are Shimmer, Reflection, Wave and Sparks. Adjust motion, preview, undo or save to My styles.

##### When your phone is on a stand
Turn your phone sideways in **Stand mode** to put lyrics beside the cover. Pinch to resize it and choose whether to keep the screen awake.<br>
Try Living cover, Flower, Strings or the three rings exclusive to this mode.

##### Sound and seeking
- Save EQ presets for speakers, wired headphones and Bluetooth. Switching changes only the bands, keeping volume and gain intact.
- Increased the maximum gain to +26 dB.
- Stand mode progress is smoother. Local waveforms now appear as the track is analyzed and load from cache next time.

##### Services, downloads and settings
- VK and Yandex Music now start at the top of the shuffled queue, so you hear every song.
- Updated service cards, track menus and playlists. Set the refresh interval and keep your place when returning from an album.
- Fixed JioSaavn and Soulseek folder access. Restore permissions right from the download button.
- Updated the download queue and quality controls. Sliders now give haptic feedback.
- Choose a language and read updates with headings, lists and links inside ToneShelf.

#### How to update
**Android** · Install APK **10101** over 1.0.0 or the first 1.1.0. Choose the same architecture.
**Windows** · In 1.0.0 and the first 1.1.0, the update button could download the installer but could not start it. Exit ToneShelf from the tray and run the new EXE or MSI above once. Future updates can start from the app. Unpack portable ZIPs into a fresh folder.

#### Credits
**rizza** · Windows and Android<br>
**velarance** · Linux<br>
The Android app is based on PixelPlayerOSS, maintained by **lostf1sh**. [ToneShelf project](https://github.com/Lucky1376/ToneShelf) · [PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS)

---

<a name="ru"></a>

### Что нового в 1.1.0
Включите любимый трек и разверните плеер на весь экран. На компьютере для этого нажмите **F11**, а на телефоне выберите **«Режим для подставки»**.<br>
Мы переделали полноэкранный плеер на ПК и добавили такой режим на Android. Попробуйте эффект **«Живая обложка»**. Лепестки цветка вырезаются из самой обложки и двигаются в такт музыке.<br>
Любите подпевать? Откройте текст рядом с обложкой. Через пару секунд кнопки спрячутся сами, а слова продолжат подсвечиваться в такт песне.

#### Встречайте Яндекс Музыку
Мы добавили **Яндекс Музыку на Windows, Linux и Android**. Войдите в аккаунт в разделе «Музыкальные сервисы» и включите «Мою волну» прямо в ToneShelf.<br>
Понравилась песня из волны? Поставьте лайк или добавьте её в плейлист. Здесь же можно создать новый плейлист, который будет виден только вам.<br>
Для полного воспроизведения нужен Яндекс Плюс.

#### VK Музыка теперь и на Android
На телефоне появились «Моя музыка», плейлисты, рекомендации «Для вас» и поиск по каталогу VK. После входа окно авторизации закроется само.<br>
Для скачивания можно выбрать свою папку. При скачивании ToneShelf запишет в файл название, исполнителя, альбом и обложку, если они доступны.<br>
Что можно воспроизвести и скачать, зависит от доступного в VK аудиопотока.

**На ПК мы расширили поиск VK.** Теперь можно найти альбом, исполнителя или плейлист, а также ограничить поиск своей музыкой. Добавили и подборку «Для вас».<br>
Если у вас несколько аккаунтов VK, перед подключением на ПК вы увидите треки выбранного профиля. Так проще заметить, что после входа открылся другой аккаунт.

##### Поиск и страницы артистов в обоих сервисах
- Мы добавили поиск по мере ввода. Результаты появляются, пока вы печатаете.
- Если у песни несколько исполнителей, в плеере теперь можно выбрать, чью страницу открыть.
- На страницах артистов стало проще найти популярные треки, альбомы и синглы. В Яндекс Музыке мы отдельно собрали релизы, в которых артист участвовал как гость.

#### Теперь можно переслушать целый день
Помните, что слушали по дороге домой в первый день лета? Теперь это можно узнать. В статистике появился **календарь прослушиваний**.<br>
Выберите 1 июня, если этот день есть в вашей истории, и запустите всю подборку.<br>
Если тогда вы пять раз подряд включили одну песню, она прозвучит все пять раз. **«Машина времени»** сохраняет и порядок треков, и повторы.

- **В ToneShelf Wrapped появились итоги за месяц.** На ПК мы добавили и годовые итоги, а на Android расширили те, что уже были.
- **В статистике появились рекорды и серии дней.** Теперь видно, когда вы впервые послушали исполнителя, к каким альбомам возвращались и какие песни чаще всего пропускали.
- **Добавили карту вкуса и музыкальные эпохи.** Выберите период и послушайте, какая музыка тогда была у вас на повторе. На ПК карта ещё и связывает артистов, у которых есть совместные треки.

**Что мы учитываем в статистике и Wrapped?** Только локальную музыку и треки с ваших серверов Navidrome, Subsonic и Jellyfin.<br>
Прослушивания из музыкальных сервисов не учитываются, даже если вы скачали трек и ToneShelf распознал его источник.

#### Любимый кусочек песни можно оставить на повторе
Мы добавили **«Моменты»**. Отметьте начало и конец гитарного соло, назовите отрывок и включите повтор **A–B**. Границы можно сдвигать с точностью до 0,1 секунды.<br>
А чтобы не искать нужную секунду наугад, выберите новую шкалу перемотки **«Звуковая волна»**. По ней видно, где музыка затихает и где снова вступают инструменты.<br>
На Android при удержании пальца участок волны увеличивается. Если у вас уже были аудиозакладки, они сохранились. Добавьте к закладке время окончания, чтобы превратить её в отрывок.

#### Поделитесь строчкой, которая зацепила
В плеере появилась **«Карточка трека»**. Оставьте одну обложку с названием и исполнителем или добавьте до четырёх строк песни. На Android можно начать прямо с текста, зажав любимую строку.<br>
Подберите фон, палитру и размер текста, включите или уберите кавычки. Сохраните карточку в PNG или отправьте её с телефона через меню «Поделиться».

- На всех платформах есть квадрат, 4:5, 9:16 и 16:9.
- На ПК добавили ещё 3:4 и 2:3. Короткую сторону можно выбрать отдельно — 720, 1080 или 1440 пикселей.

#### Что изменилось в медиатеке
**Появились умные плейлисты со своими условиями.** Например, можно собрать избранные песни, которые вы давно не слушали, и проверить список перед сохранением.<br>
**Добавили проверку медиатеки.** Она покажет возможные дубли, треки без обложек, неполные теги и файлы, которых больше нет на месте. Что с ними делать, решаете вы. Сама проверка ничего не меняет.

#### Ещё для Windows и Linux

##### Один плеер, два монитора
Теперь вы можете вывести плеер на второй монитор, а на основном продолжать работать. Чтобы видеть только текущую строку, включите **«Текст поверх окон»**. Фоном может стать сама обложка, один из её оттенков или ваш цвет.<br>
Ещё мы добавили **плавающий мини-плеер**. Наведите на него мышь, чтобы развернуть управление, или закрепите его открытым. Чтобы изменить размер любого из этих окон, потяните за край или угол.

##### Настройте F11 под себя
- Добавили десять визуализаторов и живой фон. Силу реакции фона и обложки на музыку можно менять отдельно.
- Теперь текст можно поставить слева или справа, оставить одну строку или открыть песню целиком. Размер, выравнивание и размытие настраиваются.
- Чтобы увеличить обложку, наведите на неё мышь и прокрутите колесо с зажатым **Ctrl**. Чтобы поменять форму, нажмите правую кнопку мыши.
- В разделе **«Мои стили»** можно сохранить удачное сочетание обложки, темы, текста и эффектов. Стили можно переносить между компьютерами в файле JSON.

##### Музыка и настройки под рукой
- **Ctrl+K** открывает новый быстрый поиск. Введите название песни, альбома, исполнителя, плейлиста или настройки. Сочетание можно поменять и разрешить его вызов из других приложений, пока ToneShelf работает.
- **Профили звука** запоминают громкость, эквалайзер и эффекты для каждого аудиовыхода. При переходе с колонок на наушники можно вернуть привычное звучание.
- **Игровой режим** уменьшает нагрузку от анимаций. Для эффектов F11 можно задать ограничение от 24 до 144 кадров в секунду.

##### Скачанное теперь видно в общей медиатеке
Скачали песню из Soulseek, JioSaavn или VK Музыки? Теперь её можно найти и в общем поиске, и на странице исполнителя. Раньше для этого приходилось отдельно добавлять папку загрузок в медиатеку.

- Вернули пересканирование, даже если выбраны только папки загрузок. Если две папки пересекаются, один и тот же файл не дублируется.
- Исправили ошибку сохранения тегов FLAC. При смене названия трека больше не пропадает исполнитель альбома.
- В плейлистах у загрузок без тегов сохраняется имя исполнителя. Новая обложка из файла больше не уступает место старой картинке VK.
- После записи текста песни в файл трек остаётся в управлении загрузками.

##### Что ещё поправили на ПК
- На страницах артистов VK, где раньше были видны одни альбомы, вернули список треков и кнопки воспроизведения.
- Уменьшили рывки при первом открытии текста и очереди. Большие медиатеки теперь реже пересчитывают списки артистов и альбомов.
- Обновили строки загрузок и выделение текущего трека. Карточки альбомов больше не растягиваются из-за длинных имён исполнителей.
- Исправили обрезку текста на кнопке паузы, дрожание переключателей и подсветку, которая оставалась после щелчка.
- При возврате к предыдущей песне в VK или Яндекс Музыке ждать приходится реже. Плеер сохраняет в буфере недавно прослушанные треки.
- Для входа в оба сервиса теперь достаточно одной установки Chromium. Перед скачиванием видны размер и источник.
- В окне обновления теперь отображаются иллюстрации и кнопки скачивания из описания релиза.

##### Только в Windows
- Добавили режим, в котором можно щёлкать по окну прямо сквозь строку песни.
- Исправили установку Chromium и передачу фокуса в быстрый поиск. После **Ctrl+K** можно сразу печатать.

##### Только в Linux
- Добавили вызов поиска из трея и других приложений. В X11 и Hyprland с Lua сочетание работает, пока открыт ToneShelf. В других сеансах Wayland нужен портал GlobalShortcuts.
- Оставили **Ctrl+M** для сворачивания в трей. Исправили работу трея и сделали понятнее сообщения об ошибках хранилища паролей.
- Исправили выбор монитора и изменение размеров плавающих окон. Чтобы при переносе между экранами не появлялись чёрные кадры, плавающие окна и поиск используют непрозрачный фон темы.
- Исправили передачу названия трека и позиции при повторе A–B в системные элементы управления через MPRIS.

#### Ещё для Android

##### Студия плеера
Теперь обложка реагирует на музыку прямо в обычном плеере. Откройте **«Студию плеера»** и попробуйте **«Шлейф»** и **«Цветок»**. У первого за краем обложки видна часть самой картинки, а лепестки второго окрашены в два её оттенка.<br>
Ещё мы добавили «Перелив», «Отражение», «Волну» и «Искры». Можно отрегулировать силу движения, примерить новый стиль и отменить изменения. Понравившиеся варианты сохраняются в «Моих стилях».

##### Если телефон стоит на столе
В новом **режиме для подставки** поверните телефон набок, чтобы увидеть текст рядом с обложкой. Сведите или разведите два пальца, чтобы поменять её размер. Здесь же можно оставить экран включённым.<br>
Для этого режима мы сделали отдельный набор эффектов. Попробуйте «Живую обложку», «Цветок», «Струны» или «Кольца». Все три кольца вокруг обложки можно увидеть только в этом режиме.

##### Звук и перемотка
- Добавили отдельные пресеты эквалайзера для динамика, проводных и Bluetooth-наушников. При смене выхода меняются только полосы. Системная громкость и усиление остаются прежними.
- Подняли верхнюю границу усиления до +26 дБ.
- Шкала в режиме для подставки движется плавнее. Звуковая волна появляется по мере анализа трека. В следующий раз она загрузится из кеша.

##### Сервисы, загрузки и настройки
- Исправили перемешивание в VK и Яндекс Музыке. Теперь плеер начинает с первого трека новой очереди и не оставляет часть песен позади.
- Обновили карточки сервисов, меню треков и плейлисты. Добавили выбор интервала обновления коллекции. При возврате из альбома сохраняется место в дискографии.
- Исправили потерю доступа к папкам JioSaavn и Soulseek. Если разрешение всё же нужно выдать заново, папку можно выбрать прямо при скачивании.
- Обновили очередь загрузок и выбор качества. При перемещении ползунков теперь чувствуется тактильный отклик.
- Добавили выбор языка прямо в ToneShelf. Описание обновления теперь открывается в приложении с заголовками, списками и ссылками.

#### Как обновиться
**Android** · Установите APK **10101** поверх 1.0.0 или первой 1.1.0. Выберите ту же архитектуру.
**Windows** · В 1.0.0 и первой 1.1.0 плеер скачивал установщик, но не мог его запустить. Выйдите из ToneShelf через трей и один раз запустите новый EXE или MSI по ссылке выше. Дальше обновления можно запускать из плеера. Переносной ZIP распакуйте в новую папку.

#### Авторы
**rizza** · Windows и Android<br>
**velarance** · Linux<br>
В основе Android-версии лежит PixelPlayerOSS, который поддерживает **lostf1sh**. [Проект ToneShelf](https://github.com/Lucky1376/ToneShelf) · [PixelPlayerOSS](https://github.com/PixelPlayerHQ/PixelPlayerOSS)

## 1.0.0

<a name="en-1.0.0"></a>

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

<a name="ru-1.0.0"></a>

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
