package org.toneshelf.data.offline

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton
import org.toneshelf.data.stats.noteServiceDownload

enum class OnlineDownloadSource(val label: String) {
    JIOSAAVN("JioSaavn"),
    SOULSEEK("Soulseek"),
    VK("VK");

    val defaultPath get() = "Music/ToneShelf/$label"
}

internal class OnlineDownloadFolderAccessException(val folder: Uri, cause: Throwable? = null) :
    IOException("Download folder is no longer writable", cause)

@Singleton
class OnlineDownloadFolders @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: DataStore<Preferences>,
) {
    private val resolver get() = context.contentResolver
    private fun nameKey(source: OnlineDownloadSource) = stringPreferencesKey("online_download_${source.name}_name")

    fun folder(source: OnlineDownloadSource) = store.data.map { preferences ->
        val uri = preferences[uriKey(source)] ?: return@map null
        CloudExportFolder(Uri.parse(uri), preferences[nameKey(source)].orEmpty())
    }

    suspend fun select(source: OnlineDownloadSource, tree: Uri) = withContext(Dispatchers.IO) {
        require(DocumentsContract.isTreeUri(tree))
        resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val name = writableFolderName(tree) ?: throw IOException("Folder does not allow creating files")
        store.edit {
            it[uriKey(source)] = tree.toString()
            it[nameKey(source)] = name
        }
    }

    suspend fun clear(source: OnlineDownloadSource) {
        store.edit {
            it.remove(uriKey(source))
            it.remove(nameKey(source))
        }
    }

    internal suspend fun requireWritableFolder(source: OnlineDownloadSource): Uri? = withContext(Dispatchers.IO) {
        val tree = folder(source).first()?.uri ?: return@withContext null
        if (resolver.persistedUriPermissions.none { it.uri == tree && it.isWritePermission }) {
            throw OnlineDownloadFolderAccessException(tree)
        }
        try {
            if (writableFolderName(tree) == null) throw OnlineDownloadFolderAccessException(tree)
        } catch (error: SecurityException) {
            throw OnlineDownloadFolderAccessException(tree, error)
        } catch (error: FileNotFoundException) {
            throw OnlineDownloadFolderAccessException(tree, error)
        }
        tree
    }

    suspend fun writeIfSelected(
        source: OnlineDownloadSource,
        filename: String,
        mime: String,
        write: suspend (OutputStream) -> Unit,
    ): Uri? = withContext(Dispatchers.IO) {
        val tree = requireWritableFolder(source) ?: return@withContext null
        val document = try {
            DocumentsContract.createDocument(resolver, documentRoot(tree), mime, filename)
                ?: throw OnlineDownloadFolderAccessException(tree)
        } catch (error: SecurityException) {
            throw OnlineDownloadFolderAccessException(tree, error)
        } catch (error: FileNotFoundException) {
            throw OnlineDownloadFolderAccessException(tree, error)
        }
        var complete = false
        try {
            val output = try {
                resolver.openOutputStream(document, "wt") ?: throw OnlineDownloadFolderAccessException(tree)
            } catch (error: SecurityException) {
                throw OnlineDownloadFolderAccessException(tree, error)
            } catch (error: FileNotFoundException) {
                throw OnlineDownloadFolderAccessException(tree, error)
            }
            output.buffered().use { write(it) }
            complete = true
            if (source != OnlineDownloadSource.SOULSEEK) context.noteServiceDownload(document)
            document
        } finally {
            if (!complete) runCatching { DocumentsContract.deleteDocument(resolver, document) }
        }
    }

    private fun writableFolderName(tree: Uri): String? = resolver.query(
        documentRoot(tree),
        arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_FLAGS),
        null, null, null,
    )?.use { cursor ->
        if (cursor.moveToFirst() && cursor.getInt(1) and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE != 0) {
            cursor.getString(0)
        } else null
    }

    internal companion object {
        private fun uriKey(source: OnlineDownloadSource) = stringPreferencesKey("online_download_${source.name}_uri")

        fun isSelected(preferences: Preferences, tree: Uri): Boolean =
            OnlineDownloadSource.entries.any { source -> preferences[uriKey(source)] == tree.toString() }
    }

    private fun documentRoot(tree: Uri): Uri =
        DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
}
