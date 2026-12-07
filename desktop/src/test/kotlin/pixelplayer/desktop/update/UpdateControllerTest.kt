package pixelplayer.desktop.update

import java.io.IOException
import java.net.URI
import java.nio.file.Path
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateControllerTest {
    private val url = URI("https://github.com/Lucky1376/ToneShelf/releases")
    private val release = UpdateRelease("0.2.0", "ToneShelf 0.2.0", "", null, false, url,
        UpdateAsset("ToneShelf-0.2.0.exe", 100, url, "0".repeat(64)))
    private val installer = Path.of("ToneShelf-0.2.0.exe").toAbsolutePath()

    @Test
    fun silentCheckOffersUpdateAndOnlyExplicitInstallLaunchesVerifiedFile() = runBlocking {
        withTimeout(3_000) {
            val transfer = CompletableDeferred<Unit>()
            val installed = CompletableDeferred<Unit>()
            val events = mutableListOf<String>()
            val source = object : Source() {
                override suspend fun download(release: UpdateRelease, onProgress: (Long, Long) -> Unit): Path {
                    onProgress(35, 100)
                    transfer.await()
                    return installer
                }
                override suspend fun verify(release: UpdateRelease, installer: Path) { events += "verify" }
            }
            val controller = UpdateController(this, source, "0.1.0") { events += "launch" }
            controller.check(atStartup = true)
            assertEquals(release, controller.notice.first { it != null })
            assertEquals(UpdateState.Available(release), controller.state.value)
            controller.dismissNotice()
            controller.download()
            assertEquals(UpdateState.Downloading(release, 35, 100),
                controller.state.first { it is UpdateState.Downloading && it.received == 35L })
            transfer.complete(Unit)
            controller.state.first { it is UpdateState.Ready }
            assertTrue(events.isEmpty())
            controller.install { events += "exit"; installed.complete(Unit) }
            controller.install { events += "duplicate exit" }
            installed.await()
            assertEquals(listOf("verify", "launch", "exit"), events)
        }
    }

    @Test
    fun cancellationCanRetryAndCorruptedDownloadNeverLaunches() = runBlocking {
        withTimeout(3_000) {
            var attempts = 0
            var launched = false
            val source = object : Source() {
                override suspend fun download(release: UpdateRelease, onProgress: (Long, Long) -> Unit): Path {
                    if (++attempts == 1) {
                        onProgress(30, 100)
                        awaitCancellation()
                    }
                    return installer
                }
                override suspend fun verify(release: UpdateRelease, installer: Path) { throw IOException() }
            }
            val controller = UpdateController(this, source, "0.1.0") { launched = true }
            controller.check()
            controller.state.first { it is UpdateState.Available }
            assertNull(controller.notice.value)
            controller.download()
            controller.state.first { it is UpdateState.Downloading && it.received == 30L }
            controller.cancelDownload()
            controller.state.first { it is UpdateState.Available }
            controller.download()
            controller.state.first { it is UpdateState.Ready }
            controller.install { error("must stay open") }
            assertEquals(UpdateState.Failed(UpdateError.VERIFY, release),
                controller.state.first { it is UpdateState.Failed })
            assertEquals(false, launched)
        }
    }

    private open inner class Source : UpdateSource {
        override suspend fun latest(currentVersion: String) = release
        override suspend fun download(release: UpdateRelease, onProgress: (Long, Long) -> Unit) = installer
        override suspend fun verify(release: UpdateRelease, installer: Path) = Unit
    }
}
