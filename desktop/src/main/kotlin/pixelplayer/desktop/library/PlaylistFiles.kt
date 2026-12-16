package pixelplayer.desktop.library

import pixelplayer.desktop.i18n.tr

import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.Locale
import kotlin.io.path.extension

private const val MAX_PLAYLIST_BYTES = 5 * 1024 * 1024
private val driveRelativePath = Regex("""^[A-Za-z]:[^\\/]""")

internal fun playlistEntries(file: Path): List<String> {
    require(file.extension.lowercase(Locale.ROOT) in setOf("m3u", "m3u8")) { tr("Выбери плейлист M3U или M3U8.") }
    val bytes = Files.newInputStream(file).use { it.readNBytes(MAX_PLAYLIST_BYTES + 1) }
    require(bytes.size <= MAX_PLAYLIST_BYTES) { tr("Размер плейлиста превышает 5 МБ.") }
    return bytes.decodeText().lineSequence().map(String::trim).filter { it.isNotEmpty() && !it.startsWith('#') }.toList()
}

internal fun resolvePlaylistEntry(directory: Path, entry: String): Path? {
    val isFileUri = entry.startsWith("file:", ignoreCase = true)
    if (entry.startsWith("""\\""") || entry.startsWith("//") || driveRelativePath.containsMatchIn(entry)) return null
    return runCatching {
        val path = if (isFileUri) {
            val uri = URI(entry)
            if (uri.rawAuthority != null) return null
            Path.of(uri)
        } else {
            if ("://" in entry) return null
            Path.of(entry)
        }
        val resolved = directory.resolve(path).normalize()
        if (resolved.toUri().rawAuthority != null) return null
        if (!Files.isRegularFile(resolved) || resolved.extension.lowercase(Locale.ROOT) !in audioExtensions) return null
        resolved.toRealPath()
    }.getOrNull()
}

internal fun writePlaylistFile(file: Path, tracks: List<Track>): Int {
    val target = file.toAbsolutePath().normalize()
    val parent = target.parent
    val temp = Files.createTempFile(parent, ".pixelplayer-", ".m3u8")
    var written = 0
    try {
        Files.newBufferedWriter(temp, Charsets.UTF_8).use { writer ->
            writer.appendLine("#EXTM3U")
            for (track in tracks) {
                val path = runCatching { Path.of(track.path) }.getOrNull()?.takeIf(Path::isAbsolute) ?: continue
                val display = listOf(track.artist, track.title).filter(String::isNotBlank).joinToString(" – ")
                    .replace('\n', ' ').replace('\r', ' ')
                val entry = runCatching { parent.relativize(path).toString() }.getOrElse { path.toString() }
                    .let { if (it.startsWith('#')) ".${path.fileSystem.separator}$it" else it }
                if ('\n' in entry || '\r' in entry) continue
                writer.appendLine("#EXTINF:${track.durationMs / 1_000L},$display")
                writer.appendLine(entry)
                written++
            }
        }
        Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING)
    } finally {
        Files.deleteIfExists(temp)
    }
    return written
}
