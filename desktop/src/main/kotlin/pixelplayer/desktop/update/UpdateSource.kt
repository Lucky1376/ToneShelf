package pixelplayer.desktop.update

import java.io.IOException
import java.net.URI
import java.nio.file.Path

internal interface UpdateSource {
    suspend fun latest(currentVersion: String): UpdateRelease?
    suspend fun download(release: UpdateRelease, onProgress: (received: Long, total: Long) -> Unit): Path
    suspend fun verify(release: UpdateRelease, installer: Path)
}

internal data class UpdateRelease(
    val version: String,
    val title: String,
    val notes: String,
    val publishedAt: String?,
    val prerelease: Boolean,
    val page: URI,
    val asset: UpdateAsset?,
)

internal data class UpdateAsset(val name: String, val size: Long, val uri: URI, val sha256: String)

internal enum class UpdateFailure { Network, RateLimited, Response, Integrity, NoInstaller, Storage }

internal class UpdateSourceException(val reason: UpdateFailure, message: String, cause: Throwable? = null) :
    IOException(message, cause)
