package pixelplayer.desktop.online

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

@Serializable
internal data class ServerTrackMetadata(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val durationMs: Long,
    val disc: Int,
    val number: Int,
    val format: String,
    val coverId: String?,
    val size: Long? = null,
    val modifiedAt: String? = null,
)

@Serializable
internal data class RemotePlaylist(val id: String, val name: String, val trackIds: List<String>)

@Serializable
internal data class ServerCatalog(
    val namespace: String,
    val tracks: List<ServerTrackMetadata>,
    val playlists: List<RemotePlaylist>,
)

internal class ServerCatalogStore(private val path: Path) {
    private val json = Json { ignoreUnknownKeys = true }

    fun read(namespace: String): ServerCatalog? = try {
        json.decodeFromString<ServerCatalog>(Files.readString(path)).takeIf { it.namespace == namespace }
    } catch (_: IOException) {
        null
    } catch (_: SerializationException) {
        null
    }

    fun write(catalog: ServerCatalog) {
        Files.createDirectories(path.parent)
        val temporary = Files.createTempFile(path.parent, "server-catalog-", ".tmp")
        try {
            Files.writeString(temporary, json.encodeToString(catalog))
            replaceFile(temporary, path)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    fun clear() { Files.deleteIfExists(path) }
}
