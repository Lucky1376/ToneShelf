package pixelplayer.desktop.online

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.Track

class ServerSyncTest {
    @Test
    fun syncingAddsAndRemovesTracksAndKeepsTheLastCatalogOnFailure() {
        val response = AtomicReference(listOf("A", "B"))
        val status = AtomicInteger(200)
        val held = CountDownLatch(1)
        val release = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        val profile = Files.createTempDirectory("toneshelf-sync")
        server.executor = executor
        server.createContext("/") { exchange ->
            exchange.use {
                val login = it.requestURI.path == "/Users/AuthenticateByName"
                if (!login && status.get() == 0) {
                    it.sendResponseHeaders(200, 4096)
                    it.responseBody.write('{'.code)
                    it.responseBody.flush()
                    held.countDown()
                    release.await(15, TimeUnit.SECONDS)
                    return@createContext
                }
                val tracks = response.get()
                val body = if (login) """{"AccessToken":"fixture-token","User":{"Id":"user"}}"""
                else """{"TotalRecordCount":${tracks.size},"Items":[${tracks.joinToString { id ->
                    """{"Id":"$id","Name":"$id"}"""
                }}]}"""
                val bytes = body.encodeToByteArray()
                it.responseHeaders.set("Content-Type", "application/json")
                it.sendResponseHeaders(if (login) 200 else status.get(), bytes.size.toLong())
                it.responseBody.write(bytes)
            }
        }
        server.start()
        try {
            runBlocking {
                withContext(Dispatchers.Swing) {
                    PlayerModel(profile).use { model ->
                        val address = "http://127.0.0.1:${server.address.port}"
                        withTimeout(10_000) { model.startupReady.first { it } }
                        model.connectServer(ServerKind.JELLYFIN, address, "user", "fixture-password")
                        withTimeout(10_000) { model.state.first { !it.serverBusy && it.serverTracks.size == 2 } }

                        response.set(listOf("B", "C"))
                        model.syncServer()
                        val refreshed = withTimeout(10_000) {
                            model.state.first { !it.serverBusy && it.notice == tr("Серверная медиатека обновлена") }
                        }
                        assertEquals(listOf("B", "C"), refreshed.serverTracks.map(Track::title))

                        status.set(401)
                        model.syncServer()
                        val expired = withTimeout(10_000) { model.state.first { !it.serverBusy && it.serverNeedsLogin } }
                        assertEquals(refreshed.serverTracks, expired.serverTracks)
                        assertTrue(!expired.serverSyncError.isNullOrBlank())

                        status.set(200)
                        model.connectServer(ServerKind.JELLYFIN, address, "user", "fixture-password")
                        withTimeout(10_000) { model.state.first { !it.serverBusy && !it.serverNeedsLogin } }

                        status.set(0)
                        model.syncServer()
                        assertTrue(withContext(Dispatchers.IO) { held.await(10, TimeUnit.SECONDS) })
                        model.disconnectServer()
                        withTimeout(10_000) { model.state.first { !it.serverBusy && it.serverLabel == null } }
                    }
                }
            }
        } finally {
            release.countDown()
            server.stop(0)
            executor.shutdownNow()
            profile.toFile().deleteRecursively()
        }
    }
}
