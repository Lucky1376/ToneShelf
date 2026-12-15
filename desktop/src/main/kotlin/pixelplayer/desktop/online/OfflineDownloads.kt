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
    val retryable: Boolean = false,
)

data class OfflineCatalogDownload(val keys: Set<String>, val ready: Int)

@Serializable
internal data class SavedServerPlaylist(val id: String, val name: String, val keys: List<String>)

@Serializable
internal data class DownloadRequest(
    val key: String, val account: String, val title: String, val artist: String, val failure: String? = null,
    val catalogOnly: Boolean? = null,
    val standalone: Boolean? = null,
    val playlistIds: Set<String>? = null,
)

@Serializable
internal data class OfflineTrackMetadata(val title: String, val artist: String, val roots: Set<String> = emptySet()) {
    fun applyTo(track: Track, key: String): Track = track.copy(
        title = if (track.title == key && title.isNotBlank()) title else track.title,
        artist = track.artist.ifBlank { artist },
    )
}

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
    val metadata: Map<String, OfflineTrackMetadata> = emptyMap(),
    val standaloneFiles: Map<String, StandaloneDownloadRecord> = emptyMap(),
) {
    fun enqueue(requests: List<DownloadRequest>, playlist: SavedServerPlaylist? = null): OfflineDownloads {
        val queued = queue.associateByTo(linkedMapOf(), DownloadRequest::key)
        for (request in requests) {
            val previous = queued[request.key]
            val standalone = (previous != null && isStandalone(previous)) || (playlist == null && request.catalogOnly != true)
            val owners = previous?.let(::playlistOwners).orEmpty() + listOfNotNull(playlist?.id)
            if (previous?.failure != null) queued.remove(request.key)
            queued[request.key] = request.copy(catalogOnly = !standalone && owners.isEmpty(), standalone = standalone, playlistIds = owners)
        }
        return copy(
            queue = queued.values.toList(),
            playlists = if (playlist == null) playlists else playlists.filterNot { it.id == playlist.id } + playlist,
        )
    }

    fun playlistOwners(request: DownloadRequest): Set<String> = request.playlistIds ?: playlists
        .filter { request.catalogOnly != true && request.key in it.keys }.mapTo(linkedSetOf(), SavedServerPlaylist::id)

    fun isStandalone(request: DownloadRequest): Boolean = request.standalone
        ?: (request.catalogOnly != true && (request.key in singles || playlistOwners(request).isEmpty()))

    fun removeStandaloneRequest(key: String): OfflineDownloads = copy(
        queue = queue.mapNotNull { request ->
            if (request.key != key || !isStandalone(request)) return@mapNotNull request
            val owners = playlistOwners(request)
            if (owners.isEmpty() && key !in catalogDownloads[request.account].orEmpty()) null
            else request.copy(playlistIds = owners, standalone = false, catalogOnly = owners.isEmpty())
        },
    )

    fun removePlaylistRequests(id: String, keys: Set<String>? = null): OfflineDownloads = copy(
        queue = queue.mapNotNull { request ->
            val owners = playlistOwners(request)
            if (id !in owners || keys != null && request.key !in keys) return@mapNotNull request
            val remaining = owners - id
            val independent = isStandalone(request)
            if (remaining.isEmpty() && !independent && request.key !in catalogDownloads[request.account].orEmpty()) null
            else request.copy(playlistIds = remaining, standalone = independent, catalogOnly = remaining.isEmpty() && !independent)
        },
    )

    fun removeBatchKeys(keys: Set<String>): OfflineDownloads = copy(
        catalogDownloads = catalogDownloads.mapValues { (_, batch) -> batch - keys }.filterValues { it.isNotEmpty() },
    )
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
