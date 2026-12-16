package com.lostf1sh.pixelplayeross.data.offline

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class NavidromeDownloadQuality(val bitrateKbps: Int) {
    ORIGINAL(0),
    MP3_192(192),
    MP3_128(128);

    companion object {
        fun fromBitrate(bitrateKbps: Int): NavidromeDownloadQuality =
            entries.firstOrNull { it.bitrateKbps == bitrateKbps } ?: ORIGINAL
    }
}

@Singleton
class NavidromeDownloadQueue @Inject constructor(@ApplicationContext context: Context) {
    private val preferences = context.getSharedPreferences("navidrome_download_queue", Context.MODE_PRIVATE)
    private val limit = MutableStateFlow(preferences.getInt("parallelism", 1).coerceIn(1, MAX_PARALLEL))
    val parallelism = limit.asStateFlow()

    private val selectedQuality = MutableStateFlow(
        NavidromeDownloadQuality.fromBitrate(preferences.getInt("bitrate_kbps", 0))
    )
    val quality = selectedQuality.asStateFlow()

    fun setQuality(value: NavidromeDownloadQuality) {
        preferences.edit().putInt("bitrate_kbps", value.bitrateKbps).apply()
        selectedQuality.value = value
    }

    private val admission = Mutex()
    private val active = MutableStateFlow(0)

    fun setParallelism(value: Int) {
        val slots = value.coerceIn(1, MAX_PARALLEL)
        preferences.edit().putInt("parallelism", slots).apply()
        limit.value = slots
    }

    // WorkManager retains each request independently. Ready workers enter in waiting order,
    // and cancellation or a network retry always releases its place.
    suspend fun <T> run(block: suspend () -> T): T {
        admission.withLock {
            combine(active, limit) { running, capacity -> running < capacity }.first { it }
            active.update { it + 1 }
        }
        try {
            return block()
        } finally {
            active.update { it - 1 }
        }
    }

    companion object {
        const val MAX_PARALLEL = 20
    }
}
