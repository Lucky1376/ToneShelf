package pixelplayer.desktop.online

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.audio.AudioOutputProvider
import pixelplayer.desktop.audio.PCM_FRAME_BYTES
import pixelplayer.desktop.audio.PCM_RATE
import pixelplayer.desktop.audio.PcmOutput
import pixelplayer.desktop.i18n.tr
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem

class ServerPlaybackModelTest {
    @Test
    fun dayPlaybackKeepsRepeatsAndOnlyManualEarlyAdvanceCountsAsSkip() = runBlocking {
        val profile = Files.createTempDirectory("toneshelf-history")
        try {
            val audio = profile.resolve("a.wav")
            AudioInputStream(ByteArrayInputStream(ByteArray(16000 * 12)), AudioFormat(8000f, 16, 1, true, false), 96000).use {
                AudioSystem.write(it, AudioFileFormat.Type.WAVE, audio.toFile())
            }
            val a = Track(audio.toString(), "One", "Aria", "Moon", 12000)
            val b = a.copy(path = Files.copy(audio, profile.resolve("b.wav")).toString(), title = "Two")
            val missing = a.copy(path = profile.resolve("gone.wav").toString())
            withContext(Dispatchers.Swing) {
                PlayerModel(profile, null, TestAudioOutput).use { model ->
                    withTimeout(12000) { model.startupReady.first { it } }
                    model.setAppearance(model.state.value.appearance.copy(realWaveform = true))
                    model.replayHistory(listOf(missing, a, b, a))
                    val playing = withTimeout(12000) { model.state.first { it.current == a && it.audio.positionMs > 1250 } }
                    assertEquals(listOf(b, a), playing.queue.map { it.track })
                    assertTrue(withTimeout(12000) { model.waveform.first { it?.first == a.path } }!!.second.all { it == 0f })
                    model.next()
                    withTimeout(12000) { model.state.first { it.current == b && it.audio.positionMs >= 1300 && it.stats.size == 1 } }
                    model.stopPlayback()
                    withTimeout(12000) { model.state.first { it.stats.size == 2 } }
                    val journal = model.listeningJournal()
                    assertEquals(listOf(a, b), journal.all.events.map { it.track })
                    assertEquals(listOf(a), journal.all.mostSkipped.map { it.track })
                    assertEquals("Aria", journal.all.artists.single().name)
                    assertTrue(journal.all.time >= 2300L)
                    model.replayHistory(listOf(missing))
                    withTimeout(5000) { model.state.first { it.error != null } }
                    assertFalse(model.state.value.audio.playing)
                }
            }
        } finally {
            profile.toFile().deleteRecursively()
        }
    }

    @Test
    fun navidromePlaybackFromBothViewsSharesHistoryAndAppearsInDailyMix() = runBlocking {
        val durationSeconds = 12
        val profile = Files.createTempDirectory("toneshelf-navidrome-listening")
        val audio = ByteArrayOutputStream().also { out ->
            val format = AudioFormat(8000f, 16, 1, true, false)
            AudioInputStream(ByteArrayInputStream(ByteArray(16000 * durationSeconds)), format, 8000L * durationSeconds).use {
                AudioSystem.write(it, AudioFileFormat.Type.WAVE, out)
            }
        }.toByteArray()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/rest/") { exchange ->
            exchange.use {
                val fields = when (it.requestURI.path.substringAfterLast('/').substringBefore('.')) {
                    "ping" -> ""","type":"navidrome""""
                    "search3" -> if ("songOffset=0" in it.requestURI.query) {
                        ""","searchResult3":{"song":[{"id":"nav-song","title":"Server Song","artist":"Artist","album":"Album","duration":12,"suffix":"wav"}]}"""
                    } else ""","searchResult3":{}"""
                    "getPlaylists" -> ""","playlists":{}"""
                    "stream" -> {
                        it.responseHeaders.set("Content-Type", "audio/wav")
                        it.sendResponseHeaders(200, audio.size.toLong())
                        it.responseBody.write(audio)
                        return@createContext
                    }
                    else -> {
                        it.sendResponseHeaders(404, -1)
                        return@createContext
                    }
                }
                it.respond("""{"subsonic-response":{"status":"ok"$fields}}""")
            }
        }
        server.start()
        try {
            withContext(Dispatchers.Swing) {
                PlayerModel(profile, initialInput = null, outputProvider = TestAudioOutput).use { model ->
                    withTimeout(12_000) { model.startupReady.first { it } }
                    model.connectServer(ServerKind.SUBSONIC, "http://127.0.0.1:${server.address.port}", "listener", "fixture-password")
                    val connected = withTimeout(12_000) {
                        model.state.first { !it.serverBusy && it.dailyMix.isNotEmpty() }
                    }
                    val serverTrack = connected.serverTracks.single()
                    assertEquals(serverTrack.path, connected.dailyMix.single().path)
                    suspend fun playAndStop(track: pixelplayer.desktop.library.Track) {
                        model.play(track, listOf(track), shuffle = false)
                        withTimeout(12_000) {
                            model.state.first { it.audio.playing && it.audio.positionMs >= 2_000 }
                        }
                        model.stopPlayback()
                    }
                    playAndStop(serverTrack)
                    val recent = withTimeout(12_000) { model.state.first { it.recentTracks.isNotEmpty() } }
                    assertEquals(serverTrack.path, recent.recentTracks.single().path)
                    val firstPlayDuration = recent.stats.single().listenedMs

                    playAndStop(connected.dailyMixCatalog.tracks.single())
                    val both = withTimeout(12_000) { model.state.first { it.stats.singleOrNull()?.listenedMs?.let { ms -> ms > firstPlayDuration } == true } }
                    assertEquals(serverTrack.path, both.stats.single().path)
                    val journal = model.listeningJournal()
                    assertEquals(2, journal.all.events.size)
                    assertTrue(journal.all.songs.single().track.path.startsWith("pixelplayer:server-track:"))

                    model.disconnectServer()
                    val disconnected = withTimeout(12_000) {
                        model.state.first { !it.serverBusy && it.serverLabel == null && it.recentTracks.isEmpty() }
                    }
                    val historyTrack = disconnected.stats.single().track
                    assertEquals("Server Song", historyTrack.title)
                    assertTrue(historyTrack.path.startsWith("pixelplayer:server-track:"))
                    assertEquals(historyTrack, model.listeningJournal().all.songs.single().track)
                }
            }
        } finally {
            server.stop(0)
            profile.toFile().deleteRecursively()
        }
    }

    @Test
    fun serverFavoriteAndPlaylistSurviveReconnectAndUseDownloadedFileOffline() {
        val directory = Files.createTempDirectory("toneshelf-playback-integration-").toRealPath()
        val audio = ByteArrayOutputStream().also { out ->
            val format = AudioFormat(8000f, 16, 1, true, false)
            AudioInputStream(ByteArrayInputStream(ByteArray(16000)), format, 8000).use {
                AudioSystem.write(it, AudioFileFormat.Type.WAVE, out)
            }
        }.toByteArray()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.use {
                when (it.requestURI.path) {
                    "/Users/AuthenticateByName" -> it.respond("""{"AccessToken":"fixture-token","User":{"Id":"listener"}}""")
                    "/Items" -> it.respond("""
                        {"TotalRecordCount":2,"Items":[
                          {"Id":"saved","Name":"Saved","Container":"wav","RunTimeTicks":10000000},
                          {"Id":"stream","Name":"Stream only","Container":"wav","RunTimeTicks":10000000}
                        ]}
                    """.trimIndent())
                    "/Items/saved/Download" -> {
                        it.responseHeaders.set("Content-Type", "audio/wav")
                        it.sendResponseHeaders(200, audio.size.toLong())
                        it.responseBody.write(audio)
                    }
                    else -> it.sendResponseHeaders(404, -1)
                }
            }
        }
        server.start()
        try {
            runBlocking {
                withContext(Dispatchers.Swing) {
                    PlayerModel(directory.resolve("profile")).use { model ->
                        val base = "http://127.0.0.1:${server.address.port}"
                        val folder = Files.createDirectory(directory.resolve("downloads"))
                        withTimeout(10_000) { model.startupReady.first { it } }
                        model.connectServer(ServerKind.JELLYFIN, base, "listener", "fixture-password")
                        val original = withTimeout(10_000) { model.state.first { it.serverTracks.size == 2 && !it.serverBusy } }
                        val saved = original.serverTracks.first()
                        model.toggleFavorite(saved)
                        withTimeout(10_000) { model.state.first { it.favoriteTracks.singleOrNull()?.path == saved.path } }
                        model.createPlaylist("Fixture", original.serverTracks.map { it.path })
                        val id = withTimeout(10_000) { model.state.first { it.playlistTracks.size == 2 } }.playlists.single().id
                        model.setServerDownloadFolder(folder)
                        withTimeout(10_000) { model.state.first { it.offlineFolder != null } }
                        model.download(saved)
                        val local = withTimeout(10_000) {
                            model.state.first { it.offlineFiles.size == 1 && it.tracks.isNotEmpty() && it.offlineTransfers.isEmpty() }
                        }.offlineFiles.single().track

                        val exported = directory.resolve("fixture.m3u8")
                        model.exportPlaylist(id, exported)
                        withTimeout(10_000) { model.state.first { it.notice == tr("Плейлист сохранён · пропущено: {0}", 1) } }
                        assertEquals(listOf(exported.parent.relativize(java.nio.file.Path.of(local.path)).toString()),
                            Files.readAllLines(exported).filterNot { it.startsWith('#') })

                        model.disconnectServer()
                        val disconnected = withTimeout(10_000) { model.state.first { it.serverLabel == null && !it.serverBusy } }
                        assertEquals(listOf(local.path), model.tracksInPlaylist(id).map { it.path })
                        assertTrue(local.path in disconnected.favorites)

                        model.connectServer(ServerKind.JELLYFIN, base, "listener", "fixture-password")
                        val reconnected = withTimeout(10_000) { model.state.first { !it.serverBusy && it.serverTracks.size == 2 } }
                        val currentSource = reconnected.serverTracks.first()
                        assertNotEquals(saved.path, currentSource.path)
                        val favorites = withTimeout(10_000) { model.state.first { currentSource.path in it.favorites } }
                        assertEquals(listOf(local.path), favorites.favoriteTracks.map { it.path })
                        model.toggleFavorite(local)
                        withTimeout(10_000) { model.state.first { it.favoriteTracks.isEmpty() } }
                        assertFalse(currentSource.path in model.state.value.favorites)
                    }
                }
            }
        } finally {
            server.stop(0)
            directory.toFile().deleteRecursively()
        }
    }

    private fun HttpExchange.respond(json: String) {
        val bytes = json.toByteArray()
        responseHeaders.set("Content-Type", "application/json")
        sendResponseHeaders(200, bytes.size.toLong())
        responseBody.write(bytes)
    }

    private object TestAudioOutput : AudioOutputProvider {
        override fun inventory() = null

        override fun open(id: String?) = object : PcmOutput {
            override var playedFrames = 0L

            override fun start() = Unit
            override fun pause() = Unit
            override fun close() = Unit

            override fun write(buffer: ByteArray, count: Int) {
                val frames = count / PCM_FRAME_BYTES
                Thread.sleep(frames * 1000L / PCM_RATE)
                playedFrames += frames
            }
        }
    }
}
