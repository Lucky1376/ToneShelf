package org.toneshelf.data.vkmusic

import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.CompositeMediaSource
import androidx.media3.exoplayer.source.ForwardingTimeline
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.Allocator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.launch
import java.io.IOException

@UnstableApi
internal class VkMediaSourceFactory(
    private val delegate: MediaSource.Factory,
    private val vk: VkMusic,
) : MediaSource.Factory by delegate {
    override fun createMediaSource(mediaItem: MediaItem): MediaSource =
        if (mediaItem.localConfiguration?.uri?.scheme == "toneshelf-vk") VkMediaSource(mediaItem, vk, delegate)
        else delegate.createMediaSource(mediaItem)
}

// VK chooses HLS or a direct file at playback time. Keep expiring URLs out of the media session.
@UnstableApi
private class VkMediaSource(
    private val item: MediaItem,
    private val vk: VkMusic,
    private val factory: MediaSource.Factory,
) : CompositeMediaSource<Unit>() {
    private var loading: Job? = null
    private var failure: IOException? = null
    private var child: MediaSource? = null

    override fun getMediaItem() = item

    override fun prepareSourceInternal(mediaTransferListener: TransferListener?) {
        super.prepareSourceInternal(mediaTransferListener)
        val dispatcher = Handler(checkNotNull(Looper.myLooper())).asCoroutineDispatcher()
        loading = CoroutineScope(dispatcher).launch {
            try {
                val url = vk.playbackUrl(item.localConfiguration!!.uri.toString())
                val mime = if (url.substringBefore('?').endsWith(".m3u8", true)) MimeTypes.APPLICATION_M3U8 else null
                val source = factory.createMediaSource(item.buildUpon().setUri(url).setMimeType(mime).build())
                child = source
                prepareChildSource(Unit, source)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Transport exceptions can contain signed media URLs.
                failure = if (e is VkStreamUnavailable) e
                    else IOException("VK Music stream unavailable (${e.javaClass.simpleName})")
            }
        }
    }

    override fun maybeThrowSourceInfoRefreshError() {
        failure?.let { throw it }
        super.maybeThrowSourceInfoRefreshError()
    }

    override fun onChildSourceInfoRefreshed(id: Unit, source: MediaSource, timeline: Timeline) {
        refreshSourceInfo(object : ForwardingTimeline(timeline) {
            override fun getWindow(index: Int, window: Window, projectionUs: Long): Window =
                super.getWindow(index, window, projectionUs).apply { mediaItem = item }
        })
    }

    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long) =
        checkNotNull(child).createPeriod(id, allocator, startPositionUs)

    override fun releasePeriod(mediaPeriod: MediaPeriod) = checkNotNull(child).releasePeriod(mediaPeriod)

    override fun releaseSourceInternal() {
        loading?.cancel()
        loading = null
        failure = null
        child = null
        super.releaseSourceInternal()
    }
}
