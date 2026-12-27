package pixelplayer.desktop.online

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

internal const val DEFAULT_LIBRARY_REFRESH_SECONDS = 15
internal const val MAX_LIBRARY_REFRESH_SECONDS = 120

internal class CatalogCache<K, V>(private val clock: () -> Long = System::nanoTime) {
    private data class Entry<V>(val data: V, val loadedAt: Long)

    private val requests = Mutex()
    private val entries = LinkedHashMap<K, Entry<V>>(16, .75f, true)

    suspend fun clear() = requests.withLock { synchronized(entries) { entries.clear() } }

    fun peek(key: K): V? = synchronized(entries) { entries[key]?.data }

    suspend fun load(key: K, refreshSeconds: Int, fetch: suspend () -> V): V = requests.withLock {
        val ageLimit = TimeUnit.SECONDS.toNanos(refreshSeconds.toLong())
        val existing = synchronized(entries) { entries[key] }
        if (existing != null && clock() - existing.loadedAt < ageLimit) return@withLock existing.data
        val data = fetch()
        synchronized(entries) {
            entries[key] = Entry(data, clock())
            if (entries.size > 32) entries.remove(entries.keys.first())
        }
        data
    }
}
