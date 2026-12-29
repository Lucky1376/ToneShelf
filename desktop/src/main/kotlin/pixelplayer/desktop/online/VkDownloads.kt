package pixelplayer.desktop.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.bytedeco.ffmpeg.ffmpeg
import org.bytedeco.javacpp.Loader
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.TimeUnit

internal val VkTrack.downloadId get() = "${ownerId}_${id}"

private val savedVkTrack = Regex(""" \[VK (-?\d+_\d+)](?: \([0-9]+\))?\.(mp3|m4a|flac|ogg|wav|aac)$""")

internal fun vkSavedDownloadMatch(file: Path) = savedVkTrack.find(file.fileName.toString())

internal fun savedVkArtwork(directory: Path, id: String, load: () -> ByteArray?): ByteArray? {
    require(id.matches(Regex("-?\\d+_\\d+")))
    val target = directory.resolve("$id.cover")
    if (Files.isRegularFile(target, NOFOLLOW_LINKS)) {
        val cached = runCatching { Files.newInputStream(target).use { it.readNBytes(8_000_001) } }.getOrNull()
        if (cached != null && cached.size in 1..8_000_000) return cached
    }
    val bytes = load()?.takeIf { it.size in 1..8_000_000 } ?: return null
    try {
        Files.createDirectories(directory)
        val partial = Files.createTempFile(directory, ".cover-", ".part")
        try {
            Files.write(partial, bytes)
            replaceFile(partial, target)
        } finally {
            Files.deleteIfExists(partial)
        }
    } catch (_: IOException) {
        // A read-only cache must not prevent the catalog from showing the image.
    }
    return bytes
}

internal fun existingVkDownloadFiles(folder: Path): Map<Path, String> =
    Files.newDirectoryStream(folder.toRealPath()).use { files ->
        files.mapNotNull { file ->
            val id = vkSavedDownloadMatch(file)?.groupValues?.get(1)
            if (id != null && downloadAttributes(file) != null) file to id else null
        }.toMap()
    }

internal fun existingVkDownloads(folder: Path): Set<String> = existingVkDownloadFiles(folder).values.toSet()

internal fun prepareVkPlaybackCache(root: Path) {
    Files.createDirectories(root)
    if (!Files.isDirectory(root, NOFOLLOW_LINKS) || root.toRealPath() != root.toRealPath(NOFOLLOW_LINKS)) {
        throw IOException("VK playback cache path is redirected")
    }
}

internal fun clearVkPlaybackCache(root: Path) {
    prepareVkPlaybackCache(root)
    Files.newDirectoryStream(root).use { files ->
        for (file in files) {
            if (VK_CACHE_FILE.matches(file.fileName.toString()) && Files.isRegularFile(file, NOFOLLOW_LINKS)) {
                Files.deleteIfExists(file)
            }
        }
    }
}

private val VK_CACHE_FILE = Regex("(?:-?\\d+_\\d+\\.audio|\\.vk-\\d+\\.part)")

internal suspend fun saveVkDownload(
    track: VkTrack,
    folder: Path,
    cached: Path?,
    stream: String,
): Path = runInterruptible(Dispatchers.IO) {
    val directory = folder.toRealPath()
    val partial = Files.createTempFile(directory, ".toneshelf-vk-", ".part")
    try {
        val cachedExtension = cached?.let(::vkAudioExtension)
        val extension = if (cachedExtension != null) {
            Files.copy(cached, partial, REPLACE_EXISTING)
            cachedExtension
        } else {
            saveVkStream(stream, partial)
            if (vkAudioExtension(partial) != "m4a") throw IOException("Missing VK audio output")
            "m4a"
        }
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        val suffix = " [VK ${track.downloadId}]"
        val prefix = listOf(track.artist, track.title).filter(String::isNotBlank).joinToString(" - ")
            .ifBlank { "Track" }.take(120 - suffix.length).truncateUtf8(230 - suffix.length)
        val name = if (prefix.last().isHighSurrogate()) prefix.dropLast(1) else prefix
        publishDownloadedTrack(partial, "$name$suffix.$extension")
    } finally {
        Files.deleteIfExists(partial)
    }
}

private fun vkAudioExtension(file: Path): String? {
    val header = Files.newInputStream(file).use { it.readNBytes(12) }
    if (header.size < 12) return null
    val first = header[0].toInt() and 0xff
    val second = header[1].toInt() and 0xff
    return when {
        header.decodeToString(4, 8) == "ftyp" -> "m4a"
        header.decodeToString(0, 4) == "fLaC" -> "flac"
        header.decodeToString(0, 4) == "OggS" -> "ogg"
        header.decodeToString(0, 4) == "RIFF" && header.decodeToString(8, 12) == "WAVE" -> "wav"
        header.decodeToString(0, 3) == "ID3" || (first == 0xff && second and 0xe0 == 0xe0 && second and 6 != 0) -> "mp3"
        first == 0xff && second and 0xf6 == 0xf0 -> "aac"
        else -> null
    }
}

private fun saveVkStream(stream: String, destination: Path) {
    // The existing VK playback proxy supplies the media and any HLS segments.
    val command = listOf(
        Loader.load(ffmpeg::class.java), "-nostdin", "-hide_banner", "-loglevel", "error", "-xerror",
        "-protocol_whitelist", "http,https,tcp,tls,crypto", "-rw_timeout", "15000000",
        "-allowed_extensions", "ALL", "-extension_picky", "0",
        // Generate audio timestamps from decoded samples. HLS discontinuities can repeat a timestamp.
        "-i", stream, "-map", "0:a:0", "-af", "asetpts=N/SR/TB", "-c:a", "aac", "-b:a", "256k", "-y", "-f", "ipod",
        destination.toString(),
    )
    val process = ProcessBuilder(command)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()
    try {
        if (!process.waitFor(90, TimeUnit.SECONDS) || process.exitValue() != 0) {
            throw IOException("Could not save VK stream")
        }
    } finally {
        if (process.isAlive) {
            process.destroyForcibly()
            process.waitFor(5, TimeUnit.SECONDS)
        }
    }
}
