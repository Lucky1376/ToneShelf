package org.toneshelf.connect

import org.toneshelf.library.mergePins
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.ECGenParameterSpec
import java.util.Date
import kotlinx.coroutines.*
import org.toneshelf.data.model.Lyrics
import org.toneshelf.data.model.Song
import org.toneshelf.data.repository.MusicRepository
import org.toneshelf.data.stats.*
import org.toneshelf.presentation.viewmodel.PlayerViewModel

internal fun Song.isLinkSource() = !contentUriString.startsWith("toneshelf-cue:") &&
    personalSource(id, null, contentUriString) &&
    navidromeId == null && jellyfinId == null &&
    !id.startsWith("navidrome:") && !id.startsWith("jellyfin:") && !contentUriString.startsWith("navidrome:") &&
    !contentUriString.startsWith("jellyfin:") && path.startsWith('/')

private fun String.knownTag() = takeUnless { it.equals("<unknown>", true) }.orEmpty()
internal fun Song.local() = LocalAudio(id, File(path), title, displayArtist.knownTag(), album.knownTag(), duration)
private fun Lyrics?.lines() = this?.synced?.takeIf { it.isNotEmpty() }?.map { line ->
    Line(line.time.toLong(), line.line, line.words.orEmpty().mapIndexed { i, word ->
        Word(word.time.toLong(), (if(i > 0 && word.startsNewWord) " " else "") + word.word)
    })
} ?: this?.plain.orEmpty().map { Line(-1, it) }

internal fun linkCover(bytes: ByteArray): String {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    val size = maxOf(opts.outWidth, opts.outHeight)
    if (size !in 1..32768 || minOf(opts.outWidth, opts.outHeight) <= 0) return ""
    opts.inSampleSize = 1
    while (size / opts.inSampleSize > 2048) opts.inSampleSize *= 2
    opts.inJustDecodeBounds = false
    val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return ""
    try {
        val side = maxOf(image.width, image.height)
        val out = ByteArrayOutputStream()
        return encodeLinkCover(side) { target, quality ->
            val scaled = Bitmap.createScaledBitmap(image, maxOf(1, image.width * target / side),
                maxOf(1, image.height * target / side), true)
            try {
                out.reset()
                if (scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)) out.toByteArray() else null
            } finally {
                if (scaled !== image) scaled.recycle()
            }
        }
    } finally {
        image.recycle()
    }
}

internal class AndroidLinks(
    private val context: Context,
    private val vm: PlayerViewModel,
    private val music: MusicRepository,
    private val stats: PlaybackStatsRepository,
    private val player: () -> Player?,
) : LinkPlatform {
    override val root = File(context.noBackupFilesDir, "links")
    override val name get() = Build.MODEL
    override val ru get() = context.resources.configuration.locales[0].language == "ru"
    private var lock: WifiManager.MulticastLock? = null
    override fun multicast(enabled: Boolean) {
        if (enabled && lock == null) lock = context.getSystemService(WifiManager::class.java)
            .createMulticastLock("ToneShelf:links").apply { setReferenceCounted(false); acquire() }
        if (!enabled) { lock?.takeIf { it.isHeld }?.release(); lock = null }
    }

    override fun identity(): KeyStore.PrivateKeyEntry {
        val alias = "toneshelf_link_tls_1"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!store.containsAlias(alias)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    // Conscrypt passes the finished TLS transcript digest to AndroidKeyStore.
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .setCertificateNotBefore(Date(0))
                    .setCertificateNotAfter(Date(4102444800000L))
                    .build())
                generateKeyPair()
            }
        }
        return store.getEntry(alias, null) as KeyStore.PrivateKeyEntry
    }

    override fun snapshot(): Sample {
        val state = vm.stablePlayerState.value
        val current = state.currentSong
        val service = current != null && !current.isLinkSource()
        val queue = vm.playerUiState.value.currentPlaybackQueue.asSequence()
            .drop((state.currentMediaItemIndex + 1).coerceAtLeast(0))
            .filter { it.isLinkSource() }.take(50).map { it.title }.toList()
        val live = player()?.takeIf { current != null && it.currentMediaItem?.mediaId == current.id }
        return Sample(current?.takeUnless { service }?.local(),
            live?.currentPosition?.coerceAtLeast(0L) ?: vm.currentPlaybackPosition.value,
            live?.isPlaying ?: state.isPlaying, queue, player()?.volume ?: 1f, service, if (service) emptyList() else state.lyrics.lines())
    }

    override fun localTracks() = vm.allSongsFlow.value.filter { it.isLinkSource() }.map { it.local() }

    override fun historyTracks(): List<LocalAudio> {
        val blocked = context.serviceAudioPaths()
        return vm.allSongsFlow.value.filter { it.isPersonalTrack() && it.isLinkSource() && it.path !in blocked }.map { it.local() }
    }

    override fun command(name: String, value: Long) {
        val ctrl = player() ?: return
        when (name) {
            "pause" -> ctrl.pause()
            "play" -> if (!ctrl.isPlaying) vm.playPause()
            "next" -> vm.nextSong()
            "previous" -> vm.previousSong()
            "seek" -> vm.seekTo(value)
            "volume" -> ctrl.volume = value / 100f
            "advanceAndPlay" -> if (ctrl.hasNextMediaItem()) {
                ctrl.seekToNextMediaItem()
                ctrl.play()
            }
        }
    }

    override fun startHere(track: LocalAudio, position: Long) {
        val song = vm.allSongsFlow.value.firstOrNull { it.id == track.id } ?: Song.emptySong().copy(
            id = track.id, path = track.file.path, title = track.title, artist = track.artist, album = track.album,
            duration = track.duration, contentUriString = Uri.fromFile(track.file).toString())
        vm.playSongAtPosition(song, position)
    }
    override fun feedback(message: String) = vm.sendToast(message)
    override fun deck(): LinkDeck = AndroidDeck(context)
    override suspend fun details(local: LocalAudio, media: Media): Media {
        val song = vm.allSongsFlow.value.firstOrNull { it.id == local.id }
        val lines = runCatching { song?.let { music.getStoredLyrics(it)?.first }.lines() }.getOrDefault(emptyList())
        val cover = runCatching {
            val cached = local.id.toLongOrNull()?.let {
                org.toneshelf.utils.AlbumArtUtils.ensureAlbumArtCachedFile(context, it, local.file.path)
            }?.takeIf { it.length() in 1..8_388_608L }?.readBytes()
            val raw = cached ?: MediaMetadataRetriever().use { it.setDataSource(local.file.path); it.embeddedPicture }
                ?: song?.albumArtUriString?.let { uri ->
                    val art = Uri.parse(uri)
                    if (art.scheme !in setOf("content", "file")) null
                    else context.contentResolver.openInputStream(art)?.use { source ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(16384)
                        while (out.size() <= 8 * 1024 * 1024) {
                            val count = source.read(buffer)
                            if (count < 0) return@use out.toByteArray()
                            out.write(buffer,0,count)
                        }
                        null
                    }
                } ?: return@runCatching ""
            linkCover(raw)
        }.getOrDefault("")
        return media.copy(cover = cover, lines = lines)
    }

    override fun homePins() = vm.shelfOptions.value.pins
    override fun mergePins(entries: List<org.toneshelf.library.HomePin>) {
        vm.updateShelf { it.copy(pins = it.pins.mergePins(entries)) }
    }
    override suspend fun history(): List<LocalListen> {
        val songs = vm.allSongsFlow.value.associateBy { it.id }
        return stats.localJournalEvents().mapNotNull { event ->
            val song = songs[event.songId] ?: return@mapNotNull null
            LocalListen(event.songId, event.startTimestamp ?: event.timestamp - event.durationMs, event.durationMs,
                qualified(event.durationMs, song.duration), event.skipped == true)
        }
    }
    override fun updated() = stats.requestRefresh()
    private val resolver get() = context.contentResolver
    private fun rootOf(tree: Uri) = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    override fun checkFolder(folder: String, size: Long): Boolean = runCatching {
        val tree = Uri.parse(folder)
        tree.authority == "com.android.externalstorage.documents" && DocumentsContract.isTreeUri(tree) &&
            resolver.persistedUriPermissions.any { it.uri == tree && it.isWritePermission } &&
            resolver.query(rootOf(tree), arrayOf(Document.COLUMN_FLAGS), null, null, null)?.use {
                it.moveToFirst() && it.getInt(0) and Document.FLAG_DIR_SUPPORTS_CREATE != 0
            } == true
    }.getOrDefault(false)

    private fun files(tree: Uri, parent: Uri): Map<String, Uri> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(parent))
        return buildMap {
            resolver.query(children, arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { c ->
                while (c.moveToNext()) put(c.getString(0), DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(1)))
            }
        }
    }

    override fun existingSize(folder: String, device: String, song: Media): Long? = runCatching {
        val tree = Uri.parse(folder)
        val child = files(tree, rootOf(tree))[device] ?: return null
        val match = files(tree, child).entries.firstOrNull { it.key.equals(song.filename, ignoreCase = true) } ?: return null
        runCatching {
            resolver.query(match.value, arrayOf(Document.COLUMN_SIZE), null, null, null)?.use {
                if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
            }
        }.getOrNull() ?: -1L
    }.getOrNull()

    override suspend fun save(folder: String, device: String, song: Media, write: suspend (OutputStream) -> Unit): LocalAudio? {
        val tree = Uri.parse(folder)
        val root = rootOf(tree)
        val child = files(tree, root)[device] ?: requireNotNull(DocumentsContract.createDocument(resolver, root, Document.MIME_TYPE_DIR, device))
        val existing = files(tree, child)
        val base = song.filename.substringBeforeLast('.')
        var name = song.filename
        var i = 1
        while (name in existing) name = "$base (" + ++i + ")." + song.ext
        val tmp = requireNotNull(DocumentsContract.createDocument(resolver, child, "application/octet-stream", newToken() + ".part"))
        val result = try {
            requireNotNull(resolver.openOutputStream(tmp, "w")).buffered().use { write(it) }
            requireNotNull(DocumentsContract.renameDocument(resolver, tmp, name))
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, tmp) }
            throw e
        }
        val path = externalFile(result) ?: return null
        MediaScannerConnection.scanFile(context, arrayOf(path), null) { _, _ -> vm.syncManager.incrementalSync() }
        return LocalAudio("external:" + path.digest(), File(path), song.title, song.artist, song.album, song.duration)
    }
}

private class AndroidDeck(context: Context) : LinkDeck {
    private val player = ExoPlayer.Builder(context).build()
    override fun open(url: String, ms: Long, play: Boolean, duration: Long) {
        player.setMediaItem(MediaItem.fromUri(url), ms)
        player.prepare()
        player.playWhenReady = play
    }
    override fun sample() = DeckTime(player.currentPosition.coerceAtLeast(0), player.playWhenReady,
        player.playbackState == Player.STATE_BUFFERING, player.playbackState == Player.STATE_ENDED, player.playerError != null)
    override fun seek(ms: Long) = player.seekTo(ms)
    override fun play(on: Boolean) { player.playWhenReady = on }
    override fun volume(value: Float) { player.volume = value }
    override fun rate(value: Float) = player.setPlaybackSpeed(value)
    override fun stop() { player.stop(); player.clearMediaItems() }
    override fun close() = player.release()
}
