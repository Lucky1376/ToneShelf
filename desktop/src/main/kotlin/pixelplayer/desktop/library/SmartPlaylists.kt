package pixelplayer.desktop.library

import java.time.ZoneId
import kotlinx.serialization.Serializable

@Serializable
data class SmartRule(
    val name: String,
    val artist: String = "",
    val genre: String = "",
    val favorites: Boolean = false,
    val night: Boolean = false,
    val forgotten: Boolean = false,
    val seldomSkipped: Boolean = false,
    val recent: Boolean = false,
    val unheard: Boolean = false,
    val minimumPlays: Int = 0,
) {
    internal fun valid() = name.isNotBlank() && minimumPlays in 0..50 &&
        !(unheard && (minimumPlays > 0 || night || forgotten || seldomSkipped))
}

internal class SmartCollection(
    private val catalog: Map<String, Track>,
    private val added: Map<String, Long>,
    private val favorites: Set<String>,
    journal: ListeningJournal,
) {
    private val history = journal.all.songs.associateBy { it.track.path }
    private val night = journal.all.events.asSequence().filter { it.counted && it.local.hour < 6 }
        .map { it.track.path }.toSet()
    private val cutoff = journal.today.minusDays(30)
    private val since = cutoff.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun tracks(rule: SmartRule): List<Track> {
        val matches = catalog.keys.filter { key ->
            val song = catalog.getValue(key)
            val h = history[key]
            key in added && (!rule.favorites || key in favorites || song.path in favorites) &&
                (!rule.night || key in night) && (!rule.unheard || h == null) &&
                (!rule.recent || (added[key] ?: 0) >= since) &&
                (!rule.forgotten || (h != null && h.plays >= 2 && h.last <= cutoff)) &&
                (!rule.seldomSkipped || (h != null && h.plays >= 3 && h.skips * 9 <= h.plays)) &&
                (h?.plays ?: 0) >= rule.minimumPlays &&
                song.artist.contains(rule.artist, ignoreCase = true) && song.genre.contains(rule.genre, ignoreCase = true)
        }
        return matches.sortedByDescending { (if (rule.recent) added[it] else history[it]?.time) ?: 0L }
            .map(catalog::getValue)
    }
}
