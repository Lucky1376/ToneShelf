package pixelplayer.desktop.online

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

internal fun scanStandaloneDownloads(folders: Map<DownloadService, Path>): List<StandaloneDownload> {
    val roots = folders.entries.groupBy { (_, path) ->
        runCatching { path.toRealPath() }.getOrNull()
    }
    return roots.flatMap { (root, entries) ->
        if (root == null) return@flatMap emptyList()
        val configured = entries.mapTo(linkedSetOf()) { it.key }
        try {
            Files.newDirectoryStream(root).use { paths ->
                paths.mapNotNull { path ->
                    standaloneDownload(path, configured)
                }
            }
        } catch (_: IOException) {
            emptyList()
        }
    }
}

private fun standaloneDownload(path: Path, configured: Set<DownloadService>): StandaloneDownload? {
    val extension = path.extension.lowercase()
    if (extension !in audioExtensions || MusicServer.managedDownloadKey(path, requireComplete = false) != null) return null
    val attributes = downloadAttributes(path) ?: return null
    val vkMatch = vkSavedDownloadMatch(path)
    val services = if (vkMatch != null) {
        setOf(DownloadService.VkMusic).intersect(configured)
    } else {
        configured.filterTo(linkedSetOf()) {
            it == DownloadService.Soulseek || (it == DownloadService.JioSaavn && extension == "m4a" && isJioSaavnDownload(path))
        }
    }
    if (services.isEmpty()) return null
    val name = vkMatch?.let { path.fileName.toString().substring(0, it.range.first) } ?: path.nameWithoutExtension
    val localTrack = Track(path.toString(), name.substringAfter(" - "), name.substringBefore(" - ", ""), "", 0)
    return StandaloneDownload(OfflineFile(localTrack, attributes.size(), attributes.lastModifiedTime().toMillis()), services)
}

internal fun downloadAttributes(path: Path): BasicFileAttributes? = try {
    Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        .takeIf { it.isRegularFile && it.size() > 0 }
} catch (_: IOException) {
    null
}
