# ToneShelf for Android · Privacy / Конфиденциальность

## English

**On your device.** ToneShelf stores library metadata, playlists, favorites, listening history, bookmarks, lyrics, settings, playback state and cached artwork locally. Media and folder access allows scanning, playback, tag editing, downloads and backup import or export. Check which sections you include before sharing a backup. Diagnostic crash logs stay on the device unless you share them.

**Personal servers.** When connected, Navidrome, Subsonic and Jellyfin receive authentication, library and playback requests. Servers can receive your listening activity. Offline copies from these servers use app storage. Wrapped and the listening calendar use local files and personal servers. Downloads identified as music service tracks are excluded.

**Online features.** Depending on the features you use, ToneShelf can send the following data.

- VK Music, Yandex Music, JioSaavn and Soulseek receive the searches and playback or download requests needed for those features. Account features also require sign-in. Soulseek transfers involve other peers.
- Lyrics, artist images and metadata lookups can send track, artist, album and duration to the selected providers, including LRCLIB, Deezer and MusicBrainz. Selected MusicBrainz identifiers can be saved locally.
- If you enable ListenBrainz, the selected server receives listens for the sources you choose. This can include artist, title, album, duration, timestamps and MusicBrainz identifiers. Disconnect to stop submissions and clear queued listens.
- An AI playlist request sends your prompt and candidate track details to the provider you configure. Offline Smart Mix uses bundled data on the device.
- The release app checks GitHub Releases for updates and downloads the chosen APK from GitHub. Requests include the app version. Update checks use the device's supported architectures locally to select a package.

Ask general questions in a GitHub issue. For sensitive details, see [security reporting](SECURITY.md).

## Русский

**На устройстве.** ToneShelf хранит на устройстве сведения о медиатеке, плейлисты, избранное, историю прослушиваний, закладки, тексты, настройки, состояние плеера и кэш обложек. Доступ к файлам и папкам нужен для поиска и воспроизведения музыки, правки тегов, скачивания и работы с резервными копиями. Перед отправкой копии проверьте, какие разделы в неё вошли. Журналы сбоев остаются на устройстве, пока вы сами ими не поделитесь.

**Личные серверы.** После подключения Navidrome, Subsonic и Jellyfin получают запросы для входа, просмотра библиотеки и воспроизведения. Серверу могут передаваться сведения о прослушиваниях. Офлайн-копии с этих серверов остаются в хранилище приложения. Wrapped и календарь учитывают локальную музыку и личные серверы. Скачанные треки, у которых определён источник из музыкального сервиса, исключаются.

**Сетевые функции.** Состав передаваемых данных зависит от того, чем вы пользуетесь.

- VK Музыка, Яндекс Музыка, JioSaavn и Soulseek получают запросы поиска, воспроизведения или загрузки. Для доступа к аккаунту требуется вход. В обмене через Soulseek участвуют другие пользователи сети.
- При поиске текстов, фотографий артистов и тегов выбранные источники, в том числе LRCLIB, Deezer и MusicBrainz, могут получать название трека, исполнителя, альбом и длительность. Выбранные идентификаторы MusicBrainz можно сохранить локально.
- При включённом ListenBrainz выбранный сервер получает данные о прослушиваниях для отмеченных источников. В них могут входить исполнитель, трек, альбом, длительность, время и идентификаторы MusicBrainz. Отключение останавливает отправку и очищает очередь.
- При создании плейлиста с ИИ настроенный провайдер получает запрос и сведения о треках для подбора. Офлайн-микс использует встроенные данные на устройстве.
- Релизная версия проверяет обновления через GitHub Releases и загружает выбранный APK с GitHub. В запрос передаётся версия плеера. Подходящую архитектуру плеер выбирает на самом устройстве.

Общие вопросы можно задать в GitHub Issues. Для личных сведений см. [порядок обращения](SECURITY.md).
