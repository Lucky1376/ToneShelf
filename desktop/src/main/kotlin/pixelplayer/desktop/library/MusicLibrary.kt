package pixelplayer.desktop.library

import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.online.MusicServer

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.COPY_ATTRIBUTES
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.time.Instant
import java.util.HexFormat
import java.util.Locale
import java.util.UUID
import org.toneshelf.data.cue.CueParser
import org.toneshelf.data.cue.CueRegion
import org.toneshelf.data.cue.MAX_CUE_BYTES
import org.toneshelf.data.cue.cueRegion
import org.toneshelf.data.cue.resolveCueSibling
import org.toneshelf.data.cue.validFor
import kotlin.io.path.extension
import kotlin.io.path.nameWithoutExtension

internal enum class LyricsLocation { PLAYER, AUDIO_FILE }

// Shared by new writes and pre-existing history. Personal servers use opaque local keys.
private const val LIBRARY_SOURCE = """path NOT LIKE '%://%'
    AND (path NOT LIKE 'pixelplayer:%' OR path LIKE 'pixelplayer:server-track:%')
    AND path NOT GLOB '* [[]VK [-0-9]*_[0-9]*]*.*'"""

/** Persistent library and user data. Call disk operations from a background dispatcher. */
class MusicLibrary(
    dataDir: Path,
    private val replaceAudioFile: (Path, () -> Unit) -> Unit = { _, replace -> replace() },
) : AutoCloseable {
    private val profile = Files.createDirectories(dataDir).toRealPath()
    private val database = profile.resolve("library.sqlite")
    private val db = DriverManager.getConnection("jdbc:sqlite:$database")
    private var serviceDownloads = emptySet<String>()

    init {
        try {
            execute("PRAGMA foreign_keys = ON")
            execute("PRAGMA trusted_schema = OFF")
            execute("PRAGMA busy_timeout = 5000")
            val version = scalar("PRAGMA user_version")
            require(version in 0..SCHEMA_VERSION) { tr("Неподдерживаемая версия базы медиатеки: {0}.", version) }
            if (version == 0) transaction { schema.forEach { execute(it) } }
            require(scalar("PRAGMA application_id") == APPLICATION_ID) { tr("Недействительная база медиатеки.") }
            if (version in 1 until SCHEMA_VERSION) transaction {
                if (version == 1) execute(musicBrainzSchema)
                execute(artistArtworkSchema)
                execute("PRAGMA user_version = $SCHEMA_VERSION")
            }
            execute("CREATE TEMP TABLE download_tracks(track TEXT PRIMARY KEY NOT NULL)")
            // Optional extension of v3. Older desktop builds can still open the same profile.
            execute("CREATE TABLE IF NOT EXISTS collection_seen(path TEXT PRIMARY KEY NOT NULL, since INTEGER NOT NULL)")
            // Existing files have no reliable import date. Do not mark the entire collection as new.
            execute("INSERT OR IGNORE INTO collection_seen SELECT path, 0 FROM tracks WHERE $LIBRARY_SOURCE")
            execute("""CREATE TABLE IF NOT EXISTS listening_flags(
                listening_id INTEGER PRIMARY KEY REFERENCES listening(id) ON DELETE CASCADE,
                kind TEXT NOT NULL CHECK(kind IN ('skip', 'service')))""")
            execute("""CREATE TEMP VIEW library_listening AS
                SELECT l.*, f.kind = 'skip' AS skipped FROM main.listening l
                LEFT JOIN main.listening_flags f ON f.listening_id = l.id
                WHERE $LIBRARY_SOURCE AND f.kind IS NOT 'service'""")
        } catch (failure: Exception) {
            db.close()
            throw failure
        }
    }

    @Synchronized
    fun tracks(): List<Track> = query(
        """SELECT t.* FROM tracks t WHERE EXISTS (SELECT 1 FROM folder_tracks ft WHERE ft.track = t.path)
           OR EXISTS (SELECT 1 FROM download_tracks dt WHERE dt.track = t.path)
           ORDER BY t.title COLLATE NOCASE, t.path""",
        map = ResultSet::track,
    )

    @Synchronized
    fun folders(): List<String> = query("SELECT path FROM folders ORDER BY path COLLATE NOCASE") { it.getString(1) }

    @Synchronized
    fun scan(folder: Path): ScanResult {
        val root = folder.toRealPath()
        require(Files.isDirectory(root) && root != profile) { tr("Выбери папку с музыкой вне профиля приложения.") }
        val known = cachedTracks()
        val discovered = linkedMapOf<String, CachedTrack>()
        val warnings = mutableListOf<String>()
        discoverTracks(root, known, discovered, warnings)
        val rootKey = root.toString()
        transaction {
            execute("INSERT OR IGNORE INTO folders(path) VALUES (?)", rootKey)
            if (warnings.isEmpty()) execute("DELETE FROM folder_tracks WHERE folder = ?", rootKey)
            persistTracks(discovered.values.filter { known[it.track.path] != it })
            db.prepareStatement("INSERT OR IGNORE INTO folder_tracks(folder, track) VALUES (?, ?)").use { stmt ->
                stmt.setString(1, rootKey)
                for (key in discovered.keys) {
                    stmt.setString(2, key)
                    stmt.addBatch()
                }
                stmt.executeBatch()
            }
            execute("""INSERT OR IGNORE INTO collection_seen SELECT track, ? FROM folder_tracks
                WHERE folder = ?""", System.currentTimeMillis(), rootKey)
            pruneTracks()
        }
        return ScanResult(rootKey, discovered.size, warnings)
    }

    @Synchronized
    internal fun scanDownloadFolders(folders: Collection<Path>) {
        val roots = folders.mapNotNull { folder ->
            try {
                folder.toRealPath().takeIf { Files.isDirectory(it) && !it.startsWith(profile) }
            } catch (_: IOException) {
                null
            }
        }.distinct().sortedBy(Path::getNameCount)
        val known = if (roots.isEmpty()) emptyMap() else cachedTracks()
        val discovered = linkedMapOf<String, CachedTrack>()
        val warnings = mutableListOf<String>()
        roots.forEachIndexed { index, root ->
            if (roots.take(index).none(root::startsWith)) {
                discoverTracks(root, known, discovered, warnings, downloads = true)
            }
        }
        val previous = query("SELECT track FROM download_tracks") { it.getString(1) }.toSet()
        val changed = discovered.values.filter { known[it.track.path] != it }
        if (previous == discovered.keys && changed.isEmpty()) return
        transaction {
            persistTracks(changed)
            execute("DELETE FROM download_tracks")
            db.prepareStatement("INSERT INTO download_tracks(track) VALUES (?)").use { stmt ->
                for (path in discovered.keys) {
                    stmt.setString(1, path)
                    stmt.addBatch()
                }
                stmt.executeBatch()
            }
            execute("""INSERT OR IGNORE INTO collection_seen SELECT track, ? FROM download_tracks""",
                System.currentTimeMillis())
            pruneTracks()
        }
    }

    private fun cachedTracks(): Map<String, CachedTrack> = query("SELECT * FROM tracks") {
        CachedTrack(it.track(), it.getLong("size"), it.getLong("modified"))
    }.associateBy { it.track.path }

    private fun discoverTracks(
        root: Path,
        known: Map<String, CachedTrack>,
        discovered: MutableMap<String, CachedTrack>,
        warnings: MutableList<String>,
        downloads: Boolean = false,
    ) {
        val cues = mutableListOf<Path>()
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (dir == profile || attrs.isOther || Files.isSymbolicLink(dir)) return FileVisitResult.SKIP_SUBTREE
                // Windows junctions can be reported as regular directories by the file visitor.
                val resolved = try {
                    dir.toRealPath()
                } catch (_: IOException) {
                    warn(dir)
                    return FileVisitResult.SKIP_SUBTREE
                }
                return if (resolved == dir) FileVisitResult.CONTINUE else FileVisitResult.SKIP_SUBTREE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                if (!downloads && attrs.isRegularFile && file.extension.equals("cue", ignoreCase = true) &&
                    attrs.size() in 1..MAX_CUE_BYTES.toLong()) cues.add(file)
                if (attrs.isRegularFile && file.extension.lowercase(Locale.ROOT) in audioExtensions) {
                    if (downloads && (attrs.size() == 0L || file.fileName.toString().startsWith(".pixelplayer-") ||
                            MusicServer.managedDownloadKey(file, requireComplete = false) != null)) {
                        return FileVisitResult.CONTINUE
                    }
                    val path = file.toString()
                    val modified = attrs.lastModifiedTime().toMillis()
                    val size = attrs.size()
                    discovered[path] = known[path]?.takeIf { it.size == size && it.modified == modified }
                        ?: CachedTrack(readLocalTags(file), size, modified)
                }
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                warn(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) warn(dir)
                return FileVisitResult.CONTINUE
            }

            private fun warn(path: Path) {
                if (warnings.size < 20) warnings.add("Cannot read $path")
            }
        })
        if (cues.isNotEmpty()) applyCueSheets(cues, discovered)
    }

    private fun applyCueSheets(cues: List<Path>, found: MutableMap<String, CachedTrack>) {
        val directories = found.keys.groupBy { Path.of(it).parent }
        for (cue in cues.sorted()) {
            val candidates = directories[cue.parent] ?: continue
            val sheet = runCatching {
                Files.newInputStream(cue, NOFOLLOW_LINKS).use { CueParser.parse(it.readNBytes(MAX_CUE_BYTES + 1)) }
            }.getOrNull() ?: continue
            for (file in sheet.files) {
                val path = resolveCueSibling(file.fileName, candidates) ?: continue
                val cached = found[path] ?: continue
                val image = cached.track
                if (!file.validFor(image.durationMs)) continue
                found.remove(path)
                for (entry in file.tracks) {
                    val region = CueRegion(path, entry.startMs, entry.endMs ?: image.durationMs)
                    val track = image.copy(
                        path = region.key, title = entry.title ?: tr("Трек {0}", entry.number),
                        artist = entry.performer ?: sheet.performer ?: image.artist,
                        album = sheet.title ?: image.album, albumArtist = sheet.performer ?: image.albumArtist,
                        durationMs = region.duration, number = entry.number, disc = sheet.discNumber ?: image.disc,
                        year = sheet.year?.toString() ?: image.year, genre = sheet.genre ?: image.genre
                    )
                    found[region.key] = cached.copy(track = track)
                }
            }
        }
    }

    @Synchronized
    fun rescan(): List<ScanResult> = folders().map { folder ->
        try {
            scan(Path.of(folder))
        } catch (failure: IOException) {
            val count = scalar("SELECT COUNT(*) FROM folder_tracks WHERE folder = ?", folder)
            ScanResult(folder, count, listOf(failure.message ?: "Cannot read $folder"))
        }
    }

    @Synchronized
    fun removeFolder(folder: Path) {
        val root = runCatching { folder.toRealPath() }.getOrElse { folder.toAbsolutePath().normalize() }
        val registered = folders().firstOrNull { Path.of(it) == root } ?: return
        transaction {
            execute("DELETE FROM folders WHERE path = ?", registered)
            pruneTracks()
        }
    }

    fun readTrack(file: Path): Track {
        val path = file.toRealPath()
        require(Files.isRegularFile(path) && path.extension.lowercase(Locale.ROOT) in audioExtensions) {
            tr("Неподдерживаемый аудиофайл: {0}.", file)
        }
        return readLocalTags(path)
    }

    fun artwork(track: Track, serviceCover: (Path) -> ByteArray? = { null }): ByteArray? {
        val file = cueRegion(track.path)?.let { Path.of(it.image) } ?: localPath(track) ?: return null
        return (if (Files.isRegularFile(file)) readEmbeddedArtwork(file) else null) ?: serviceCover(file) ?: readFolderArtwork(file)
    }

    fun lyrics(track: Track): String? {
        val edited = savedLyrics(track)
        if (edited != null) return edited
        val file = localPath(track) ?: return null
        return readSidecar(file) ?: readEmbeddedLyrics(file)
    }

    @Synchronized
    fun saveLyrics(track: Track, text: String?) {
        if (text.isNullOrBlank()) {
            execute("DELETE FROM lyrics WHERE path = ?", track.path)
        } else {
            require(text.toByteArray(Charsets.UTF_8).size <= MAX_LYRICS_BYTES) { tr("Размер текста песни превышает 1 МБ.") }
            execute("INSERT OR REPLACE INTO lyrics(path, text) VALUES (?, ?)", track.path, text)
        }
    }

    fun canEmbedLyrics(track: Track): Boolean = lyricsFileWriteRestriction(track) == null

    internal fun lyricsFileWriteRestriction(track: Track): String? {
        val file = localPath(track) ?: return tr("Редактировать можно только локальные файлы.")
        return lyricsTagWriteRestriction(file)
    }

    @Synchronized
    internal fun removableLyrics(track: Track): Set<LyricsLocation> = buildSet {
        if (savedLyrics(track) != null) add(LyricsLocation.PLAYER)
        if (canEmbedLyrics(track) && localPath(track)?.let(::readEmbeddedLyrics) != null) {
            add(LyricsLocation.AUDIO_FILE)
        }
    }

    @Synchronized
    internal fun removeLyrics(track: Track, locations: Set<LyricsLocation>) {
        if (LyricsLocation.AUDIO_FILE in locations) {
            require(canEmbedLyrics(track)) { tr("Не удалось удалить текст из аудиофайла.") }
            updateTags(track, TrackEdits(lyrics = ""))
        }
        if (LyricsLocation.PLAYER in locations) saveLyrics(track, null)
    }

    @Synchronized
    private fun savedLyrics(track: Track): String? =
        query("SELECT text FROM lyrics WHERE path = ?", track.path) { it.getString(1) }.firstOrNull()

    @Synchronized
    internal fun lyricsForAi(track: Track): String? =
        savedLyrics(track) ?: localPath(track)?.let(::readEmbeddedLyrics)

    @Synchronized
    internal fun savedLyricsFiles(): List<Pair<Track, String>> =
        query("SELECT path, text FROM lyrics ORDER BY path") { fallbackTrack(it.getString(1)) to it.getString(2) }
            .filter { (track, _) -> localPath(track) != null }

    @Synchronized
    internal fun embedSavedLyrics(track: Track, expected: String): Boolean {
        if (!canEmbedLyrics(track)) return false
        val saved = savedLyrics(track)
        if (saved != expected) return false
        embedLyrics(track, saved)
        saveLyrics(track, null)
        return true
    }

    @Synchronized
    fun embedLyrics(track: Track, text: String) {
        require(canEmbedLyrics(track)) { tr("Этот формат не поддерживает запись текста в файл.") }
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_LYRICS_BYTES) { tr("Размер текста песни превышает 1 МБ.") }
        updateTags(track, TrackEdits(lyrics = text))
    }

    @Synchronized
    fun updateTags(track: Track, changes: TrackEdits): Track {
        val file = requireNotNull(localPath(track)) { tr("Редактировать можно только локальные файлы.") }.toRealPath()
        val backupDir = tagBackupFolder(track)
        writeLocalTags(file, changes, backupDir, replaceAudioFile)
        val updated = readLocalTags(file)
        val attrs = Files.readAttributes(file, BasicFileAttributes::class.java)
        execute(
            """UPDATE tracks SET title = ?, artist = ?, album = ?, duration = ?, genre = ?, disc = ?, number = ?,
               album_artist = ?, year = ?, composer = ?, comment = ?, size = ?, modified = ? WHERE path = ?""",
            updated.title, updated.artist, updated.album, updated.durationMs, updated.genre, updated.disc, updated.number,
            updated.albumArtist, updated.year, updated.composer, updated.comment, attrs.size(),
            attrs.lastModifiedTime().toMillis(), track.path,
        )
        return updated
    }

    fun metadataBackups(track: Track): List<Path> {
        val dir = tagBackupFolder(track)
        if (!Files.isDirectory(dir)) return emptyList()
        return Files.list(dir).use { paths ->
            paths.filter { Files.isRegularFile(it, NOFOLLOW_LINKS) }.sorted(Comparator.reverseOrder()).toList()
        }
    }

    private fun tagBackupFolder(track: Track): Path {
        val key = MessageDigest.getInstance("SHA-256").digest(track.path.toByteArray(Charsets.UTF_8))
        return profile.resolve("tag-backups").resolve(HexFormat.of().formatHex(key))
    }

    @Synchronized
    fun favorites(): Set<String> = query("SELECT path FROM favorites") { it.getString(1) }.toSet()

    @Synchronized
    fun setFavorite(path: String, favorite: Boolean) {
        if (favorite) execute("INSERT OR IGNORE INTO favorites(path) VALUES (?)", path)
        else execute("DELETE FROM favorites WHERE path = ?", path)
    }

    @Synchronized
    internal fun toggleFavorite(identity: String, aliases: Set<String>): Boolean {
        val added = favorites().none { it in aliases }
        transaction {
            if (added) setFavorite(identity, true) else aliases.forEach { setFavorite(it, false) }
        }
        return added
    }

    @Synchronized
    fun playlists(): List<Playlist> = query(
        """SELECT p.id, p.name, COUNT(pt.path) FROM playlists p LEFT JOIN playlist_tracks pt ON p.id = pt.playlist
           GROUP BY p.id ORDER BY p.name COLLATE NOCASE, p.id""",
    ) { Playlist(it.getLong(1), it.getString(2), it.getInt(3)) }

    @Synchronized
    fun createPlaylist(name: String): Long {
        val cleaned = playlistName(name)
        execute("INSERT INTO playlists(name) VALUES (?)", cleaned)
        return query("SELECT last_insert_rowid()") { it.getLong(1) }.single()
    }

    @Synchronized
    internal fun createPlaylist(name: String, paths: List<String>): Long {
        var id = 0L
        transaction {
            id = createPlaylist(name)
            paths.forEach { addToPlaylist(id, it) }
        }
        return id
    }

    @Synchronized
    fun renamePlaylist(id: Long, name: String) {
        execute("UPDATE playlists SET name = ? WHERE id = ?", playlistName(name), id)
    }

    @Synchronized
    fun deletePlaylist(id: Long) {
        execute("DELETE FROM playlists WHERE id = ?", id)
    }

    @Synchronized
    fun playlistTracks(id: Long): List<Track> = query(
        """SELECT pt.path AS item, t.* FROM playlist_tracks pt LEFT JOIN tracks t ON pt.path = t.path
           WHERE pt.playlist = ? ORDER BY pt.position, pt.path""", id,
    ) { row ->
        row.getString("path")?.let { row.track() } ?: fallbackTrack(row.getString("item"))
    }

    @Synchronized
    fun addToPlaylist(id: Long, path: String) {
        execute(
            """INSERT INTO playlist_tracks(playlist, path, position)
               SELECT ?, ?, COALESCE(MAX(position) + 1, 0) FROM playlist_tracks WHERE playlist = ?
               ON CONFLICT(playlist, path) DO NOTHING""", id, path, id,
        )
    }

    @Synchronized
    fun removeFromPlaylist(id: Long, path: String) {
        execute("DELETE FROM playlist_tracks WHERE playlist = ? AND path = ?", id, path)
    }

    @Synchronized
    internal fun removeFromPlaylist(id: Long, paths: Set<String>) = transaction {
        paths.forEach { removeFromPlaylist(id, it) }
    }

    @Synchronized
    fun moveInPlaylist(id: Long, from: Int, to: Int) {
        val paths = query("SELECT path FROM playlist_tracks WHERE playlist = ? ORDER BY position, path", id) {
            it.getString(1)
        }.toMutableList()
        if (from !in paths.indices || to !in paths.indices || from == to) return
        paths.add(to, paths.removeAt(from))
        transaction {
            paths.forEachIndexed { index, path ->
                execute("UPDATE playlist_tracks SET position = ? WHERE playlist = ? AND path = ?", index, id, path)
            }
        }
    }

    @Synchronized
    fun importPlaylist(file: Path): PlaylistImportResult {
        val source = file.toRealPath()
        val entries = playlistEntries(source)
        val selected = entries.asSequence().mapNotNull { resolvePlaylistEntry(source.parent, it) }.distinct()
            .map { path ->
                val attrs = Files.readAttributes(path, BasicFileAttributes::class.java)
                CachedTrack(readLocalTags(path), attrs.size(), attrs.lastModifiedTime().toMillis())
            }.toList()
        require(selected.isNotEmpty()) { tr("В плейлисте нет доступных аудиофайлов.") }
        var id = 0L
        transaction {
            persistTracks(selected)
            id = createPlaylist(source.nameWithoutExtension.take(200))
            selected.forEach { addToPlaylist(id, it.track.path) }
        }
        return PlaylistImportResult(id, selected.size, entries.size - selected.size)
    }

    @Synchronized
    fun exportPlaylist(id: Long, file: Path, resolve: (Track) -> Track? = { it }): Int {
        require(scalar("SELECT COUNT(*) FROM playlists WHERE id = ?", id) == 1) { tr("Плейлист больше не существует.") }
        val tracks = playlistTracks(id)
        return tracks.size - writePlaylistFile(file, tracks.mapNotNull(resolve))
    }

    @Synchronized
    fun saveMusicBrainz(path: String, recordingId: String, releaseId: String?, artistIds: List<String>) {
        val recording = musicBrainzUuid(recordingId)
        val release = releaseId?.let(::musicBrainzUuid).orEmpty()
        val artists = artistIds.map(::musicBrainzUuid).distinct().joinToString(",")
        execute("INSERT OR REPLACE INTO musicbrainz(path, recording, release, artists) VALUES (?, ?, ?, ?)",
            path, recording, release, artists)
    }

    @Synchronized
    fun musicBrainz(path: String): MusicBrainzIds? =
        query("SELECT recording, release, artists FROM musicbrainz WHERE path = ?", path) {
            MusicBrainzIds(it.getString(1), it.getString(2).ifEmpty { null },
                it.getString(3).split(',').filter(String::isNotEmpty))
        }.firstOrNull()

    @Synchronized
    internal fun setServiceDownloads(paths: Set<String>) {
        val added = paths - serviceDownloads
        if (added.isNotEmpty()) transaction { excludeServiceHistory(added) }
        serviceDownloads = paths
    }

    @Synchronized
    internal fun rememberServerTracks(keys: List<String>, now: Long = System.currentTimeMillis()) {
        if (keys.isEmpty()) return
        transaction {
            db.prepareStatement("INSERT OR IGNORE INTO collection_seen(path, since) VALUES (?, ?)").use { statement ->
                statement.setLong(2, now)
                keys.forEach { key ->
                    require(key.startsWith("pixelplayer:server-track:") && "://" !in key)
                    statement.setString(1, key)
                    statement.addBatch()
                }
                statement.executeBatch()
            }
        }
    }

    @Synchronized
    internal fun personalAdditions(): Map<String, Long> =
        query("SELECT path, since FROM collection_seen WHERE $LIBRARY_SOURCE") {
            it.getString(1) to it.getLong(2)
        }.filterNot { it.first in serviceDownloads }.toMap()

    @Synchronized
    internal fun savedLocalPaths(): Set<String> = query("""SELECT path FROM (
        SELECT path FROM favorites UNION SELECT path FROM playlist_tracks)
        WHERE $LIBRARY_SOURCE AND path NOT LIKE 'pixelplayer:%'""") { it.getString(1) }
        .filterNotTo(mutableSetOf()) { it in serviceDownloads }

    // Keep old service plays out of reports after a download is removed or a backup is moved.
    private fun excludeServiceHistory(paths: Set<String>) {
        db.prepareStatement("""INSERT INTO listening_flags(listening_id, kind)
            SELECT id, 'service' FROM listening WHERE path = ?
            ON CONFLICT(listening_id) DO UPDATE SET kind = 'service' WHERE kind != 'service'""").use { statement ->
            paths.forEach { path ->
                statement.setString(1, path)
                statement.addBatch()
            }
            if (paths.isNotEmpty()) statement.executeBatch()
        }
    }

    @Synchronized
    fun recordListening(path: String, listenedMs: Long, completed: Boolean, atEpochMs: Long = Instant.now().toEpochMilli(),
                        skipped: Boolean = false, metadata: Track? = null) {
        if (listenedMs <= 0L || path in serviceDownloads || scalar("SELECT $LIBRARY_SOURCE FROM (SELECT ? AS path)", path) == 0) return
        transaction {
            if (metadata != null) {
                require(path == metadata.path)
                // Preserve scan timestamps and edited tags for indexed files.
                if (path.startsWith("pixelplayer:server-track:") || scalar("SELECT COUNT(*) FROM tracks WHERE path = ?", path) == 0) {
                    persistTracks(listOf(CachedTrack(metadata, 0, 0)))
                }
            }
            execute("INSERT INTO listening(path, at_ms, duration, completed) VALUES (?, ?, ?, ?)",
                path, atEpochMs, listenedMs, if (completed) 1 else 0)
            if (skipped && !completed) execute("INSERT INTO listening_flags VALUES (last_insert_rowid(), 'skip')")
        }
    }

    @Synchronized
    internal fun listeningHistory(): List<Listen> {
        val tracks = query("SELECT * FROM tracks WHERE path IN (SELECT DISTINCT path FROM library_listening)",
            map = ResultSet::track).associateBy(Track::path)
        return query("""SELECT path, at_ms, duration, completed, skipped
            FROM library_listening ORDER BY at_ms, id""") { row ->
            val path = row.getString("path")
            Listen(tracks[path] ?: fallbackTrack(path), row.getLong("at_ms"), row.getLong("duration"),
                row.getBoolean("completed"), row.getBoolean("skipped"))
        }
    }

    // SQLite otherwise walks the path index for every period, including a single day.
    @Synchronized
    fun listeningStats(sinceEpochMs: Long = 0): List<TrackStats> = query(
        """SELECT a.path AS item, a.listened_ms, a.plays, t.* FROM
           (SELECT path, SUM(MIN(duration, at_ms + duration - ?)) listened_ms,
                   SUM(CASE WHEN at_ms >= ? THEN completed ELSE 0 END) plays
            FROM library_listening WHERE at_ms + duration > ? GROUP BY +path) a LEFT JOIN tracks t ON a.path = t.path
           ORDER BY a.listened_ms DESC, a.path""", sinceEpochMs, sinceEpochMs, sinceEpochMs,
    ) { row ->
        val track = row.getString("path")?.let { row.track() } ?: fallbackTrack(row.getString("item"))
        TrackStats(track, row.getLong("listened_ms"), row.getLong("plays"))
    }

    @Synchronized
    internal fun listeningDays(sinceEpochMs: Long): List<ListeningDay> {
        val zone = java.time.ZoneId.systemDefault()
        val result = sortedMapOf<java.time.LocalDate, ListeningDay>()
        db.prepareStatement("SELECT at_ms, duration, completed FROM library_listening WHERE at_ms + duration > ?").use { query ->
            query.setLong(1, sinceEpochMs)
            query.executeQuery().use { rows ->
                while (rows.next()) {
                    val start = rows.getLong(1)
                    splitListeningDays(start, rows.getLong(2), zone) { at, duration, date ->
                        val time = at + duration - maxOf(sinceEpochMs, at)
                        if (time > 0) {
                            val before = result[date]
                            val count = if (at == start && start >= sinceEpochMs) rows.getLong(3) else 0L
                            result[date] = ListeningDay(date, time + (before?.listenedMs ?: 0L), count + (before?.plays ?: 0L))
                        }
                    }
                }
            }
        }
        return result.values.toList()
    }

    @Synchronized
    internal fun recentTracks(): List<Track> = db.createStatement().use { statement ->
        statement.executeQuery("""SELECT t.* FROM library_listening l JOIN tracks t ON l.path = t.path
            ORDER BY l.at_ms DESC, l.id DESC""").use { rows ->
            val seen = hashSetOf<String>()
            buildList {
                while (size < 12 && rows.next()) {
                    if (seen.add(rows.getString("path"))) add(rows.track())
                }
            }
        }
    }

    @Synchronized
    internal fun artistArtworkKeys(): Set<String> = query("SELECT artist_key FROM artist_artwork") { it.getString(1) }.toSet()

    @Synchronized
    internal fun manualArtistArtwork(key: String): ByteArray? =
        query("SELECT image FROM artist_artwork WHERE artist_key = ?", key) { it.getBytes(1) }.firstOrNull()

    @Synchronized
    internal fun setArtistArtwork(key: String, image: ByteArray?) {
        require(key.isNotBlank())
        if (image == null) execute("DELETE FROM artist_artwork WHERE artist_key = ?", key)
        else {
            require(image.size in 1..MAX_ARTWORK_BYTES)
            execute("INSERT OR REPLACE INTO artist_artwork(artist_key, image) VALUES (?, ?)", key, image)
        }
    }

    @Synchronized
    fun backup(file: Path) {
        val target = file.toAbsolutePath().normalize()
        require(target != database && !(Files.exists(target) && Files.isSameFile(target, database))) {
            "Choose a backup file separate from the live library"
        }
        val temp = Files.createTempFile(target.parent, ".pixelplayer-", ".sqlite")
        try {
            execute("VACUUM INTO ?", temp.toString())
            Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    @Synchronized
    fun restore(file: Path) {
        val source = file.toRealPath()
        require(!Files.isSameFile(source, database)) { tr("Выбери экспортированную копию медиатеки.") }
        execute("ATTACH DATABASE ? AS backup", source.toUri().toASCIIString() + "?mode=ro")
        try {
            val version = scalar("PRAGMA backup.user_version")
            require(scalar("PRAGMA backup.application_id") == APPLICATION_ID && version in 1..SCHEMA_VERSION &&
                query("PRAGMA backup.quick_check") { it.getString(1) } == listOf("ok")) {
                "The file is not a compatible library backup"
            }
            val actualTables = query("SELECT name FROM backup.sqlite_master WHERE type = 'table'") {
                it.getString(1)
            }.toSet()
            val columnsToRestore = when (version) {
                1 -> backupColumns - setOf("musicbrainz", "artist_artwork")
                2 -> backupColumns - "artist_artwork"
                else -> backupColumns
            }
            require(actualTables.containsAll(columnsToRestore.keys)) { tr("Резервная копия медиатеки неполная.") }
            transaction {
                backupColumns.keys.reversed().forEach { execute("DELETE FROM main.$it") }
                columnsToRestore.forEach { (table, columns) ->
                    execute("INSERT INTO main.$table($columns) SELECT $columns FROM backup.$table")
                }
                if ("listening_flags" in actualTables) {
                    execute("INSERT INTO main.listening_flags SELECT listening_id, kind FROM backup.listening_flags")
                }
                execute("DELETE FROM main.collection_seen")
                if ("collection_seen" in actualTables) {
                    execute("INSERT INTO main.collection_seen SELECT path, since FROM backup.collection_seen")
                }
                execute("INSERT OR IGNORE INTO main.collection_seen SELECT path, 0 FROM tracks WHERE $LIBRARY_SOURCE")
                excludeServiceHistory(serviceDownloads)
            }
        } finally {
            execute("DETACH DATABASE backup")
        }
    }

    @Synchronized
    override fun close() {
        db.close()
    }

    private fun pruneTracks() {
        execute(
            """DELETE FROM tracks WHERE NOT EXISTS (SELECT 1 FROM folder_tracks WHERE track = tracks.path)
               AND NOT EXISTS (SELECT 1 FROM download_tracks WHERE track = tracks.path)
               AND NOT EXISTS (SELECT 1 FROM favorites WHERE path = tracks.path)
               AND NOT EXISTS (SELECT 1 FROM playlist_tracks WHERE path = tracks.path)
               AND NOT EXISTS (SELECT 1 FROM listening WHERE path = tracks.path)
               AND NOT EXISTS (SELECT 1 FROM lyrics WHERE path = tracks.path)
               AND NOT EXISTS (SELECT 1 FROM musicbrainz WHERE path = tracks.path)""",
        )
    }

    private fun persistTracks(items: List<CachedTrack>) {
        db.prepareStatement(upsertTrack).use { stmt ->
            items.forEach { item ->
                val track = item.track
                listOf(track.path, track.title, track.artist, track.album, track.durationMs, track.genre, track.disc,
                    track.number, track.albumArtist, track.year, track.composer, track.comment, item.size, item.modified)
                    .forEachIndexed { index, value -> stmt.setObject(index + 1, value) }
                stmt.addBatch()
            }
            stmt.executeBatch()
        }
    }

    private fun transaction(block: () -> Unit) {
        db.autoCommit = false
        try {
            block()
            db.commit()
        } catch (failure: Throwable) {
            try {
                db.rollback()
            } catch (rollbackFailure: Exception) {
                failure.addSuppressed(rollbackFailure)
            }
            throw failure
        } finally {
            db.autoCommit = true
        }
    }

    private fun execute(sql: String, vararg args: Any) {
        db.prepareStatement(sql).use { stmt ->
            args.forEachIndexed { i, arg -> stmt.setObject(i + 1, arg) }
            stmt.execute()
        }
    }

    private fun <T> query(sql: String, vararg args: Any, map: (ResultSet) -> T): List<T> =
        db.prepareStatement(sql).use { stmt ->
            args.forEachIndexed { i, arg -> stmt.setObject(i + 1, arg) }
            stmt.executeQuery().use { rows -> buildList { while (rows.next()) add(map(rows)) } }
        }

    private fun scalar(sql: String, vararg args: Any): Int = query(sql, *args) { it.getInt(1) }.single()
}

private data class CachedTrack(val track: Track, val size: Long, val modified: Long)

private fun ResultSet.track() = Track(getString("path"), tagText("title"), tagText("artist"), tagText("album"),
    getLong("duration"), tagText("genre"), getInt("disc"), getInt("number"), tagText("album_artist"),
    tagText("year"), tagText("composer"), tagText("comment"))

private fun ResultSet.tagText(column: String): String = getString(column).trimTagText()

private fun playlistName(name: String): String = name.trim().also {
    require(it.isNotBlank() && it.length <= 200) { tr("Название плейлиста должно содержать от 1 до 200 символов.") }
}

private fun fallbackTrack(path: String) = Track(path, when {
    path.startsWith("http://127.0.0.1:") -> tr("Трек VK")
    path.startsWith("https://") || path.startsWith("http://") -> tr("Онлайн-поток")
    else -> runCatching { Path.of(path).nameWithoutExtension }.getOrDefault(path)
})
private fun localPath(track: Track) = runCatching { Path.of(track.path) }.getOrNull()
    ?.takeIf { it.isAbsolute && cueRegion(track.path) == null }

private fun musicBrainzUuid(value: String): String = UUID.fromString(value).toString().also {
    require(it.equals(value, ignoreCase = true)) { tr("Недействительный идентификатор MusicBrainz.") }
}

private const val APPLICATION_ID = 0x50504c59
private const val SCHEMA_VERSION = 3
private val trackColumns = "path, title, artist, album, duration, genre, disc, number, album_artist, year, composer, comment, size, modified"
private val backupColumns = linkedMapOf(
    "folders" to "path",
    "tracks" to trackColumns,
    "folder_tracks" to "folder, track",
    "favorites" to "path",
    "playlists" to "id, name",
    "playlist_tracks" to "playlist, path, position",
    "lyrics" to "path, text",
    "listening" to "id, path, at_ms, duration, completed",
    "musicbrainz" to "path, recording, release, artists",
    "artist_artwork" to "artist_key, image",
)
private val upsertTrack =
    """INSERT INTO tracks($trackColumns) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
       ON CONFLICT(path) DO UPDATE SET title=excluded.title, artist=excluded.artist, album=excluded.album,
       duration=excluded.duration, genre=excluded.genre, disc=excluded.disc, number=excluded.number,
       album_artist=excluded.album_artist, year=excluded.year, composer=excluded.composer, comment=excluded.comment,
       size=excluded.size, modified=excluded.modified"""

private const val musicBrainzSchema =
    "CREATE TABLE musicbrainz(path TEXT PRIMARY KEY NOT NULL, recording TEXT NOT NULL, release TEXT NOT NULL, artists TEXT NOT NULL)"

private const val artistArtworkSchema =
    "CREATE TABLE artist_artwork(artist_key TEXT PRIMARY KEY NOT NULL, image BLOB NOT NULL)"

private val schema = listOf(
    "CREATE TABLE folders(path TEXT PRIMARY KEY NOT NULL)",
    """CREATE TABLE tracks(path TEXT PRIMARY KEY NOT NULL, title TEXT NOT NULL, artist TEXT NOT NULL, album TEXT NOT NULL,
       duration INTEGER NOT NULL, genre TEXT NOT NULL, disc INTEGER NOT NULL, number INTEGER NOT NULL,
       album_artist TEXT NOT NULL, year TEXT NOT NULL, composer TEXT NOT NULL, comment TEXT NOT NULL,
       size INTEGER NOT NULL, modified INTEGER NOT NULL)""",
    """CREATE TABLE folder_tracks(folder TEXT NOT NULL REFERENCES folders(path) ON DELETE CASCADE,
       track TEXT NOT NULL REFERENCES tracks(path) ON DELETE CASCADE, PRIMARY KEY(folder, track))""",
    "CREATE INDEX folder_tracks_by_track ON folder_tracks(track)",
    "CREATE TABLE favorites(path TEXT PRIMARY KEY NOT NULL)",
    "CREATE TABLE playlists(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL CHECK(length(trim(name)) BETWEEN 1 AND 200))",
    """CREATE TABLE playlist_tracks(playlist INTEGER NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
       path TEXT NOT NULL, position INTEGER NOT NULL, PRIMARY KEY(playlist, path))""",
    "CREATE INDEX playlist_tracks_by_path ON playlist_tracks(path)",
    "CREATE TABLE lyrics(path TEXT PRIMARY KEY NOT NULL, text TEXT NOT NULL)",
    """CREATE TABLE listening(id INTEGER PRIMARY KEY, path TEXT NOT NULL, at_ms INTEGER NOT NULL,
       duration INTEGER NOT NULL CHECK(duration > 0), completed INTEGER NOT NULL CHECK(completed IN (0, 1)))""",
    "CREATE INDEX listening_by_path ON listening(path)",
    "CREATE INDEX listening_by_date ON listening(at_ms)",
    musicBrainzSchema,
    artistArtworkSchema,
    "PRAGMA application_id = $APPLICATION_ID",
    "PRAGMA user_version = $SCHEMA_VERSION",
)
