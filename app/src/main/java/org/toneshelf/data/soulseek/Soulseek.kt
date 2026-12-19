package org.toneshelf.data.soulseek

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Files
import javax.inject.Inject
import javax.inject.Singleton

internal class SoulseekAccount(val username: String = "", val password: String = "")

@Suppress("DEPRECATION")
@Singleton
class Soulseek @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadFolders: org.toneshelf.data.offline.OnlineDownloadFolders,
) {
    private val client = SoulseekClient()
    private val preferences by lazy {
        EncryptedSharedPreferences.create(
            context, "toneshelf_soulseek",
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    internal suspend fun account(): SoulseekAccount = withContext(Dispatchers.IO) {
        SoulseekAccount(
            preferences.getString("username", "").orEmpty(),
            preferences.getString("password", "").orEmpty(),
        )
    }

    internal suspend fun save(account: SoulseekAccount) = withContext(Dispatchers.IO) {
        val user = account.username.trim()
        require(user.isEmpty() == account.password.isEmpty())
        if (user.isNotEmpty()) client.login(user, account.password)
        check(preferences.edit().putString("username", user).putString("password", account.password).commit())
    }

    internal suspend fun search(query: String): List<SoulseekMatch> {
        val account = account()
        require(account.username.isNotBlank())
        return client.search(account.username, account.password, query.trim().take(200))
    }

    internal suspend fun download(match: SoulseekMatch, progress: (Long?) -> Unit) = withContext(Dispatchers.IO) {
        val account = account()
        require(account.username.isNotBlank())
        downloadFolders.requireWritableFolder(org.toneshelf.data.offline.OnlineDownloadSource.SOULSEEK)
        val folder = Files.createTempDirectory(context.cacheDir.toPath(), "soulseek-")
        var saved: java.nio.file.Path? = null
        try {
            val file = client.download(account.username, account.password, match, folder, progress)
            saved = file
            val filename = file.fileName.toString()
            val extension = filename.substringAfterLast('.').lowercase()
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                ?.takeIf { it.startsWith("audio/") } ?: "audio/x-$extension"
            val exported = downloadFolders.writeIfSelected(
                org.toneshelf.data.offline.OnlineDownloadSource.SOULSEEK, filename, mime
            ) { out ->
                Files.newInputStream(file).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        out.write(buffer, 0, count)
                    }
                }
            }
            if (exported != null) return@withContext

            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, filename)
                put(MediaStore.Audio.Media.MIME_TYPE, mime)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/ToneShelf/Soulseek")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val destination = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val item = resolver.insert(destination, values) ?: throw IOException("Cannot create download")
            try {
                (resolver.openOutputStream(item) ?: throw IOException("Cannot write download")).use { out ->
                    Files.newInputStream(file).use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            out.write(buffer, 0, count)
                        }
                    }
                }
                check(resolver.update(item, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null) == 1)
            } catch (error: Exception) {
                resolver.delete(item, null, null)
                throw error
            }
        } finally {
            saved?.let { Files.deleteIfExists(it) }
            Files.deleteIfExists(folder)
        }
    }
}
