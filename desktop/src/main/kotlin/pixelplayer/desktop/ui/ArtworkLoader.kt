package pixelplayer.desktop.ui

import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.util.HexFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import pixelplayer.desktop.online.ArtistImage

internal class ArtworkLoader(
    private val decode: (ByteArray, ArtworkKey) -> CoverData? = { bytes, key -> decodeCover(bytes, key.size, key.quality) },
) {
    private val thumbnails = CoverCache(16 * MiB, 1024)
    private val cards = CoverCache(16 * MiB, 256)
    private val heroes = CoverCache(18 * MiB, 8)
    private val slots = Semaphore(2)
    private val onlineSlots = Semaphore(2)
    private val prefetchSlot = Semaphore(1)
    private val locks = mutableMapOf<ArtworkKey, Gate>()
    private val decoders = mutableMapOf<ArtworkKey, Gate>()
    private val shared = LinkedHashMap<ArtworkKey, WeakReference<CoverData>>(32, .75f, true)

    fun cached(key: ArtworkKey): Map.Entry<ArtworkKey, CoverData?>? = cache(key.size).find(key)

    fun preview(key: ArtworkKey): CoverData? {
        cached(key)?.let { return it.value }
        return when (key.size) {
            ArtworkSize.HERO -> cached(key.copy(size = ArtworkSize.CARD))?.value ?: cached(key.copy(size = ArtworkSize.THUMBNAIL))?.value
            ArtworkSize.CARD -> cached(key.copy(size = ArtworkSize.THUMBNAIL))?.value
            ArtworkSize.THUMBNAIL -> cached(key.copy(size = ArtworkSize.CARD))?.value
        }
    }

    suspend fun load(key: ArtworkKey, prefetch: Boolean = false, online: Boolean = false, read: suspend () -> ByteArray?): CoverData? =
        loadWithCredit(key, prefetch, online) { read()?.let { ArtistImage(it) } }

    suspend fun loadWithCredit(
        key: ArtworkKey, prefetch: Boolean, online: Boolean = false, read: suspend () -> ArtistImage?,
    ): CoverData? {
        cached(key)?.let { return it.value }
        val permit = if (online) onlineSlots else slots
        return if (prefetch) prefetchSlot.withPermit { resolve(key, permit, read) } else resolve(key, permit, read)
    }

    private suspend fun resolve(key: ArtworkKey, permit: Semaphore, read: suspend () -> ArtistImage?): CoverData? {
        return withGate(locks, key) {
            cached(key)?.let { return@withGate it.value }
            permit.withPermit {
                val content = read()
                // Keep a completed raster even when the requesting row has scrolled out of view.
                withContext(Dispatchers.IO + NonCancellable) {
                    val cover = content?.let { source ->
                        decodeShared(source.bytes, key)?.let { image ->
                            source.credit?.let { image.copy(credit = it) } ?: image
                        }
                    }
                    // Network errors and missing offline VK covers can resolve on the next visit.
                    val retryable = key.path.startsWith("https://") || key.path.startsWith("vk-cover:") || " [VK " in key.path
                    if (cover != null || !retryable) cache(key.size).put(key, cover)
                    cover
                }
            }
        }
    }

    private suspend fun <T> withGate(
        gates: MutableMap<ArtworkKey, Gate>, key: ArtworkKey, work: suspend () -> T,
    ): T {
        val gate = synchronized(gates) { gates.getOrPut(key, ::Gate).also { it.users++ } }
        try {
            return gate.lock.withLock { work() }
        } finally {
            synchronized(gates) { if (--gate.users == 0) gates.remove(key) }
        }
    }

    private suspend fun decodeShared(bytes: ByteArray, key: ArtworkKey): CoverData? {
        val digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
        val fingerprint = ArtworkKey(digest, 0, null, key.size, key.quality)
        // Different tracks in an album may request the same large cover concurrently.
        return withGate(decoders, fingerprint) {
            synchronized(shared) { shared[fingerprint]?.get() } ?: decode(bytes, key)?.also { image ->
                synchronized(shared) {
                    shared[fingerprint] = WeakReference(image)
                    while (shared.size > 1024) shared.remove(shared.keys.first())
                }
            }
        }
    }

    private fun cache(size: ArtworkSize): CoverCache = when (size) {
        ArtworkSize.THUMBNAIL -> thumbnails
        ArtworkSize.CARD -> cards
        ArtworkSize.HERO -> heroes
    }

    private class Gate(val lock: Mutex = Mutex(), var users: Int = 0)
    private companion object { const val MiB = 1024L * 1024 }
}
