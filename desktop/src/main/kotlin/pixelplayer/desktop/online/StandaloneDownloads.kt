package pixelplayer.desktop.online

import kotlinx.serialization.Serializable
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.audioExtensions
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import kotlin.io.path.extension
import kotlin.io.path.nameWithoutExtension

enum class DownloadService(val label: String) {
    Soulseek("Soulseek"), JioSaavn("JioSaavn"), VkMusic("VK Music")
}

data class StandaloneDownload(val file: OfflineFile, val services: Set<DownloadService>)

@Serializable
internal data class StandaloneDownloadRecord(val service: DownloadService, val size: Long, val modifiedAt: Long)

internal fun scanStandaloneDownloads(
    folders: Map<DownloadService, Path>, registered: Map<String, StandaloneDownloadRecord> = emptyMap(),
): List<StandaloneDownload> {
    val roots = folders.entries.groupBy { (_, path) ->
        runCatching { path.toRealPath() }.getOrNull()
    }
    return roots.flatMap { (root, entries) ->
        if (root == null) return@flatMap emptyList()
        val configured = entries.mapTo(linkedSetOf()) { it.key }
        try {
            Files.newDirectoryStream(root).use { paths ->
                paths.mapNotNull { path ->
                    standaloneDownload(path, configured, registered[path.toString()])
                }
            }
        } catch (_: IOException) {
            emptyList()
        }
    }
}

private fun standaloneDownload(
    path: Path, configured: Set<DownloadService>, record: StandaloneDownloadRecord?,
): StandaloneDownload? {
    val extension = path.extension.lowercase()
    if (extension !in audioExtensions || MusicServer.managedDownloadKey(path, requireComplete = false) != null) return null
    val attributes = downloadAttributes(path) ?: return null
    val vkMatch = vkSavedDownloadMatch(path)
    val service = record?.takeIf {
        it.size == attributes.size() && it.modifiedAt == attributes.lastModifiedTime().toMillis()
    }?.service ?: DownloadService.VkMusic.takeIf { vkMatch != null }
    if (service == null || service !in configured) return null
    val name = vkMatch?.let { path.fileName.toString().substring(0, it.range.first) } ?: path.nameWithoutExtension
    val localTrack = Track(path.toString(), name.substringAfter(" - "), name.substringBefore(" - ", ""), "", 0)
    return StandaloneDownload(OfflineFile(localTrack, attributes.size(), attributes.lastModifiedTime().toMillis()), setOf(service))
}

internal fun downloadAttributes(path: Path): BasicFileAttributes? = try {
    Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        .takeIf { it.isRegularFile && it.size() > 0 }
} catch (_: IOException) {
    null
}
