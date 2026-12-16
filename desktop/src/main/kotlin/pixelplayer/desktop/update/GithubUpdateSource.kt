package pixelplayer.desktop.update

import com.sun.jna.Function
import com.sun.jna.NativeLibrary
import com.sun.jna.Platform
import com.sun.jna.WString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import pixelplayer.desktop.BuildInfo
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.coroutines.coroutineContext

internal class GithubUpdateSource(
    private val updateDir: Path,
    private val linuxPackage: LinuxUpdatePackage? = null,
    private val windowsPortableZip: Boolean = false,
    private val connect: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection },
) : UpdateSource {
    override suspend fun latest(currentVersion: String): UpdateRelease? {
        val preview = linuxPackage != null && linuxPreview.matches(currentVersion)
        val current = Version.parse(if (preview) currentVersion.substringBefore('-') else currentVersion)
            ?: throw UpdateSourceException(UpdateFailure.Response, "The installed version is invalid")
        val bytes = runInterruptible(Dispatchers.IO) {
            get(releasesApi, "application/vnd.github+json") { body ->
                body.readNBytes(maxReleaseMetadata + 1).also {
                    if (it.size > maxReleaseMetadata) {
                        throw UpdateSourceException(UpdateFailure.Response, "Release metadata is too large")
                    }
                }
            }
        }
        val releases = try {
            json.decodeFromString<List<ReleaseRecord>>(bytes.decodeToString())
        } catch (error: IllegalArgumentException) {
            throw UpdateSourceException(UpdateFailure.Response, "Invalid release metadata", error)
        }
        return releases.asSequence()
            .filterNot { it.draft }
            .mapNotNull { record -> Version.fromTag(record.tag)?.let { it to record } }
            .filter { (version, record) ->
                (version > current || preview && version == current) && isEligible(record.tag, version, record.prerelease)
            }
            .map { (version, record) -> version to record.toRelease(version, installerNames(version)) }
            .filter { (_, release) -> (linuxPackage == null && !windowsPortableZip) || release.asset != null }
            .maxWithOrNull(compareBy<Pair<Version, UpdateRelease>> { it.first }.thenBy { !it.second.prerelease })
            ?.second
    }

    override suspend fun download(release: UpdateRelease, onProgress: (received: Long, total: Long) -> Unit): Path {
        val asset = requireAsset(release)
        val context = coroutineContext
        return runInterruptible(Dispatchers.IO) {
            val directory = installerDirectory()
            val destination = directory.resolve(asset.name)
            requireRegularFileIfPresent(destination)
            val partial = storage { Files.createTempFile(directory, ".toneshelf-update-", ".part") }
            try {
                var previousProgressAt: Long? = null
                onProgress(0, asset.size)
                get(asset.uri, "application/octet-stream") { body ->
                    storage { Files.newOutputStream(partial, NOFOLLOW_LINKS) }.use { output ->
                        checkContents(body, asset, context::ensureActive) { bytes, count, received ->
                            storage { output.write(bytes, 0, count) }
                            val now = System.nanoTime()
                            if (received < asset.size && previousProgressAt?.let { now - it >= 80_000_000L } != false) {
                                onProgress(received, asset.size)
                                previousProgressAt = now
                            }
                        }
                    }
                }
                onProgress(asset.size, asset.size)
                context.ensureActive()
                requireRegularFileIfPresent(destination)
                storage {
                    try {
                        Files.move(partial, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(partial, destination, StandardCopyOption.REPLACE_EXISTING)
                    }
                }
                destination
            } finally {
                Files.deleteIfExists(partial)
            }
        }
    }

    override suspend fun verify(release: UpdateRelease, installer: Path) {
        val asset = requireAsset(release)
        val context = coroutineContext
        runInterruptible(Dispatchers.IO) {
            val directory = installerDirectory()
            if (installer.toAbsolutePath().normalize() != directory.resolve(asset.name)) {
                throw UpdateSourceException(UpdateFailure.Integrity, "Installer path is outside the update directory")
            }
            requireRegularFileIfPresent(installer)
            storage {
                Files.newInputStream(installer, NOFOLLOW_LINKS).use { body ->
                    checkContents(body, asset, context::ensureActive)
                }
            }
        }
    }

    private fun installerDirectory(): Path = storage {
        val directory = updateDir.toAbsolutePath().normalize()
        Files.createDirectories(directory.parent)
        Files.createDirectories(directory)
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS) || isReparsePoint(directory)) {
            throw UpdateSourceException(UpdateFailure.Storage, "The update directory is not a regular directory")
        }
        directory.toRealPath()
    }

    private fun requireRegularFileIfPresent(path: Path) {
        if (Files.exists(path, NOFOLLOW_LINKS) && (!Files.isRegularFile(path, NOFOLLOW_LINKS) || isReparsePoint(path))) {
            throw UpdateSourceException(UpdateFailure.Integrity, "Installer path is not a regular file")
        }
    }

    private fun requireAsset(release: UpdateRelease): UpdateAsset {
        val asset = release.asset ?: throw UpdateSourceException(UpdateFailure.NoInstaller, "This release has no verified installer")
        val version = Version.parse(release.version)
        val tag = release.page.path.substringAfterLast('/')
        if (version == null || Version.fromTag(tag) != version || !isEligible(tag, version, release.prerelease) ||
            release.page != releasePage(tag) ||
            asset.name !in installerNames(version) || asset.uri != assetLocation(tag, asset.name) ||
            !validSize(asset.size) || !sha256.matches(asset.sha256)
        ) {
            throw UpdateSourceException(UpdateFailure.Integrity, "Installer metadata is invalid")
        }
        return asset
    }

    private fun isEligible(tag: String, version: Version, prerelease: Boolean): Boolean =
        (linuxPackage == null && !windowsPortableZip) || (tag == "ToneShelf-v$version" && !prerelease)

    private fun installerNames(version: Version): List<String> {
        if (linuxPackage != null) return listOf(linuxPackage.assetName(version.toString()))
        if (windowsPortableZip) return listOf("ToneShelf-$version-windows-x64.zip")
        return listOf(
            "ToneShelf-$version.exe", "ToneShelf-$version-windows-x64.exe",
            "ToneShelf-$version.msi", "ToneShelf-$version-windows-x64.msi",
        )
    }

    private fun <T> get(initialUri: URI, accept: String, read: (InputStream) -> T): T {
        var uri = initialUri
        try {
            repeat(5) {
                val connection = connect(uri)
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 8_000
                    connection.readTimeout = 12_000
                    connection.setRequestProperty("User-Agent", "${BuildInfo.NAME}/${BuildInfo.version}")
                    connection.setRequestProperty("Accept", accept)
                    val status = connection.responseCode
                    when (status) {
                        200 -> return connection.inputStream.use(read)
                        301, 302, 303, 307, 308 -> {
                            val location = connection.getHeaderField("Location")
                            val next = location?.let { runCatching { uri.resolve(it) }.getOrNull() }
                            if (initialUri == releasesApi || next == null || !allowedRedirect(next)) {
                                throw UpdateSourceException(UpdateFailure.Response, "Unexpected GitHub redirect")
                            }
                            uri = next
                        }
                        429 -> throw UpdateSourceException(UpdateFailure.RateLimited, "GitHub limited update checks")
                        else -> {
                            val limited = status == 403 && connection.getHeaderField("X-RateLimit-Remaining") == "0"
                            throw UpdateSourceException(
                                if (limited) UpdateFailure.RateLimited else UpdateFailure.Response,
                                "GitHub returned HTTP $status",
                            )
                        }
                    }
                } finally {
                    connection.disconnect()
                }
            }
            throw UpdateSourceException(UpdateFailure.Response, "Too many GitHub redirects")
        } catch (error: UpdateSourceException) {
            throw error
        } catch (error: IOException) {
            throw UpdateSourceException(UpdateFailure.Network, "Could not connect to GitHub", error)
        }
    }
}

private val releasesApi = URI("https://api.github.com/repos/Lucky1376/ToneShelf/releases?per_page=30")
private val json = Json { ignoreUnknownKeys = true }
private val sha256 = Regex("[0-9a-f]{64}")
private val linuxPreview = Regex("[0-9]+\\.[0-9]+\\.[0-9]+-linux\\.[0-9]+")
private const val maxReleaseMetadata = 2 * 1024 * 1024
private const val maxInstallerSize = 1024L * 1024 * 1024

private data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
    override fun compareTo(other: Version): Int = compareValuesBy(this, other, Version::major, Version::minor, Version::patch)
    override fun toString() = "$major.$minor.$patch"

    companion object {
        private val numeric = Regex("(0|[1-9][0-9]{0,4})\\.(0|[1-9][0-9]{0,4})\\.(0|[1-9][0-9]{0,4})")

        fun parse(value: String): Version? = numeric.matchEntire(value)?.destructured?.let { (major, minor, patch) ->
            Version(major.toInt(), minor.toInt(), patch.toInt())
        }

        fun fromTag(tag: String): Version? = parse(tag.removePrefix("ToneShelf-").removePrefix("v"))
    }
}

@Serializable
private data class ReleaseRecord(
    @SerialName("tag_name") val tag: String = "",
    val name: String? = null,
    val body: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<AssetRecord> = emptyList(),
) {
    fun toRelease(version: Version, installerNames: List<String>): UpdateRelease {
        val asset = installerNames.firstNotNullOfOrNull { name ->
            assets.firstNotNullOfOrNull { candidate ->
                if (candidate.name == name) candidate.toAsset(tag) else null
            }
        }
        return UpdateRelease(
            version.toString(), name?.trim()?.takeIf(String::isNotEmpty)?.take(160) ?: "ToneShelf $version",
            body.orEmpty().take(24_000), publishedAt, prerelease, releasePage(tag), asset,
        )
    }
}

@Serializable
private data class AssetRecord(
    val name: String = "",
    val state: String = "",
    val size: Long = 0,
    @SerialName("browser_download_url") val url: String = "",
    val digest: String? = null,
) {
    fun toAsset(tag: String): UpdateAsset? {
        val location = assetLocation(tag, name)
        val hash = digest?.takeIf { it.startsWith("sha256:") }?.substringAfter(':')
        if (state != "uploaded" || !validSize(size) || url != location.toString() || hash == null || !sha256.matches(hash)) {
            return null
        }
        return UpdateAsset(name, size, location, hash)
    }
}

private fun validSize(size: Long) = size in 1..maxInstallerSize
private fun releasePage(tag: String) = URI("${BuildInfo.REPOSITORY}/releases/tag/$tag")
private fun assetLocation(tag: String, name: String) = URI("${BuildInfo.REPOSITORY}/releases/download/$tag/$name")

private fun allowedRedirect(uri: URI): Boolean =
    uri.scheme == "https" && uri.userInfo == null && (uri.port == -1 || uri.port == 443) &&
        uri.host in setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com")

private inline fun <T> storage(block: () -> T): T = try {
    block()
} catch (error: UpdateSourceException) {
    throw error
} catch (error: IOException) {
    throw UpdateSourceException(UpdateFailure.Storage, "Could not read or write the installer", error)
}

private fun checkContents(
    body: InputStream,
    asset: UpdateAsset,
    checkCancelled: () -> Unit,
    consume: (ByteArray, Int, Long) -> Unit = { _, _, _ -> },
) {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var received = 0L
    while (true) {
        checkCancelled()
        val count = body.read(buffer)
        if (count < 0) break
        received += count
        if (received > asset.size) {
            throw UpdateSourceException(UpdateFailure.Integrity, "Installer size differs from release metadata")
        }
        digest.update(buffer, 0, count)
        consume(buffer, count, received)
    }
    if (received != asset.size || HexFormat.of().formatHex(digest.digest()) != asset.sha256) {
        throw UpdateSourceException(UpdateFailure.Integrity, "Installer size or SHA-256 differs from release metadata")
    }
}

private val getFileAttributes by lazy {
    NativeLibrary.getInstance("kernel32").getFunction("GetFileAttributesW", Function.ALT_CONVENTION)
}

private fun isReparsePoint(path: Path): Boolean {
    if (!Platform.isWindows()) return false
    val attributes = getFileAttributes.invokeInt(arrayOf(WString(path.toString())))
    if (attributes == -1) throw UpdateSourceException(UpdateFailure.Storage, "Could not check installer file attributes")
    return attributes and 0x400 != 0
}
