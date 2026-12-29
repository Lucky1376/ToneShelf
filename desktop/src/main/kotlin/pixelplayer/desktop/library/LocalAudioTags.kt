package pixelplayer.desktop.library

import pixelplayer.desktop.i18n.tr

import org.jaudiotagger.audio.AudioFile
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.flac.FlacTag
import org.jaudiotagger.tag.images.ArtworkFactory
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentTag
import java.nio.file.Files
import java.nio.file.FileSystemException
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.COPY_ATTRIBUTES
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.BasicFileAttributes
import java.time.Instant
import java.util.Locale
import kotlin.io.path.extension
import kotlin.io.path.nameWithoutExtension
import kotlin.math.roundToLong

internal const val MAX_LYRICS_BYTES = 1_048_576
internal const val MAX_ARTWORK_BYTES = 10_485_760
internal val audioExtensions = setOf("mp3", "flac", "aac", "ogg", "oga", "opus", "wav", "m4a", "m4b",
    "wma", "aiff", "aif", "aifc", "alac", "ape", "wv")
private val coverExtensions = listOf("jpg", "jpeg", "png", "webp")
private val coverNames = listOf("cover", "folder", "front", "album")
private val taggingExtensions = setOf("mp3", "flac", "ogg", "oga", "wav", "m4a", "m4b", "wma", "aiff", "aif", "aifc")
private val vorbisAlbumArtistFields = listOf("ALBUMARTIST", "ALBUM ARTIST", "ALBUM_ARTIST")

internal fun readLocalTags(file: Path): Track {
    val audio = readAudio(file)
    if (audio == null) probeAudio(file)?.track?.let { return it }
    val tag = audio?.tag
    val duration = audio?.audioHeader?.preciseTrackLength?.takeIf { it.isFinite() && it > 0.0 }
        ?.let { (it * 1_000.0).roundToLong() } ?: 0L
    return Track(
        path = file.toString(),
        title = tag.field(FieldKey.TITLE).ifBlank { file.nameWithoutExtension },
        artist = tag.field(FieldKey.ARTIST),
        album = tag.field(FieldKey.ALBUM),
        durationMs = duration,
        genre = tag.field(FieldKey.GENRE),
        disc = tag.field(FieldKey.DISC_NO).trackNumber(),
        number = tag.field(FieldKey.TRACK).trackNumber(),
        albumArtist = tag.field(FieldKey.ALBUM_ARTIST),
        year = tag.field(FieldKey.YEAR),
        composer = tag.field(FieldKey.COMPOSER),
        comment = tag.field(FieldKey.COMMENT),
    )
}

internal fun readEmbeddedLyrics(file: Path): String? {
    val audio = readAudio(file) ?: return probeAudio(file)?.lyrics
    return audio.tag.field(FieldKey.LYRICS).takeIf { it.isNotBlank() && it.length <= MAX_LYRICS_BYTES }
}

internal fun readEmbeddedArtwork(file: Path): ByteArray? {
    val art = runCatching { readAudio(file)?.tag?.firstArtwork }.getOrNull()
    return art?.binaryData?.takeIf { !art.isLinked && it.size in 1..MAX_ARTWORK_BYTES } ?: probeArtwork(file)
}

internal fun lyricsTagWriteRestriction(file: Path): String? {
    val extension = file.extension.lowercase(Locale.ROOT)
    return when {
        !Files.isRegularFile(file) -> tr("Аудиофайл недоступен.")
        extension !in taggingExtensions && extension != "opus" -> if (extension.isNotEmpty()) {
            tr("ToneShelf пока не записывает теги в файлы {0}.", ".$extension")
        } else tr("Этот формат файла не поддерживает редактирование тегов.")
        !Files.isWritable(file) -> tr("Нет прав на запись в аудиофайл.")
        else -> null
    }
}

internal fun readFolderArtwork(file: Path): ByteArray? {
    val names = listOf(file.nameWithoutExtension) + coverNames
    for (name in names) {
        for (extension in coverExtensions) {
            readLimited(file.resolveSibling("$name.$extension"), MAX_ARTWORK_BYTES)?.let { return it }
        }
    }
    return null
}

internal fun readSidecar(file: Path): String? =
    listOf("lrc", "ttml").firstNotNullOfOrNull { extension ->
        val candidate = file.resolveSibling("${file.nameWithoutExtension}.$extension")
        readLimited(candidate, MAX_LYRICS_BYTES)?.decodeText()?.takeIf { it.isNotBlank() }
    }

internal fun ByteArray.decodeText(): String {
    val encoding = when {
        size >= 2 && this[0] == 0xff.toByte() && this[1] == 0xfe.toByte() -> Charsets.UTF_16LE
        size >= 2 && this[0] == 0xfe.toByte() && this[1] == 0xff.toByte() -> Charsets.UTF_16BE
        else -> Charsets.UTF_8
    }
    return toString(encoding).removePrefix("\uFEFF")
}

private fun readLimited(path: Path, limit: Int): ByteArray? = runCatching {
    if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) > limit) null
    else Files.newInputStream(path).use { it.readNBytes(limit + 1).takeIf { data -> data.size in 1..limit } }
}.getOrNull()

internal fun writeLocalTags(
    file: Path, changes: TrackEdits, backupDir: Path, replaceAudioFile: (Path, () -> Unit) -> Unit,
) {
    val extension = file.extension.lowercase(Locale.ROOT)
    val lyrics = changes.lyrics
    val opusLyrics = extension == "opus" && lyrics != null && changes == TrackEdits(lyrics = lyrics)
    require((extension in taggingExtensions || opusLyrics) && Files.isRegularFile(file)) {
        tr("Этот формат файла не поддерживает редактирование тегов.")
    }
    val attrs = Files.readAttributes(file, BasicFileAttributes::class.java)
    val copy = Files.createTempFile(file.parent, ".pixelplayer-", ".$extension")
    try {
        Files.copy(file, copy, REPLACE_EXISTING, COPY_ATTRIBUTES)
        if (opusLyrics) {
            try {
                rewriteOpusLyrics(file, copy, requireNotNull(lyrics))
            } catch (error: IllegalArgumentException) {
                throw java.io.IOException(tr("Не удалось прочитать аудио."), error)
            }
            val saved = checkNotNull(probeAudio(copy)) { tr("Не удалось прочитать аудио.") }
            check(saved.lyrics.orEmpty() == lyrics.trim()) { tr("Не удалось сохранить текст.") }
        } else {
            writeStandardTags(copy, changes)
        }
        check(fileAttributesMatch(attrs, Files.readAttributes(file, BasicFileAttributes::class.java))) {
            "The original file changed while tags were being saved"
        }
        Files.createDirectories(backupDir)
        val backup = Files.createTempFile(backupDir, "${Instant.now().toEpochMilli()}-", ".$extension")
        try {
            Files.copy(file, backup, REPLACE_EXISTING, COPY_ATTRIBUTES)
        } catch (failure: Exception) {
            Files.deleteIfExists(backup)
            throw failure
        }
        try {
            replaceAudioFile(file) {
                check(fileAttributesMatch(attrs, Files.readAttributes(file, BasicFileAttributes::class.java))) {
                    "The original file changed while its backup was being created"
                }
                Files.move(copy, file, ATOMIC_MOVE, REPLACE_EXISTING)
            }
        } catch (error: FileSystemException) {
            throw java.io.IOException(tr("Не удалось заменить аудиофайл. Проверь права на запись и закрой другие программы, которые используют этот файл."), error)
        }
    } finally {
        Files.deleteIfExists(copy)
    }
}

private fun writeStandardTags(copy: Path, changes: TrackEdits) {
    val audio = AudioFileIO.read(copy.toFile())
    val tag = audio.tagOrCreateAndSetDefault
    val fields = mapOf(
        FieldKey.TITLE to changes.title,
        FieldKey.ARTIST to changes.artist,
        FieldKey.ALBUM to changes.album,
        FieldKey.GENRE to changes.genre,
        FieldKey.DISC_NO to changes.disc?.takeIf { it > 0 }?.toString().orEmptyIfSpecified(changes.disc),
        FieldKey.TRACK to changes.number?.takeIf { it > 0 }?.toString().orEmptyIfSpecified(changes.number),
        FieldKey.ALBUM_ARTIST to changes.albumArtist,
        FieldKey.YEAR to changes.year,
        FieldKey.COMPOSER to changes.composer,
        FieldKey.COMMENT to changes.comment,
        FieldKey.LYRICS to changes.lyrics,
    )
    for ((key, value) in fields) {
        if (value == null || tag.matchesField(key, value)) continue
        val vorbis = tag.vorbisComment()
        if (key == FieldKey.ALBUM_ARTIST && vorbis != null) {
            // Remove alternate spellings so they cannot bring back a cleared or renamed credit.
            vorbisAlbumArtistFields.forEach { vorbis.deleteField(it) }
            if (value.isNotBlank()) vorbis.setField(vorbisAlbumArtistFields.first(), value.trim())
        } else if (value.isBlank()) tag.deleteField(key) else tag.setField(key, value.trim())
    }
    if (changes.removeArtwork || changes.artworkFile != null) {
        if (tag.firstArtwork != null) tag.deleteArtworkField()
        changes.artworkFile?.let { art ->
            require(Files.isRegularFile(art) && Files.size(art) in 1..MAX_ARTWORK_BYTES.toLong()) {
                "Choose a JPEG or PNG cover smaller than 10 MiB"
            }
            val artwork = ArtworkFactory.createArtworkFromFile(art.toFile())
            require(artwork.mimeType in setOf("image/jpeg", "image/png")) { tr("Выбери обложку в формате JPEG или PNG.") }
            tag.setField(artwork)
        }
    }
    AudioFileIO.write(audio)
    val saved = AudioFileIO.read(copy.toFile())
    for ((key, value) in fields) {
        if (value != null) check(saved.tag.matchesField(key, value)) {
            "Could not verify metadata change: $key"
        }
    }
    check(saved.audioHeader.trackLength == audio.audioHeader.trackLength) { tr("После редактирования изменилась длительность файла.") }
}

private fun readAudio(file: Path): AudioFile? =
    if (file.extension.lowercase(Locale.ROOT) in taggingExtensions) runCatching { AudioFileIO.read(file.toFile()) }.getOrNull()
    else null

private fun Tag?.vorbisComment(): VorbisCommentTag? = when (this) {
    is FlacTag -> vorbisCommentTag
    is VorbisCommentTag -> this
    else -> null
}

private fun Tag?.field(key: FieldKey): String {
    val value = runCatching { this?.getFirst(key) }.getOrNull().orEmpty().trimTagText()
    if (key != FieldKey.ALBUM_ARTIST || value.isNotEmpty()) return value
    val vorbis = vorbisComment() ?: return value
    return vorbisAlbumArtistFields.firstNotNullOfOrNull { field ->
        vorbis.getFirst(field).orEmpty().trimTagText().takeIf(String::isNotEmpty)
    }.orEmpty()
}

private fun Tag?.matchesField(key: FieldKey, value: String): Boolean {
    val saved = field(key)
    return if ((key == FieldKey.DISC_NO || key == FieldKey.TRACK) && value.isNotBlank()) {
        saved.substringBefore('/').trim().toIntOrNull() == value.toInt()
    } else saved == value.trim()
}

internal fun String.trimTagText(): String = trim { it == '\u0000' || it.isWhitespace() }
internal fun String.trackNumber(): Int = substringBefore('/').trim().toIntOrNull()?.coerceAtLeast(0) ?: 0

private fun String?.orEmptyIfSpecified(number: Int?): String? = if (number == null) null else orEmpty()

private fun fileAttributesMatch(before: BasicFileAttributes, after: BasicFileAttributes): Boolean =
    before.fileKey() == after.fileKey() && before.size() == after.size() && before.lastModifiedTime() == after.lastModifiedTime()
