package com.lostf1sh.pixelplayeross.data.image

import android.content.Context
import coil.fetch.SourceResult
import com.lostf1sh.pixelplayeross.data.database.OfflineTrackDao
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeRepository
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeSongUri
import com.lostf1sh.pixelplayeross.data.offline.CloudOfflineRepository
import com.lostf1sh.pixelplayeross.utils.AlbumArtUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber

@Singleton
class NavidromeOfflineArtwork @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: NavidromeRepository,
    private val offlineTracks: OfflineTrackDao,
    private val client: OkHttpClient,
) {
    internal suspend fun find(coverId: String): SourceResult? = withContext(Dispatchers.IO) {
        val file = artworkFile(coverId) ?: return@withContext null
        RemoteArtworkCache.cachedResult(file)?.let { return@withContext it }
        val paths = offlineTracks.getNavidromeFilesWithCover("navidrome_cover://$coverId")
        if (paths.isEmpty()) return@withContext null
        saveLocal(coverId, file, paths.map(::File))
        RemoteArtworkCache.cachedResult(file)
    }

    internal suspend fun saveForDownload(sourceUri: String, audioFile: File) {
        val id = NavidromeSongUri.parseId(sourceUri) ?: return
        try {
            val coverId = repository.cachedCoverId(id)?.takeIf(String::isNotBlank) ?: return
            val file = artworkFile(coverId) ?: return
            if (saveLocal(coverId, file, listOf(audioFile))) return
            val url = repository.getCoverArtUrl(coverId) ?: return
            RemoteArtworkCache.download(client, Request.Builder().url(url).build(), file).source.close()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Timber.d(error, "Unable to keep Navidrome artwork offline")
        }
    }

    private fun artworkFile(coverId: String): File? {
        val server = repository.serverUrl ?: return null
        val key = CloudOfflineRepository.downloadId("$server\n${repository.username}\n$coverId")
        return File(context.filesDir, "navidrome_download_artwork").apply { mkdirs() }
            .resolve("$key.img")
    }

    private fun saveLocal(coverId: String, target: File, audioFiles: List<File>): Boolean {
        if (RemoteArtworkCache.isCachedImage(target)) return true
        val existing = listOf(800, 500, 0).asSequence()
            .map { RemoteArtworkCache.cacheFileFor(context.cacheDir, "navidrome_cover://$coverId?size=$it") }
            .filterNotNull()
            .firstOrNull(RemoteArtworkCache::isCachedImage)
        val bytes = existing?.let { runCatching { it.readBytes() }.getOrNull() }
            ?: audioFiles.firstNotNullOfOrNull { audio ->
                if (!audio.isFile) null else AlbumArtUtils.extractEmbeddedAlbumArtBytesInternal(audio.path)
            }
        if (bytes == null || !RemoteArtworkCache.hasImageSignature(bytes)) return false
        val temp = File.createTempFile(target.name, ".tmp", target.parentFile)
        return try {
            temp.writeBytes(bytes)
            temp.renameTo(target) || RemoteArtworkCache.isCachedImage(target)
        } finally {
            temp.delete()
        }
    }
}
