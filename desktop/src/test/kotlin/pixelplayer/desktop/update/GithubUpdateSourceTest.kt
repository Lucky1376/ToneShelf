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

    private fun metadataSource(vararg releases: String) = GithubUpdateSource(Path.of("unused-test-directory")) { uri ->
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
