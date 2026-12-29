package pixelplayer.desktop.library

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.util.Base64
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlin.io.path.createDirectory
import kotlin.io.path.createTempDirectory
import kotlin.io.path.exists
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertContentEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal fun writeSilentFlac(file: Path): Path {
    // 0.1 seconds of generated silence, including a FLAC padding block.
    val silence = "ZkxhQwAAACISABIAAAANAAANCsRA8AAAETrqd1mm6BHm3yxYfVK3laE2BAAADgYAAABmZm1wZWcAAAAAgQAAQ" +
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAD/+HkIABE5jAAAAMQN"
    return Files.write(file, Base64.getDecoder().decode(silence))
}

class MusicLibraryTest {
    @Test
    fun downloadRootsJoinTheLibraryWithoutBecomingManualFolders() = tempProfile { dir ->
        val music = dir.resolve("music").createDirectory()
        val jio = dir.resolve("jio").createDirectory()
        val vk = dir.resolve("vk").createDirectory()
        val soulseek = music.resolve("soulseek").createDirectory()
        val shared = writeWav(soulseek.resolve("shared.wav"))
        val jioSong = writeWav(jio.resolve("jio.wav"))
        val vkSong = writeWav(vk.resolve("vk.wav"))
        Files.write(vk.resolve("unfinished.wav.part"), byteArrayOf(1))
        Files.createFile(jio.resolve("empty.flac"))
        MusicLibrary(dir.resolve("profile")).use { library ->
            library.scan(music)
            library.scanDownloadFolders(listOf(jio, vk, soulseek, jio))
            assertEquals(listOf(music.toRealPath().toString()), library.folders())
            assertEquals(setOf(shared, jioSong, vkSong).map { it.toRealPath().toString() }.toSet(),
                library.tracks().map(Track::path).toSet())
            assertEquals(3, library.tracks().size)
            val edited = library.updateTags(library.readTrack(jioSong), TrackEdits(title = "Загруженный трек", artist = "Артист"))
            val tracks = library.tracks()
            val groups = groupLibrary(tracks)
            assertEquals(edited, tracks.single { it.path == edited.path })
            assertEquals(listOf(edited), groups.artists.single { it.name == "Артист" }.tracks)
            assertEquals(listOf(edited), searchLibrary("загруженный", tracks, groups).tracks)
            library.setServiceDownloads(setOf(edited.path))
            library.recordListening(edited.path, 10_000L, completed = true)
            assertTrue(library.listeningStats().isEmpty())

            Files.delete(vkSong)
            library.scanDownloadFolders(listOf(jio, vk))
            assertEquals(2, library.tracks().size)
            library.scanDownloadFolders(emptyList())
            assertEquals(listOf(shared.toRealPath().toString()), library.tracks().map(Track::path))
            assertTrue(Files.exists(jioSong))
        }
    }

    @Test
    fun albumArtistCanBeClearedAndChangedInFlacWithLegacyAliases() = tempProfile { dir ->
        val file = writeSilentFlac(dir.resolve("legacy.flac"))
        val audio = org.jaudiotagger.audio.AudioFileIO.read(file.toFile())
        val tag = audio.tagOrCreateAndSetDefault as org.jaudiotagger.tag.flac.FlacTag
        val aliases = listOf("ALBUMARTIST", "ALBUM ARTIST", "ALBUM_ARTIST")
        aliases.forEach { tag.setField(it, "Старый исполнитель") }
        tag.setField("ALBUMARTIST_CREDIT", "Сохранённое примечание")
        org.jaudiotagger.audio.AudioFileIO.write(audio)
        MusicLibrary(dir.resolve("profile")).use { library ->
            val old = library.readTrack(file)
            assertEquals("Старый исполнитель", old.albumArtist)
            val cleared = library.updateTags(old, TrackEdits(albumArtist = "", title = "Название"))
            assertEquals("Название", cleared.title)
            assertEquals("", cleared.albumArtist)
            val saved = org.jaudiotagger.audio.AudioFileIO.read(file.toFile()).tag as org.jaudiotagger.tag.flac.FlacTag
            assertTrue(aliases.all { saved.getFirst(it).isEmpty() })
            assertEquals("Сохранённое примечание", saved.getFirst("ALBUMARTIST_CREDIT"))
            val renamed = library.updateTags(cleared, TrackEdits(albumArtist = "Новый исполнитель"))
            assertEquals("Новый исполнитель", renamed.albumArtist)
            assertEquals(old.durationMs, renamed.durationMs)
            assertEquals(2, library.metadataBackups(old).size)
        }
    }

    @Test
    fun checkupSeparatesExactAndPossibleCopiesFromMissingFilesAndTags() = tempProfile { dir ->
        val music = dir.resolve("music").createDirectory()
        val first = writeWav(music.resolve("track.wav"))
        val copy = Files.copy(first, music.resolve("copy.wav"))
        val third = writeWav(music.resolve("third.wav"))
        val data = Files.readAllBytes(third)
        data[data.lastIndex] = 1
        Files.write(third, data)
        val song = Track(first.toString(), "Title", "Artist", "Album", 1000, year = "2024-02-29")
        val songs = listOf(song, song.copy(path = copy.toString(), artist = "", year = "2026-02-29"),
            song.copy(path = third.toString()), song.copy(path = "https://example.test/stream"))
        val missing = music.resolve("missing.wav").toString()
        var scanned = 0
        val result = kotlinx.coroutines.runBlocking {
            checkCollection(songs, listOf(missing, first.toString())) { count, _ -> scanned = count }
        }
        assertEquals(4, scanned)
        assertEquals(listOf(true, false), result.filter { it.kind == CollectionIssue.Copies }.map { it.exact })
        assertEquals(listOf("Исполнитель", "Год"), result.single { it.kind == CollectionIssue.Tags }.fields)
        assertEquals(missing, result.single { it.kind == CollectionIssue.Missing }.track.path)
        assertEquals(3, result.count { it.kind == CollectionIssue.Artwork })
        assertEquals(-1L, Files.mismatch(first, copy))
        assertContentEquals(data, Files.readAllBytes(third))
    }

    @Test
    fun smartImportsKeepFirstDateAcrossScansAndBackupsAndExcludeServiceFiles() = tempProfile { dir ->
        val music = dir.resolve("music").createDirectory()
        val local = writeWav(music.resolve("track.wav")).toRealPath().toString()
        val service = writeWav(music.resolve("service.wav")).toRealPath().toString()
        writeWav(music.resolve("legacy [VK -9_123].wav"))
        val backup = dir.resolve("smart.sqlite")
        val server = "pixelplayer:server-track:key"
        MusicLibrary(dir.resolve("profile")).use { library ->
            library.scan(music)
            library.setServiceDownloads(setOf(service))
            library.rememberServerTracks(listOf(server), 42)
            val before = library.personalAdditions()
            assertEquals(setOf(local, server), before.keys)
            assertTrue(before.getValue(local) > 0L)
            assertEquals(42L, before[server])
            library.rescan()
            library.rememberServerTracks(listOf(server), 100)
            assertEquals(before, library.personalAdditions())
            library.backup(backup)
            library.rememberServerTracks(listOf("pixelplayer:server-track:second"))
            library.restore(backup)
            assertEquals(before, library.personalAdditions())
        }
    }

    @Test
    fun overlappingFoldersDoNotDuplicateTracksAndRescanReconcilesDeletions() = tempProfile { dir ->
        val music = dir.resolve("music").createDirectory()
        val album = music.resolve("альбом").createDirectory()
        val wav = writeWav(album.resolve("Песня.wav"))
        MusicLibrary(dir.resolve("profile")).use { library ->
            assertEquals(1, library.scan(music).trackCount)
            assertEquals(1, library.scan(album).trackCount)
            val track = library.tracks().single()
            assertEquals("Песня", track.title)
            assertEquals(1_000L, track.durationMs)
            library.removeFolder(music)
            assertEquals(track, library.tracks().single())
            Files.delete(wav)
            assertEquals(0, library.rescan().single().trackCount)
            assertTrue(library.tracks().isEmpty())
        }
    }

    @Test
    fun missingFolderKeepsIndexUntilItIsAvailableAgain() = tempProfile { dir ->
        val music = dir.resolve("music").createDirectory()
        writeWav(music.resolve("track.wav"))
        MusicLibrary(dir.resolve("profile")).use { library ->
            library.scan(music)
            Files.move(music, dir.resolve("offline"))
            assertTrue(library.rescan().single().warnings.isNotEmpty())
            assertEquals("track", library.tracks().single().title)
        }
    }

    @Test
    fun backupRestoresFavoritesPlaylistsLyricsAndListeningHistory() = tempProfile { dir ->
        val music = dir.resolve("music").createDirectory()
        writeWav(music.resolve("one.wav"))
        writeWav(music.resolve("two.wav"))
        val profile = dir.resolve("profile")
        val backup = dir.resolve("library backup.sqlite")
        Files.writeString(music.resolve("one.lrc"), "[00:02.30]nearby")
        MusicLibrary(profile).use { library ->
            library.scan(music)
            val one = library.tracks().first()
            val two = library.tracks().last()
            assertEquals("[00:02.30]nearby", library.lyrics(one))
            library.saveLyrics(one, "[00:02.30]edited")
            library.setFavorite(one.path, true)
            val list = library.createPlaylist("Ночь")
            library.addToPlaylist(list, two.path)
            library.addToPlaylist(list, one.path)
            library.moveInPlaylist(list, 1, 0)
            library.addToPlaylist(list, one.path)
            library.recordListening(one.path, 10_000, completed = true)
            library.recordListening(one.path, 4_000, completed = false)
            val recording = "1b86d581-9a75-4239-8a35-074248906eba"
            val artist = "b94aa622-dece-4f34-9518-ef809fff2595"
            library.saveMusicBrainz(one.path, recording, null, listOf(artist))
            library.backup(backup)
            library.deletePlaylist(list)
            library.setFavorite(one.path, false)
            assertFails { library.restore(dir.resolve("invalid.sqlite").apply { writeText("not sqlite") }) }
            assertFalse(one.path in library.favorites())
            library.restore(backup)
            assertTrue(one.path in library.favorites())
            assertEquals("Ночь", library.playlists().single().name)
            assertEquals(listOf(one, two), library.playlistTracks(list))
            assertEquals("[00:02.30]edited", library.lyrics(one))
            val stats = library.listeningStats().single()
            assertEquals(14_000L, stats.listenedMs)
            assertEquals(1L, stats.playCount)
            assertEquals(MusicBrainzIds(recording, null, listOf(artist)), library.musicBrainz(one.path))
        }
        MusicLibrary(profile).use { library ->
            assertEquals(2, library.tracks().size)
            assertEquals(1, library.favorites().size)
        }
    }

    @Test
    fun metadataEditorWritesUnicodeTagsWithoutChangingAudioDuration() = tempProfile { dir ->
        val music = dir.resolve("music").createDirectory()
        val source = writeWav(music.resolve("original.wav"))
        MusicLibrary(dir.resolve("profile")).use { library ->
            library.scan(music)
            val original = library.tracks().single()
            val updated = library.updateTags(original, TrackEdits(title = "Полёт", artist = "Север"))
            assertEquals("Полёт", updated.title)
            assertEquals("Север", updated.artist)
            assertEquals(original.durationMs, updated.durationMs)
            assertEquals(updated, library.readTrack(source))
            assertEquals(updated, library.tracks().single())
            assertTrue(library.metadataBackups(updated).single().exists())
        }
    }

    @Test
    fun riffInfoTagsAndAlreadyCachedMetadataHideNullTerminators() = tempProfile { dir ->
        val music = dir.resolve("music").createDirectory()
        val file = writeWav(music.resolve("track.wav"))
        val riff = Files.readAllBytes(file)
        val info = "LIST\u0010\u0000\u0000\u0000INFOINAM\u0004\u0000\u0000\u0000Sky\u0000".toByteArray(Charsets.US_ASCII)
        ByteBuffer.wrap(riff).order(ByteOrder.LITTLE_ENDIAN).putInt(4, riff.size + info.size - 8)
        Files.write(file, riff + info)
        val profile = dir.resolve("profile")
        MusicLibrary(profile).use { library ->
            assertEquals("Sky", library.readTrack(file).title)
            library.scan(music)
            assertEquals("Sky", library.tracks().single().title)
        }
        DriverManager.getConnection("jdbc:sqlite:${profile.resolve("library.sqlite")}").use { db ->
            db.createStatement().use { it.executeUpdate("UPDATE tracks SET title = 'Sky' || char(0)") }
        }
        MusicLibrary(profile).use { library ->
            assertEquals("Sky", library.tracks().single().title)
        }
    }

    @Test
    fun embeddedLyricsRoundTripThroughTheSafeTagWriter() = tempProfile { dir ->
        val source = writeWav(dir.resolve("track.wav"))
        MusicLibrary(dir.resolve("profile")).use { library ->
            val track = library.readTrack(source)
            val lyrics = "[00:00.00]Первая строка\n[00:00.50]Вторая строка"
            assertTrue(library.canEmbedLyrics(track))
            library.embedLyrics(track, lyrics)
            assertEquals(lyrics, library.lyrics(track))
            assertTrue(library.metadataBackups(track).single().exists())
            dir.resolve("track.lrc").writeText("Local sidecar")
            assertEquals(lyrics, library.lyricsForAi(track))
            library.saveLyrics(track, "Saved lyrics")
            assertEquals("Saved lyrics", library.lyricsForAi(track))
        }
    }

    @Test
    fun lyricsDeletionTargetsSelectedLocationsAndPreservesSidecar() = tempProfile { dir ->
        val source = writeWav(dir.resolve("track.wav"))
        MusicLibrary(dir.resolve("profile")).use { library ->
            val track = library.readTrack(source)
            val player = setOf(LyricsLocation.PLAYER)
            val audioFile = setOf(LyricsLocation.AUDIO_FILE)
            library.embedLyrics(track, "Embedded lyrics")
            library.saveLyrics(track, "Saved lyrics")
            assertEquals(player + audioFile, library.removableLyrics(track))

            library.removeLyrics(track, player)
            assertEquals("Embedded lyrics", library.lyrics(track))
            assertEquals(audioFile, library.removableLyrics(track))

            library.saveLyrics(track, "Saved again")
            library.removeLyrics(track, audioFile)
            assertNull(readEmbeddedLyrics(source))
            assertEquals("Saved again", library.lyrics(track))

            library.embedLyrics(track, "Embedded again")
            val sidecar = dir.resolve("track.lrc").apply { writeText("Sidecar lyrics") }
            library.removeLyrics(track, player + audioFile)
            assertEquals(emptySet(), library.removableLyrics(track))
            assertNull(readEmbeddedLyrics(source))
            assertEquals("Sidecar lyrics", library.lyrics(track))
            assertTrue(sidecar.exists())
        }
    }

    @Test
    fun failedAudioLyricsDeletionKeepsThePlayerCopy() = tempProfile { dir ->
        val source = writeWav(dir.resolve("track.wav"))
        MusicLibrary(dir.resolve("profile")).use { library ->
            val track = library.readTrack(source)
            library.embedLyrics(track, "Embedded lyrics")
            library.saveLyrics(track, "Saved lyrics")
            Files.delete(source)
            assertFails { library.removeLyrics(track, LyricsLocation.entries.toSet()) }
            assertEquals("Saved lyrics", library.lyrics(track))
        }
    }

    @Test
    fun batchWritePreservesChangedAndUnwritableLyrics() = tempProfile { dir ->
        val wav = writeWav(dir.resolve("track.wav"))
        val missing = Track(dir.resolve("unavailable.wav").toString(), "Unavailable")
        val lyrics = "[00:00.00]First line\n[00:00.50]Second line"
        MusicLibrary(dir.resolve("profile")).use { library ->
            val track = library.readTrack(wav)
            library.saveLyrics(track, lyrics)
            library.saveLyrics(missing, "try later")
            assertFalse(library.embedSavedLyrics(track, "previous search"))
            assertFalse(library.embedSavedLyrics(missing, "try later"))
            assertTrue(library.embedSavedLyrics(track, lyrics))
            assertEquals(lyrics, readEmbeddedLyrics(wav))
            assertEquals(listOf(missing.path to "try later"), library.savedLyricsFiles().map { it.first.path to it.second })
        }
    }

    @Test
    fun lrcSupportsRepeatedStampsFractionsAndOffset() {
        val lyrics = parseLyrics("\uFEFF[ar:Artist]\n[00:03.4][01:02.045]First\n[00:00.01]Intro\n[offset:-20]\n[00:10]<00:10.20>Word <00:10.80>line")
        assertEquals(listOf(0L, 3_380L, 9_980L, 62_025L), lyrics.map { it.timeMs })
        assertEquals(listOf("Intro", "First", "Word line", "First"), lyrics.map { it.text })
        assertEquals(listOf(10_180L, 10_780L), lyrics[2].words.map { it.timeMs })
        assertEquals(listOf("plain", "text"), parseLyrics("plain\ntext").map { it.text })
    }

    @Test
    fun ttmlSidecarUsesUpstreamTimingAndRejectsEntityDeclarations() = tempProfile { dir ->
        val music = dir.resolve("music").createDirectory()
        writeWav(music.resolve("song.wav"))
        music.resolve("song.ttml").writeText(
            """<tt xmlns="http://www.w3.org/ns/ttml"><body><div>
                <p begin="1.25s"><span begin="1.25s" end="1.5s">First</span> <span begin="1.5s">word</span></p>
            </div></body></tt>""",
        )
        MusicLibrary(dir.resolve("profile")).use { library ->
            library.scan(music)
            val line = parseLyrics(library.lyrics(library.tracks().single()).orEmpty()).single()
            assertEquals(1_250L, line.timeMs)
            assertEquals("First word", line.text)
            assertEquals(listOf(1_250L, 1_500L), line.words.map { it.timeMs })
        }
        assertTrue(parseLyrics("""<!DOCTYPE tt [<!ENTITY file SYSTEM "file:///unreadable">]><tt>&file;</tt>""").isEmpty())
    }

    @Test
    fun m3uImportsLocalTracksAndPreservesUnicodeAndOrderAcrossExport() = tempProfile { dir ->
        val music = dir.resolve("music").createDirectory()
        val first = writeWav(music.resolve("один.wav"))
        val second = writeWav(music.resolve("два.wav"))
        val input = dir.resolve("Ночь.m3u8")
        input.writeText("\uFEFF#EXTM3U\n#EXTINF:1,Two\nmusic/два.wav\n" +
            first.toUri().toASCIIString() + "\nmusic/два.wav\nhttps://example.test/stream\nmissing.wav\n")
        MusicLibrary(dir.resolve("first-profile")).use { library ->
            val result = library.importPlaylist(input)
            assertEquals(2, result.imported)
            assertEquals(3, result.skipped)
            assertEquals("Ночь", library.playlists().single().name)
            assertEquals(listOf(second.toRealPath().toString(), first.toRealPath().toString()),
                library.playlistTracks(result.id).map { it.path })
            library.exportPlaylist(result.id, dir.resolve("round-trip.m3u8"))
        }
        MusicLibrary(dir.resolve("second-profile")).use { library ->
            val result = library.importPlaylist(dir.resolve("round-trip.m3u8"))
            assertEquals(listOf("два", "один"), library.playlistTracks(result.id).map { it.title })
        }
    }

    @Test
    fun unsupportedTagFormatUsesFfmpegMetadataAndEmbeddedArtworkFromAnOpusFile() = tempProfile { dir ->
        val source = dir.resolve("Тишина.opus")
        val sample = "T2dnUwACAAAAAAAAAAD/LE5FAAAAAI2/+gMBE09wdXNIZWFkAQE4AYC7AAAAAABPZ2dTAAAAAAAAAAAAAP8sTkUB" +
            "AAAAR6xWcQL/DU9wdXNUYWdzDQAAAExhdmY1OC4yMC4xMDAEAAAAHQAAAGVuY29kZXI9TGF2YzU4LjM1LjEwMCBsaWJvcHVz" +
            "CwAAAHRpdGxlPVNldmVyDAAAAGFydGlzdD1Qb2xhcqsAAABNRVRBREFUQV9CTE9DS19QSUNUVVJFPUFBQUFBd0FBQUFscGJ" +
            "XRm5aUzl3Ym1jQUFBQUFBQUFBQVFBQUFBRUFBQUFnQUFBQUFBQUFBRWFKVUU1SERRb2FDZ0FBQUExSlNFUlNBQUFBQVFBQUFBRUl" +
            "CZ0FBQUI4VnhJa0FBQUFOU1VSQlZBZ2RZL2pQd1BBZkFBV0FBajlKd3UyMEFBQUFBRWxGVGtTdVFtQ0NPZ2dTAAT4EwAAAAAAAP8s" +
            "TkUCAAAAX5YLyQYDAwMDAwP4//74//74//74//74//74//4="
        val png = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVQIHWP4z8DwHwAFgAI/ScLttAAAAABJRU5ErkJggg==")
        Files.write(source, Base64.getDecoder().decode(sample))
        MusicLibrary(dir.resolve("profile")).use { library ->
            val track = library.readTrack(source)
            assertEquals("Sever", track.title)
            assertEquals("Polar", track.artist)
            assertTrue(track.durationMs in 100..109)
            assertContentEquals(png, library.artwork(track))
            assertTrue(library.canEmbedLyrics(track))
            val lyrics = "[00:00.01]Русский текст\n" + "[00:00.02]Строка\n".repeat(5_000)
            library.embedLyrics(track, lyrics)
            assertEquals(lyrics.trim(), library.lyrics(track))
            assertEquals(track, library.readTrack(source))
            assertContentEquals(png, library.artwork(track))

            val saved = "[00:00.01]Новая строка"
            library.saveLyrics(track, saved)
            assertTrue(library.embedSavedLyrics(track, saved))
            assertEquals(saved, readEmbeddedLyrics(source))
            assertTrue(library.savedLyricsFiles().isEmpty())
            library.removeLyrics(track, setOf(LyricsLocation.AUDIO_FILE))
            assertNull(library.lyrics(track))
            assertEquals(track, library.readTrack(source))
            assertContentEquals(png, library.artwork(track))
        }
    }

    private fun tempProfile(run: (Path) -> Unit) {
        val directory = createTempDirectory("pixelplayer-library-")
        try {
            run(directory)
        } finally {
            Files.walk(directory).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists)
            }
        }
    }

    private fun writeWav(path: Path): Path {
        val format = AudioFormat(16_000f, 16, 1, true, false)
        AudioInputStream(ByteArrayInputStream(ByteArray(32_000)), format, 16_000).use {
            AudioSystem.write(it, AudioFileFormat.Type.WAVE, path.toFile())
        }
        return path
    }
}
