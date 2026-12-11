package pixelplayer.desktop.online

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import pixelplayer.desktop.library.Track

data class OfflineFile(val track: Track, val bytes: Long, val modifiedAt: Long)

data class OfflinePlaylist(val id: String, val name: String, val tracks: List<Track>, val keys: List<String>) {
    val total: Int get() = keys.size
}

data class OfflineTransfer(
    val key: String, val title: String, val artist: String, val active: Boolean, val waiting: Boolean,
    val received: Long, val total: Long, val failure: String?,
)

data class OfflineCatalogDownload(val keys: Set<String>, val ready: Int)

@Serializable
internal data class SavedServerPlaylist(val id: String, val name: String, val keys: List<String>)

@Serializable
internal data class DownloadRequest(
    val key: String, val account: String, val title: String, val artist: String, val failure: String? = null,
    val catalogOnly: Boolean? = null,
)

@Serializable
internal data class OfflineDownloads(
    val queue: List<DownloadRequest> = emptyList(),
    val playlists: List<SavedServerPlaylist> = emptyList(),
    val singles: Set<String> = emptySet(),
    val folder: String? = null,
    val pastFolders: Set<String> = emptySet(),
    val autoDownloadFavorites: Boolean = false,
    val autoDownloadPlaylists: Set<String> = emptySet(),
    val catalogDownloads: Map<String, Set<String>> = emptyMap(),
) {
    fun enqueue(requests: List<DownloadRequest>, playlist: SavedServerPlaylist? = null): OfflineDownloads {
        val keys = requests.mapTo(hashSetOf(), DownloadRequest::key)
        val queued = queue.associateByTo(linkedMapOf(), DownloadRequest::key)
        for (request in requests) {
            val previous = queued[request.key]
            val catalogOnly = request.catalogOnly == true && (previous == null || isCatalogOnly(previous))
            if (previous?.failure != null) queued.remove(request.key)
            queued[request.key] = (previous?.takeIf { it.failure == null } ?: request).copy(catalogOnly = catalogOnly)
        }
        return copy(
            queue = queued.values.toList(),
            playlists = if (playlist == null) playlists else playlists.filterNot { it.id == playlist.id } + playlist,
            singles = if (playlist == null) singles + keys else singles,
        )
    }

    fun isCatalogOnly(request: DownloadRequest): Boolean = request.catalogOnly
        ?: (request.key in catalogDownloads[request.account].orEmpty() && playlists.none { request.key in it.keys })
}

internal class OfflineDownloadsStore(private val path: Path) {
    private val json = Json { ignoreUnknownKeys = true }

    fun read(): OfflineDownloads =
        if (Files.isRegularFile(path)) json.decodeFromString(Files.readString(path)) else OfflineDownloads()

    fun write(value: OfflineDownloads) {
        Files.createDirectories(path.parent)
        val temp = Files.createTempFile(path.parent, "offline-", ".tmp")
        try {
            Files.writeString(temp, json.encodeToString(value))
            replaceFile(temp, path)
        } finally {
            Files.deleteIfExists(temp)
        }
    }
}
