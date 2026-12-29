package org.toneshelf.data

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class CatalogCacheTest {
    @Test
    fun reopeningUsesTheIntervalAndManualRefreshReplacesThePage() = runTest {
        var time = 0L
        var requests = 0
        val cache = CatalogCache<String, Int> { time }
        suspend fun load(seconds: Int = 15, key: String = "user/library") = cache.load(key, seconds) { ++requests }

        assertThat(load()).isEqualTo(1)
        time = 14_999_999_999
        assertThat(load()).isEqualTo(1)
        assertThat(load(key = "other/library")).isEqualTo(2)
        time++
        assertThat(load()).isEqualTo(3)
        assertThat(load(0)).isEqualTo(4)
        assertThat(load(0)).isEqualTo(5)
        assertThat(load()).isEqualTo(5)
        assertThat(cache.peek("user/library")).isEqualTo(5)
        cache.clear()
        assertThat(cache.peek("user/library")).isNull()
        assertThat(load()).isEqualTo(6)
    }

    @Test
    fun independentArtistLoadsCanFinishBeforeASlowerOneAndReuseTheSameKey() = runTest {
        val cache = CatalogCache<String, Int>()
        val first = async { cache.load("first", 15) { delay(1000); 1 } }
        val again = async { cache.load("first", 15) { 2 } }
        val second = async { cache.load("second", 15) { 3 } }
        assertThat(second.await()).isEqualTo(3)
        assertThat(first.isCompleted).isFalse()
        assertThat(again.await()).isEqualTo(first.await())
    }

    @Test
    fun failedLoadsAndLoadsInvalidatedDuringFetchAreNotSaved() = runTest {
        val cache = CatalogCache<Int, String>()
        val failed = runCatching { cache.load(1, 15) { error("offline") } }
        assertThat(failed.isFailure).isTrue()
        cache.load(1, 15) { cache.clear(); "old" }
        assertThat(cache.load(1, 15) { "new" }).isEqualTo("new")
    }
}
