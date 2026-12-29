package pixelplayer.desktop.update

import com.sun.jna.Platform
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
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

    @Test
    fun windowsUsesTheDefaultLauncherAfterVerification() = runBlocking {
        if (!Platform.isWindows()) return@runBlocking
        val exe = Path.of(System.getProperty("java.home"), "bin", "java.exe")
        val msi = installer.resolveSibling("Обновление ToneShelf 1.1.0.msi")
        assertEquals(listOf(exe.toString()), windowsInstallerProcess(exe).command())
        val command = windowsInstallerProcess(msi).command()
        assertTrue(command.first().endsWith("System32\\msiexec.exe", ignoreCase = true))
        assertEquals(listOf("/i", msi.toString()), command.drop(1))
        // Running the JDK launcher without arguments is a harmless way to exercise a real EXE.
        val source = object : Source() {
            override suspend fun download(release: UpdateRelease, onProgress: (Long, Long) -> Unit) = exe
        }
        val controller = UpdateController(this, source, "0.1.0")
        withTimeout(5_000) {
            controller.check()
            controller.state.first { it is UpdateState.Available }
            controller.download()
            controller.state.first { it is UpdateState.Ready }
            val started = CompletableDeferred<Unit>()
            controller.install { started.complete(Unit) }
            started.await()
        }
        Unit
    }

    @Test
    fun failedWindowsLaunchKeepsTheFileAndRechecksItOnRetry() = runBlocking {
        withTimeout(3_000) {
            var checks = 0
            val source = object : Source() {
                override suspend fun verify(release: UpdateRelease, installer: Path) {
                    if (++checks > 1) throw IOException("File changed")
                }
            }
            val opened = CompletableDeferred<Path>()
            val controller = UpdateController(this, source, "0.1.0", openPath = { opened.complete(it) }) {
                throw IOException("Unable to start")
            }
            controller.check()
            controller.state.first { it is UpdateState.Available }
            controller.download()
            controller.state.first { it is UpdateState.Ready }
            controller.install { error("must stay open") }
            assertEquals(UpdateState.Failed(UpdateError.INSTALL, release, installer),
                controller.state.first { it is UpdateState.Failed })
            controller.openFolder()
            assertEquals(installer.parent, opened.await())
            controller.install { error("must stay open") }
            assertEquals(UpdateState.Failed(UpdateError.VERIFY, release),
                controller.state.first { it is UpdateState.Failed && it.error == UpdateError.VERIFY })
            assertEquals(2, checks)
        }
    }

    @Test
    fun linuxPackagesKeepPlayerOpenAndFallbackToFolderWhenHandlerFails() = runBlocking {
        withTimeout(3_000) {
            for (format in listOf(LinuxUpdateFormat.DEB, LinuxUpdateFormat.RPM, LinuxUpdateFormat.ZIP)) {
                val opened = Channel<Path>(Channel.UNLIMITED)
                val controller = UpdateController(this, Source(), "0.1.0", format, openPath = {
                    if (it == installer && format == LinuxUpdateFormat.RPM) throw IOException("No package handler")
                    opened.trySend(it).getOrThrow()
                }) { error("Windows installer") }
                controller.check(atStartup = true)
                assertEquals(release, controller.notice.first { it != null })
                controller.download()
                val ready = controller.state.first { it is UpdateState.Ready }
                if (format == LinuxUpdateFormat.ZIP) {
                    controller.openFolder()
                    assertEquals(installer.parent, opened.receive())
                } else {
                    controller.install { error("must stay open") }
                    if (format == LinuxUpdateFormat.DEB) {
                        assertEquals(installer, opened.receive())
                        assertEquals(ready, controller.state.first { it is UpdateState.Ready })
                    } else {
                        assertEquals(installer.parent, opened.receive())
                        assertEquals(UpdateState.Failed(UpdateError.INSTALL, release, installer), controller.state.value)
                    }
                }
            }
        }
    }

    @Test
    fun windowsPortableOpensDownloadedArchiveFolderWithoutLaunchingAnInstaller() = runBlocking {
        withTimeout(3_000) {
            val archive = installer.resolveSibling("ToneShelf-0.2.0-windows-x64.zip")
            val source = object : Source() {
                override suspend fun download(release: UpdateRelease, onProgress: (Long, Long) -> Unit): Path = archive
            }
            val opened = Channel<Path>(Channel.UNLIMITED)
            val controller = UpdateController(this, source, "0.1.0", windowsPortableZip = true, openPath = {
                opened.trySend(it).getOrThrow()
            }) { error("Windows portable archives cannot launch an installer") }
            controller.check()
            controller.state.first { it is UpdateState.Available }
            controller.download()
            val ready = controller.state.first { it is UpdateState.Ready }
            controller.install { error("Windows portable updates must leave the app open") }
            assertEquals(ready, controller.state.value)
            controller.openFolder()
            assertEquals(archive.parent, opened.receive())
        }
    }

    @Test
    fun appImageLaunchPreservesProfileAndSetsExecutableBeforeClosing() = runBlocking {
        if (!Platform.isLinux()) return@runBlocking
        val directory = Files.createTempDirectory("toneshelf appimage profile '")
        val file = Files.createFile(directory.resolve("ToneShelf-0.2.0-x86_64.AppImage"))
        try {
            withTimeout(3_000) {
                val source = object : Source() {
                    override suspend fun download(release: UpdateRelease, onProgress: (Long, Long) -> Unit): Path = file
                }
                val ready = CompletableDeferred<ProcessBuilder?>()
                val controller = UpdateController(this, source, "0.1.0", LinuxUpdateFormat.APP_IMAGE, directory)
                controller.check()
                controller.state.first { it is UpdateState.Available }
                controller.download()
                controller.state.first { it is UpdateState.Ready }
                controller.install { ready.complete(it) }
                val restart = assertNotNull(ready.await())
                assertTrue(Files.isExecutable(file))
                assertEquals(listOf(file.toString(), "--profile=$directory"), restart.command())
                val extracted = prepareAppImageLaunch(file, directory, "/tmp/appimage_extracted_0123456789abcdef0123456789abcdef")
                assertEquals(listOf(file.toString(), "--appimage-extract-and-run", "--profile=$directory"), extracted.command())
                val unrelated = prepareAppImageLaunch(file, directory, "/tmp/appimage_extracted_custom")
                assertEquals(restart.command(), unrelated.command())
                assertTrue(setOf("APPIMAGE", "APPDIR", "ARGV0", "OWD", "_JPACKAGE_LAUNCHER")
                    .none { it in restart.environment() })
                assertEquals("sudo apt install '/path with space/a'\"'\"'b.deb'",
                    packageInstallCommand(LinuxUpdateFormat.DEB, Path.of("/path with space/a'b.deb")))
            }
        } finally {
            Files.delete(file)
            Files.delete(directory)
        }
    }

    private open inner class Source : UpdateSource {
        override suspend fun latest(currentVersion: String) = release
        override suspend fun download(release: UpdateRelease, onProgress: (Long, Long) -> Unit) = installer
        override suspend fun verify(release: UpdateRelease, installer: Path) = Unit
    }
}
