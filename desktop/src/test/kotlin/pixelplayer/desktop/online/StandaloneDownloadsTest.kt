package pixelplayer.desktop.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.io.TempDir
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.Preferences
import pixelplayer.desktop.PreferencesStore
import pixelplayer.desktop.library.LyricsLocation
import pixelplayer.desktop.library.MusicLibrary
import pixelplayer.desktop.library.TrackEdits
import pixelplayer.desktop.library.searchLibrary
import pixelplayer.desktop.library.writeSilentFlac
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StandaloneDownloadsTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun completedDownloadsAreLocalRoomAudioAndKeepTheirHistoryPolicy() = runBlocking {
        val profile = Files.createDirectory(root.resolve("profile"))
        val folder = Files.createDirectory(root.resolve("Downloads")).toRealPath()
        val files = listOf(DownloadService.Soulseek, DownloadService.JioSaavn, DownloadService.VkMusic).associate { service ->
            val file = writeSilentFlac(folder.resolve("Artist - " + service.name + ".flac"))
            file.toString() to StandaloneDownloadRecord(service, Files.size(file), Files.getLastModifiedTime(file).toMillis())
        }
        OfflineDownloadsStore(profile.resolve("offline-downloads.json")).write(OfflineDownloads(standaloneFiles = files))
        PreferencesStore(profile.resolve("preferences.json")).write(Preferences(soulseekDownloadFolder = folder.toString(),
            jioSaavnDownloadFolder = folder.toString(), vkDownloadFolder = folder.toString()))
        withContext(Dispatchers.Swing) {
            PlayerModel(profile).use { model ->
                withTimeout(15_000) { model.startupReady.first { it } }
                val links = model.links
                links.open()
                val options = withTimeout(10_000) { links.state.first { it.ready } }.options
                links.configure(options.copy(nick = "Desk"))
                links.host()
                withTimeout(10_000) { links.state.first { it.hosting } }
                assertEquals(files.keys, links.platform.localTracks().map { it.id }.toSet())
                assertTrue(links.platform.historyTracks().none { it.id in files })
                val downloads = model.state.value.standaloneDownloads.associateBy { it.file.track.path }
                for (path in files.keys) {
                    model.play(downloads.getValue(path).file.track)
                    assertEquals(path, links.platform.snapshot().track?.id)
                    assertFalse(links.platform.snapshot().service)
                }
                model.play(pixelplayer.desktop.library.Track("https://example.invalid/stream","online"))
                assertEquals(files.keys.last(), links.platform.snapshot().track?.id)
                links.leave()
            }
        }
    }

    private fun png(size: Int) = java.io.ByteArrayOutputStream().also {
        javax.imageio.ImageIO.write(java.awt.image.BufferedImage(size, size, 1), "png", it)
    }.toByteArray()

    @Test
    fun `VK download cover is available offline and matched by the whole id`() = runBlocking {
        val directory = root.resolve("vk-artwork")
        val bytes = png(8)
        assertEquals(null, savedVkArtwork(directory, "-10_25") { null })
        savedVkArtwork(directory, "-10_25") { bytes }
        assertEquals(null, savedVkArtwork(directory, "10_25") { null })
        val file = Files.write(root.resolve("Artist - Track [VK -10_25] (2).m4a"), ByteArray(9))
        withContext(Dispatchers.Swing) {
            PlayerModel(root).use { model ->
                withTimeout(10_000) { model.startupReady.first { it } }
                val local = pixelplayer.desktop.library.Track(file.toString(), "Track")
                assertContentEquals(bytes, model.artwork(local))
            }
        }
    }

    @Test
    fun `embedded artwork on a local download takes precedence over the VK cache`() = runBlocking {
        val file = writeSilentFlac(root.resolve("Artist - Track [VK -10_25].flac"))
        val picture = Files.write(root.resolve("custom.png"), png(8))
        val track = MusicLibrary(root).use { it.updateTags(it.readTrack(file), TrackEdits(artworkFile = picture)) }
        savedVkArtwork(root.resolve("vk-artwork"), "-10_25") { png(4) }
        withContext(Dispatchers.Swing) {
            PlayerModel(root).use { model ->
                withTimeout(10_000) { model.startupReady.first { it } }
                assertContentEquals(Files.readAllBytes(picture), model.artwork(track))
            }
        }
    }

    @Test
    fun `writing and removing lyrics keeps a registered download manageable`() = runBlocking {
        val profile = Files.createDirectory(root.resolve("profile"))
        val folder = Files.createDirectory(root.resolve("Soulseek")).toRealPath()
        val file = writeSilentFlac(folder.resolve("Artist - Song.flac"))
        val store = OfflineDownloadsStore(profile.resolve("offline-downloads.json"))
        val service = DownloadService.Soulseek
        val record = StandaloneDownloadRecord(service, Files.size(file), Files.getLastModifiedTime(file).toMillis())
        store.write(OfflineDownloads(standaloneFiles = mapOf(file.toString() to record)))
        PreferencesStore(profile.resolve("preferences.json")).write(Preferences(soulseekDownloadFolder = folder.toString()))
        fun PlayerModel.checkRegistration() {
            val downloads = scanStandaloneDownloads(mapOf(service to folder), store.read().standaloneFiles)
            assertEquals(listOf(file.toString()), downloads.map { it.file.track.path })
            assertEquals(downloads.single().file.modifiedAt, state.value.standaloneDownloads.single().file.modifiedAt)
            assertEquals(downloads.single().file.bytes, state.value.standaloneDownloads.single().file.bytes)
        }
        withContext(Dispatchers.Swing) {
            PlayerModel(profile).use { model ->
                withTimeout(10_000) { model.startupReady.first { it } }
                val track = model.state.value.tracks.single()
                model.checkRegistration()
                model.storeSearchedLyrics(track, "Test", embed = true)
                model.checkRegistration()
                model.removeLyrics(track, setOf(LyricsLocation.AUDIO_FILE))
                model.checkRegistration()
                model.storeSearchedLyrics(track, "Batch", embed = false)
                model.embedSavedLyrics()
                withTimeout(10_000) { model.state.first { !it.lyricsWriting } }
                model.checkRegistration()
            }
        }
    }

    @Test
    fun `missing JioSaavn folder prompts without recording a failed transfer`() = runBlocking {
        withContext(Dispatchers.Swing) {
            PlayerModel(root).use { model ->
                withTimeout(10_000) { model.startupReady.first { it } }
                val match = JioSaavnMatch("example", pixelplayer.desktop.library.Track("local", "Test"), null)
                model.downloadJioSaavn(match)
                assertTrue(model.state.value.error.orEmpty().contains("JioSaavn"))
                assertEquals(null, model.failedJioSaavnDownload.value)
                assertEquals(null, model.jioSaavnDownload.value)
            }
        }
    }

    @Test
    fun `counts completed files from each service once and omits partial files`() {
        val shared = Files.createDirectory(root.resolve("Shared")).toRealPath()
        val vk = Files.createDirectory(root.resolve("VK")).toRealPath()
        val soulseekFile = Files.write(shared.resolve("Artist - Soulseek.flac"), ByteArray(9))
        val jioFile = Files.write(shared.resolve("Artist - JioSaavn.m4a"), byteArrayOf(0, 0, 0, 12) + "ftypM4A ".encodeToByteArray())
        val vkFile = Files.write(vk.resolve("Artist - VK track [VK -10_25].mp3"), ByteArray(15))
        Files.write(vk.resolve("unfinished.part"), ByteArray(22))
        Files.write(vk.resolve("Empty [VK -10_26].mp3"), byteArrayOf())
        Files.write(vk.resolve("Unrelated.mp3"), ByteArray(63))
        Files.write(shared.resolve("a".repeat(64) + ".flac"), ByteArray(99))
        Files.write(shared.resolve("Unrelated legacy.flac"), ByteArray(99))
        val folders = mapOf(DownloadService.Soulseek to shared, DownloadService.JioSaavn to shared, DownloadService.VkMusic to vk)
        val registered = mapOf(soulseekFile to DownloadService.Soulseek, jioFile to DownloadService.JioSaavn).map { (file, service) ->
            val stored = checkNotNull(downloadAttributes(file))
            file.toRealPath().toString() to StandaloneDownloadRecord(service, stored.size(), stored.lastModifiedTime().toMillis())
        }.toMap()

        val downloads = scanStandaloneDownloads(folders, registered).associateBy { Path.of(it.file.track.path) }
        assertEquals(36L, downloads.values.sumOf { it.file.bytes })
        assertEquals(setOf(DownloadService.Soulseek), downloads.getValue(soulseekFile).services)
        assertEquals(setOf(DownloadService.JioSaavn), downloads.getValue(jioFile).services)
        assertEquals(setOf(DownloadService.VkMusic), downloads.getValue(vkFile).services)
        assertEquals("VK track", downloads.getValue(vkFile).file.track.title)
        assertEquals(mapOf(vkFile to "-10_25"), existingVkDownloadFiles(vk))
        Files.delete(vkFile)
        assertEquals(setOf(soulseekFile, jioFile), scanStandaloneDownloads(folders, registered).map { Path.of(it.file.track.path) }.toSet())
        Files.write(jioFile, ByteArray(20))
        assertEquals(listOf(soulseekFile), scanStandaloneDownloads(folders, registered).map { Path.of(it.file.track.path) })
    }

    @Test
    fun `removing a VK download refreshes the manager and keeps the playback cache and other files`() = runBlocking {
        val profile = Files.createDirectory(root.resolve("profile"))
        val folder = Files.createDirectory(root.resolve("VK")).toRealPath()
        val target = Files.write(folder.resolve("Artist - Track [VK -10_25].mp3"), ByteArray(9))
        val other = Files.write(folder.resolve("Artist - Other [VK -10_26].mp3"), ByteArray(15))
        val unrelated = Files.write(folder.resolve("Keep me.mp3"), ByteArray(11))
        val jioFolder = Files.createDirectory(root.resolve("Jio")).toRealPath()
        val jio = Files.write(jioFolder.resolve("Jio.flac"), ByteArray(9))
        val soulseekFolder = Files.createDirectory(root.resolve("Soulseek")).toRealPath()
        val soulseek = Files.write(soulseekFolder.resolve("Soulseek.flac"), ByteArray(9))
        PreferencesStore(profile.resolve("preferences.json")).write(Preferences(
            vkDownloadFolder = folder.toString(),
            jioSaavnDownloadFolder = jioFolder.toString(),
            soulseekDownloadFolder = soulseekFolder.toString(),
        ))
        val playlist = MusicLibrary(profile).use { it.createPlaylist("Local", listOf(target.toString())) }

        withContext(Dispatchers.Swing) {
            PlayerModel(profile).use { model ->
                withTimeout(10_000) { model.startupReady.first { it } }
                assertEquals(setOf(target, other, unrelated, jio, soulseek).mapTo(mutableSetOf(), Path::toString),
                    model.state.value.tracks.map { it.path }.toSet())
                assertTrue(model.state.value.folders.isEmpty())
                val search = searchLibrary("Artist Track", model.state.value.tracks, model.libraryGroups)
                assertEquals("Track", search.tracks.single().title)
                assertEquals("Artist", search.tracks.single().artist)
                assertEquals(search.tracks, model.tracksInPlaylist(playlist))
                assertTrue(model.libraryGroups.artists.single { it.name == "Artist" }.tracks.any {
                    it.path == target.toString()
                })
                val cache = Files.write(profile.resolve("vk-play/-10_25.audio"), ByteArray(20))
                model.refreshStandaloneDownloads()
                withTimeout(10_000) { model.state.first { it.standaloneDownloads.size == 2 && it.vkDownloaded.size == 2 } }
                model.removeVkDownload(VkTrack("fixture", -10, 25, "Track", "Artist", 0))
                val updated = withTimeout(10_000) {
                    model.state.first { it.standaloneDownloads.size == 1 && it.vkDownloaded == setOf("-10_26") }
                }
                assertEquals(other, Path.of(updated.standaloneDownloads.single().file.track.path))
                assertFalse(Files.exists(target))
                assertTrue(Files.exists(cache))
                assertTrue(Files.exists(unrelated))
                assertFalse(updated.tracks.any { it.path == target.toString() })
                model.setJioSaavnDownloadFolder(soulseekFolder)
                val changed = withTimeout(10_000) { model.state.first { state ->
                    state.tracks.none { it.path == jio.toString() }
                } }
                assertEquals(1, changed.tracks.count { it.path == soulseek.toString() })
                assertTrue(Files.exists(jio))
            }
        }
    }
}
