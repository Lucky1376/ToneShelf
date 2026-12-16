package pixelplayer.desktop.update

import com.sun.jna.Platform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GithubUpdateSourceTest {
    private val payload = ByteArray(170_000) { (it % 239).toByte() }
    private val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload))
    private val root = "https://github.com/Lucky1376/ToneShelf/releases"
    private val cdn = "https://release-assets.githubusercontent.com/github-production-release-asset/test"

    @Test
    fun newestPublishedVersionUsesNumbersAndCanBeAPrerelease() {
        val source = metadataSource(
            release("ToneShelf-v0.9.9"),
            release("ToneShelf-v0.10.0", prerelease = true),
            release("ToneShelf-v9.0.0", draft = true),
            release("ToneShelf-v09.0.1"),
        )
        runBlocking {
            val update = assertNotNull(source.latest("0.1.0"))
            assertEquals("0.10.0", update.version)
            assertTrue(update.prerelease)
            assertEquals(URI("$root/tag/ToneShelf-v0.10.0"), update.page)
            assertNull(source.latest("0.10.0"))
        }
    }

    @Test
    fun maliciousAndUnverifiableAssetsAreIgnoredAndMsiCanServeAsFallback() {
        val tag = "ToneShelf-v1.2.3"
        val source = metadataSource(
            release(tag, assets = listOf(
                asset("ToneShelf-1.2.3.exe", tag, url = "https://foreign.example/ToneShelf-1.2.3.exe"),
                asset("../ToneShelf-1.2.3.exe", tag),
                asset("ToneShelf-1.2.3-windows-x64.exe", tag, digest = null),
                asset("ToneShelf-1.2.3.msi", tag),
            )),
        )
        val noVerifiedAsset = metadataSource(
            release(tag, assets = listOf(asset("ToneShelf-1.2.3.exe", tag, digest = null))),
        )
        runBlocking {
            assertEquals("ToneShelf-1.2.3.msi", assertNotNull(source.latest("1.2.2")).asset?.name)
            assertNull(assertNotNull(noVerifiedAsset.latest("1.2.2")).asset)
        }
    }

    @Test
    fun downloadsEachLinuxPackageAndWindowsInstallerFromACombinedRelease() = withUpdateDir { dir ->
        runBlocking {
            val tag = "ToneShelf-v1.1.0"
            val linux = listOf(
                Triple("deb", "amd64", "debian-amd64.deb"),
                Triple("deb", "aarch64", "debian-arm64.deb"),
                Triple("rpm", "x86_64", "fedora-amd64.rpm"),
                Triple("rpm", "arm64", "fedora-arm64.rpm"),
                Triple("zip", "amd64", "linux-amd64.zip"),
                Triple("zip", "aarch64", "linux-arm64.zip"),
                Triple("appimage", "x86_64", "x86_64.AppImage"),
                Triple("appimage", "arm64", "aarch64.AppImage"),
            )
            val linuxNames = linux.map { (_, _, suffix) -> "ToneShelf-1.1.0-$suffix" }
            val windows = listOf("ToneShelf-1.1.0.exe", "ToneShelf-1.1.0-windows-x64.exe",
                "ToneShelf-1.1.0.msi", "ToneShelf-1.1.0-windows-x64.msi")
            val windowsZip = "ToneShelf-1.1.0-windows-x64.zip"
            val android = listOf("ToneShelf-Android-1.1.0-arm64-v8a-11000.apk", "ToneShelf-Android-1.1.0-armeabi-v7a-11000.apk")

            suspend fun checkPackage(
                expected: String,
                offered: List<String>,
                pkg: LinuxUpdatePackage? = null,
                windowsPortableZip: Boolean = false,
            ) {
                val combined = release(tag, assets = offered.map { asset(it, tag) })
                val source = GithubUpdateSource(dir, pkg, windowsPortableZip) { uri ->
                    when (uri.toString()) {
                        "$root/download/$tag/$expected" -> connection(uri, 302, headers = mapOf("Location" to cdn))
                        cdn -> connection(uri, 200, payload)
                        else -> {
                            assertEquals("api.github.com", uri.host)
                            connection(uri, 200, "[$combined]".encodeToByteArray())
                        }
                    }
                }
                val update = assertNotNull(source.latest("1.0.0"))
                assertEquals(expected, update.asset?.name)
                val downloaded = source.download(update) { _, _ -> }
                assertEquals(expected, downloaded.fileName.toString())
                source.verify(update, downloaded)
            }

            val combinedAssets = linuxNames + windows + windowsZip + android
            linux.zip(linuxNames).forEach { (target, expected) ->
                val (format, arch) = target
                checkPackage(expected, combinedAssets, assertNotNull(LinuxUpdatePackage.detect(format, arch)))
            }
            windows.forEach { installer ->
                checkPackage(installer, linuxNames + android + windowsZip + installer)
            }
            checkPackage(windows.first(), combinedAssets)
            checkPackage(windowsZip, combinedAssets, windowsPortableZip = true)
            assertNull(LinuxUpdatePackage.detect(null, "amd64"))
            assertNull(LinuxUpdatePackage.detect("deb", "x86"))
        }
    }

    @Test
    fun linuxChoosesNewestCompatibleStableReleaseAndUpgradesSameVersionPreview() = runBlocking {
        val pkg = assertNotNull(LinuxUpdatePackage.detect("deb", "amd64"))
        val compatible = "ToneShelf-v0.5.0"
        val previous = release(compatible, assets = listOf(asset("ToneShelf-0.5.0-debian-amd64.deb", compatible)))
        val later = listOf(
            release("ToneShelf-v0.5.1", assets = listOf(asset("ToneShelf-0.5.1-debian-arm64.deb", "ToneShelf-v0.5.1"))),
            release("ToneShelf-v0.5.2", assets = listOf(asset("ToneShelf-0.5.2-debian-amd64.deb", "ToneShelf-v0.5.2", digest = null))),
            release("ToneShelf-v0.5.3", prerelease = true,
                assets = listOf(asset("ToneShelf-0.5.3-debian-amd64.deb", "ToneShelf-v0.5.3"))),
            release("ToneShelf-v0.5.4", draft = true,
                assets = listOf(asset("ToneShelf-0.5.4-debian-amd64.deb", "ToneShelf-v0.5.4"))),
            release("v0.5.5", assets = listOf(asset("ToneShelf-0.5.5-debian-amd64.deb", "v0.5.5"))),
            release("ToneShelf-v0.5.6-linux.4",
                assets = listOf(asset("ToneShelf-0.5.6-debian-amd64.deb", "ToneShelf-v0.5.6-linux.4"))),
        )
        val source = metadataSource(previous, *later.toTypedArray(), linuxPackage = pkg)
        assertEquals("0.5.0", source.latest("0.5.0-linux.4")?.version)
        assertEquals("0.5.0", source.latest("0.4.99")?.version)
        assertNull(source.latest("0.5.0"))
        assertNull(metadataSource(*later.toTypedArray(), linuxPackage = pkg).latest("0.4.99"))
    }

    @Test
    fun linuxDownloadRejectsCorruptPackageAndCanRetry() = withUpdateDir { dir ->
        val pkg = assertNotNull(LinuxUpdatePackage.detect("appimage", "amd64"))
        val tag = "ToneShelf-v1.2.3"
        val name = "ToneShelf-1.2.3-x86_64.AppImage"
        val metadata = "[${release(tag, assets = listOf(asset(name, tag)))}]".encodeToByteArray()
        var served = payload.clone().apply { this[42] = 15 }
        val source = GithubUpdateSource(dir, pkg) { uri ->
            if (uri.host == "api.github.com") connection(uri, 200, metadata)
            else {
                assertEquals("$root/download/$tag/$name", uri.toString())
                connection(uri, 200, served)
            }
        }
        runBlocking {
            val release = assertNotNull(source.latest("1.2.2"))
            assertEquals(UpdateFailure.Integrity,
                assertFailsWith<UpdateSourceException> { source.download(release) { _, _ -> } }.reason)
            assertTrue(namesIn(dir).isEmpty())
            served = payload
            val installer = source.download(release) { _, _ -> }
            assertEquals(name, installer.fileName.toString())
            source.verify(release, installer)
        }
    }

    @Test
    fun downloadsVerifiedInstallerWithProgressAndRejectsTamperingBeforeLaunch() = withUpdateDir { dir ->
        val source = downloadSource(dir, payload)
        runBlocking {
            val release = assertNotNull(source.latest("1.2.2"))
            val progress = mutableListOf<Long>()
            val installer = source.download(release) { received, total ->
                assertEquals(payload.size.toLong(), total)
                progress += received
            }
            assertContentEquals(payload, Files.readAllBytes(installer))
            assertEquals(0L, progress.first())
            assertEquals(payload.size.toLong(), progress.last())
            assertTrue(progress.zipWithNext().all { (before, after) -> after > before })
            assertEquals(listOf("ToneShelf-1.2.3.exe"), namesIn(dir))
            source.verify(release, installer)
            Files.write(installer, payload.clone().apply { this[42] = 15 })
            val failure = assertFailsWith<UpdateSourceException> { source.verify(release, installer) }
            assertEquals(UpdateFailure.Integrity, failure.reason)
        }
    }

    @Test
    fun rejectsForeignRedirectAndClearsFailedOrCancelledDownloads() = withUpdateDir { dir ->
        runBlocking {
            val source = downloadSource(dir, payload, redirect = "https://foreign.example/setup.exe")
            val update = assertNotNull(source.latest("1.2.2"))
            assertFailsWith<UpdateSourceException> { source.download(update) { _, _ -> } }
            assertTrue(namesIn(dir).isEmpty())

            val incorrect = downloadSource(dir, payload.clone().apply { this[42] = 15 })
            val failure = assertFailsWith<UpdateSourceException> { incorrect.download(update) { _, _ -> } }
            assertEquals(UpdateFailure.Integrity, failure.reason)
            assertTrue(namesIn(dir).isEmpty())

            val cancelled = downloadSource(dir, payload)
            assertFailsWith<CancellationException> {
                cancelled.download(update) { received, _ -> if (received > 0) throw CancellationException() }
            }
            assertTrue(namesIn(dir).isEmpty())
        }
    }

    @Test
    fun reportsRateLimitsAsACheckFailure() {
        val source = GithubUpdateSource(Path.of("unused-test-directory")) { uri ->
            connection(uri, 403, headers = mapOf("X-RateLimit-Remaining" to "0"))
        }
        runBlocking {
            val failure = assertFailsWith<UpdateSourceException> { source.latest("0.1.0") }
            assertEquals(UpdateFailure.RateLimited, failure.reason)
        }
    }

    @Test
    fun refusesToWriteOrVerifyThroughARedirectedUpdateDirectory() = withUpdateDir { dir ->
        withUpdateDir { target ->
            val link = dir.resolve("updates")
            if (Platform.isWindows()) {
                val process = ProcessBuilder("cmd.exe", "/c", "mklink", "/J", link.toString(), target.toString())
                    .redirectErrorStream(true)
                    .start()
                val log = process.inputStream.bufferedReader().use { it.readText() }
                assertEquals(0, process.waitFor(), log)
            } else {
                Files.createSymbolicLink(link, target)
            }
            try {
                val source = downloadSource(link, payload)
                runBlocking {
                    val release = assertNotNull(source.latest("1.2.2"))
                    val failure = assertFailsWith<UpdateSourceException> { source.download(release) { _, _ -> } }
                    assertEquals(UpdateFailure.Storage, failure.reason)
                    assertTrue(namesIn(target).isEmpty())
                    val validFile = Files.write(target.resolve("ToneShelf-1.2.3.exe"), payload)
                    assertFailsWith<UpdateSourceException> { source.verify(release, link.resolve(validFile.fileName)) }
                }
            } finally {
                Files.delete(link)
            }
        }
    }

    private fun metadataSource(vararg releases: String, linuxPackage: LinuxUpdatePackage? = null) =
        GithubUpdateSource(Path.of("unused-test-directory"), linuxPackage) { uri ->
        assertEquals("api.github.com", uri.host)
        connection(uri, 200, releases.joinToString(prefix = "[", postfix = "]").encodeToByteArray())
    }

    private fun downloadSource(dir: Path, bytes: ByteArray, redirect: String = cdn): GithubUpdateSource = GithubUpdateSource(dir) { uri ->
        val tag = "ToneShelf-v1.2.3"
        when (val url = uri.toString()) {
            "$root/download/$tag/ToneShelf-1.2.3.exe" -> connection(uri, 302, headers = mapOf("Location" to redirect))
            cdn -> connection(uri, 200, bytes)
            else -> {
                assertEquals("api.github.com", uri.host, url)
                val metadata = "[${release(tag, assets = listOf(
                    asset("ToneShelf-1.2.3.msi", tag), asset("ToneShelf-1.2.3.exe", tag),
                ))}]"
                connection(uri, 200, metadata.encodeToByteArray())
            }
        }
    }

    private fun release(tag: String, prerelease: Boolean = false, draft: Boolean = false, assets: List<String> = emptyList()): String =
        """{"tag_name":"$tag","name":"ToneShelf","prerelease":$prerelease,"draft":$draft,"body":"Playback improvements","published_at":"2026-12-06T19:32:12Z","assets":[${assets.joinToString()}]}"""

    private fun asset(name: String, tag: String, url: String = "$root/download/$tag/$name", digest: String? = "sha256:$hash"): String =
        """{"name":"$name","state":"uploaded","browser_download_url":"$url","size":${payload.size},"digest":${digest?.let { "\"$it\"" }}}"""

    private fun connection(uri: URI, status: Int, bytes: ByteArray = byteArrayOf(), headers: Map<String, String> = emptyMap()) =
        object : HttpURLConnection(uri.toURL()) {
            override fun getResponseCode() = status
            override fun getHeaderField(name: String) = headers[name]
            override fun getInputStream() = ByteArrayInputStream(bytes)
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
        }

    private fun namesIn(path: Path): List<String> = Files.list(path).use { files ->
        files.map { it.fileName.toString() }.sorted().toList()
    }

    private fun withUpdateDir(test: (Path) -> Unit) {
        val path = Files.createTempDirectory("toneshelf-update-test").toRealPath()
        try {
            test(path)
        } finally {
            Files.list(path).use { files -> files.forEach { Files.deleteIfExists(it) } }
            Files.delete(path)
        }
    }
}
