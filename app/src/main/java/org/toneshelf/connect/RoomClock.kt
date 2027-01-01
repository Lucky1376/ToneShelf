package org.toneshelf.connect

import kotlin.math.abs
import kotlin.math.roundToInt

// The host marks intentional timeline changes. A delayed packet is not a seek command.
internal class RoomClock {
    private var lastSeek = 0L
    private var lostSince: Long? = null
    private var drift = 0f
    private var rate = 1f
    private var paused = false

    fun reset(player: LinkDeck, stamp: Long) {
        lastSeek = stamp
        paused = false
        settle(player)
    }

    private fun settle(player: LinkDeck) {
        drift = 0f
        lostSince = null
        adjust(player, 1f)
    }

    private fun adjust(player: LinkDeck, speed: Float) {
        if (rate == speed) return
        rate = speed
        player.rate(speed)
    }

    fun follow(player: LinkDeck, sample: DeckTime, host: Playback, jump: Boolean, stamp: Long) {
        val delta = host.position - sample.position
        val pauseEdge = !host.playing && !paused
        paused = !host.playing
        if (!host.playing && sample.playing) player.play(false)
        if (jump || pauseEdge && !sample.buffering && abs(delta) >= 300) {
            reset(player, stamp)
            paused = !host.playing
            player.seek(host.position)
        }
        if (host.playing && !sample.playing && (!sample.ended || jump)) player.play(true)
        if (!host.playing || host.buffered || sample.buffering || sample.ended || stamp-lastSeek < 1200) {
            settle(player)
            return
        }
        // Only a sustained loss of several seconds can restart a running decoder.
        if (abs(delta) > 5000) {
            val since = lostSince ?: stamp.also { lostSince = it }
            if (stamp-since >= 8000 && stamp-lastSeek >= 30000) {
                reset(player, stamp)
                player.seek(host.position)
                return
            }
        } else lostSince = null
        drift += (delta.coerceIn(-2000L, 2000L) - drift) * .26f
        val error = abs(drift)
        if (error < 65f || rate == 1f && error < 140f) {
            adjust(player, 1f)
        } else {
            val scale = (drift / 25f).roundToInt().coerceIn(-15, 15)
            adjust(player, 1f + scale / 1000f)
        }
    }
}
