// Adapted from PixelPlayer d1ad9cc9 (GPL-3.0).
package org.toneshelf.data.cue

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import org.toneshelf.data.database.CueCandidate
import org.toneshelf.data.database.CueTrackSource
import org.toneshelf.data.database.SongEntity
import org.toneshelf.utils.LocalArtworkUri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import timber.log.Timber

internal data class CueEntry(
    val source: CueTrackSource,
    val sheet: CueSheet,
    val entry: CueTrack,
    val region: CueRegion,
) {
    fun song(image: SongEntity, favorite: Boolean): SongEntity = image.copy(
        id = source.trackId, filePath = region.key,
        contentUriString = "toneshelf-cue://track/" + image.id + "/" + region.startMs + "/" + region.endMs,
        albumArtUriString = LocalArtworkUri.buildSongUri(image.id),
        title = entry.title ?: "Track " + entry.number.toString().padStart(2, '0'),
        artistName = entry.performer ?: sheet.performer ?: image.artistName,
        albumName = sheet.title ?: image.albumName, albumArtist = sheet.performer ?: image.albumArtist,
        duration = region.duration, trackNumber = entry.number, discNumber = sheet.discNumber ?: image.discNumber,
        genre = sheet.genre ?: image.genre, year = sheet.year ?: image.year, lyrics = null, isFavorite = favorite,
        artistsJson = null, mbRecordingId = null, mbArtistId = null, mbReleaseId = null,
        titleUserEdited = false, artistUserEdited = false, albumUserEdited = false
    )
}

internal class CueLibraryScanner(private val context: Context) {
    private val resolver: ContentResolver = context.contentResolver

    fun scan(folders: Set<String>, images: Collection<CueCandidate>): List<CueEntry> {
        val trees = folders.mapNotNull { folder ->
            runCatching {
                val tree = Uri.parse(folder)
                tree to DocumentsContract.getTreeDocumentId(tree)
            }.getOrNull()
        }
        if (trees.isEmpty()) return emptyList()
        val roots = storageRoots()
        val result = mutableListOf<CueEntry>()
        val claimed = mutableSetOf<Long>()
        for ((dir, files) in images.groupBy { File(it.path).parent.orEmpty() }) {
            val folder = documentIdForFolder(dir, roots) ?: continue
            val tree = trees.filter { isUnderTree(folder, it.second) }.maxByOrNull { it.second.length }?.first ?: continue
            val docs = try {
                listCueDocuments(tree, folder)
            } catch (e: Exception) {
                Timber.w(e, "Could not read the selected CUE directory")
                continue
            }
            if (docs.isEmpty()) continue
            val candidates = files.associateBy { it.path }
            for (doc in docs.sortedBy { it.displayName }) {
                val sheet = try {
                    readCueBytes(doc.uri)?.let(CueParser::parse)
                } catch (e: Exception) {
                    Timber.w(e, "Could not open a CUE sheet")
                    null
                } ?: continue
                for (file in sheet.files) {
                    val path = resolveCueSibling(file.fileName, candidates.keys.toList()) ?: continue
                    val image = candidates.getValue(path)
                    if (!file.validFor(image.duration) || !claimed.add(image.id)) continue
                    for (entry in file.tracks) {
                        val id = cueTrackId(path + "|" + entry.number)
                        result += CueEntry(CueTrackSource(id, image.id), sheet, entry,
                            CueRegion(path, entry.startMs, entry.endMs ?: image.duration))
                    }
                }
            }
        }
        return result
    }

    private data class CueDocument(val uri: Uri, val displayName: String)

    private fun listCueDocuments(treeUri: Uri, folderDocId: String): List<CueDocument> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderDocId)
        val docs = ArrayList<CueDocument>()
        resolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            ),
            null,
            null,
            null,
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val mime = cursor.getString(mimeIndex)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                val name = cursor.getString(nameIndex)?.takeIf { it.isNotBlank() } ?: continue
                if (!name.endsWith(".cue", ignoreCase = true)) continue
                val docId = cursor.getString(idIndex) ?: continue
                docs += CueDocument(
                    uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
                    displayName = name,
                )
            }
        }
        return docs
    }

    /** Reads at most [MAX_CUE_BYTES]; a file larger than that is not a CUE sheet. */
    private fun readCueBytes(uri: Uri): ByteArray? {
        val stream = resolver.openInputStream(uri) ?: throw IOException("Unable to open $uri")
        return stream.use { input -> readLimited(input, MAX_CUE_BYTES) }
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    /**
     * Maps an absolute shared-storage folder path to the document ID the external storage
     * provider uses, like `primary:Music/Album`, so only folders that hold audio files are listed.
     */
    private fun documentIdForFolder(folderPath: String, roots: List<Pair<String, String>>): String? {
        for ((rootPath, volumeName) in roots) {
            val prefix = rootPath.trimEnd('/') + "/"
            if (folderPath == rootPath || folderPath.startsWith(prefix)) {
                val relative = folderPath.removePrefix(rootPath).trimStart('/')
                return if (relative.isEmpty()) "$volumeName:" else "$volumeName:$relative"
            }
        }
        return null
    }

    private fun isUnderTree(folderDocId: String, treeRootDocId: String): Boolean {
        if (treeRootDocId.endsWith(":")) return folderDocId.startsWith(treeRootDocId)
        return folderDocId == treeRootDocId || folderDocId.startsWith("$treeRootDocId/")
    }

    /** (absolute path, document volume name) of the shared storage roots, primary first. */
    private fun storageRoots(): List<Pair<String, String>> {
        val roots = ArrayList<Pair<String, String>>()
        val primary = Environment.getExternalStorageDirectory().absolutePath
        roots += primary to "primary"
        context.getExternalFilesDirs(null).forEach { dir ->
            val path = dir?.absolutePath ?: return@forEach
            val marker = "/Android/data/"
            val index = path.indexOf(marker)
            if (index <= 0) return@forEach
            val root = path.substring(0, index)
            val volume = File(root).name
            if (roots.none { it.first == root }) roots += root to volume
        }
        return roots
    }

}

internal const val CUE_SONG_ID_BASE = 1L shl 60
internal const val CUE_SONG_ID_SPAN = 1L shl 59

/** Whether [songId] is a track of a CUE sheet, whose file is known to MediaStore under another id. */
internal fun isCueSongId(songId: Long): Boolean = songId in CUE_SONG_ID_BASE until CUE_SONG_ID_BASE + CUE_SONG_ID_SPAN

/** Stable id of one CUE track, derived from the sheet path, image name and track number. */
fun cueTrackId(key: String): Long {
    val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
    var value = 0L
    for (index in 0 until 8) {
        value = (value shl 8) or (digest[index].toLong() and 0xFF)
    }
    return CUE_SONG_ID_BASE + (value and (CUE_SONG_ID_SPAN - 1))
}
