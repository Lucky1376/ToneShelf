package org.toneshelf.data

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

internal const val MAX_REFRESH_SECONDS = 120
internal const val REFRESH_STEP_SECONDS = 5

internal class LibraryRefresh(context: Context, private val service: String) {
    private val preferences = context.getSharedPreferences("music_library_refresh", Context.MODE_PRIVATE)
    var seconds: Int
        get() = preferences.getInt(service, 15).coerceIn(0, MAX_REFRESH_SECONDS)
        set(value) { preferences.edit().putInt(service, value.coerceIn(0, MAX_REFRESH_SECONDS)).apply() }
}

// Only successful page loads are reusable. A logout or edit also invalidates in-flight writes.
internal class CatalogCache<K, V>(private val clock: () -> Long = System::nanoTime) {
    private data class Entry<V>(val data: V, val loadedAt: Long)
    private class Slot<V> {
        val requests = Mutex()
        @Volatile var entry: Entry<V>? = null
    }
    private val pages = LinkedHashMap<K, Slot<V>>(16, 0.75f, true)

    fun peek(key: K): V? = synchronized(pages) { pages[key]?.entry?.data }

    fun clear() = synchronized(pages) { pages.clear() }

    suspend fun load(key: K, seconds: Int, fetch: suspend () -> V): V {
        // Distinct artists in the picker can load in parallel. Share a request for the same key.
        val slot = synchronized(pages) {
            pages.getOrPut(key) { Slot() }.also {
                if (pages.size > 16) pages.remove(pages.keys.first())
            }
        }
        return slot.requests.withLock {
            val entry = slot.entry
            if (entry != null && clock() - entry.loadedAt < TimeUnit.SECONDS.toNanos(seconds.toLong())) {
                return@withLock entry.data
            }
            fetch().also { slot.entry = Entry(it, clock()) }
        }
    }
}
