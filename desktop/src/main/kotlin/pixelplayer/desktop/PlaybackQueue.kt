package pixelplayer.desktop

enum class RepeatMode { OFF, ALL, ONE }

data class QueueEntry<T : Any>(val id: Long, val track: T)

internal class PlaybackQueue<T : Any>(private val random: kotlin.random.Random = kotlin.random.Random.Default) {
    private var nextId = 0L
    private var nowPlaying: QueueEntry<T>? = null
    val current: T? get() = nowPlaying?.track
    private var context = emptyList<T>()
    private val pending = mutableListOf<QueueEntry<T>>()
    private val history = mutableListOf<QueueEntry<T>>()
    private var shuffled = false
    val entries: List<QueueEntry<T>> get() = pending.toList()
    val upcoming: List<T> get() = pending.map(QueueEntry<T>::track)

    fun nearbyTracks(): List<T> = buildList {
        current?.let(::add)
        pending.asSequence().take(2).forEach { add(it.track) }
        history.asReversed().asSequence().take(2).forEach { add(it.track) }
    }.distinct()

    private fun entry(track: T): QueueEntry<T> = QueueEntry(nextId++, track)

    fun start(track: T, tracks: List<T>, shuffle: Boolean = shuffled, occurrence: Int? = null) {
        nowPlaying = entry(track)
        context = when {
            occurrence != null -> tracks
            track in tracks -> tracks.distinct()
            else -> listOf(track) + tracks.distinct()
        }
        history.clear()
        pending.clear()
        shuffled = shuffle
        val order = when {
            occurrence == null -> initialOrder(track)
            shuffled -> context.filterIndexed { index, _ -> index != occurrence }.shuffled(random)
            else -> context.drop(occurrence + 1)
        }
        pending.addAll(order.map(::entry))
    }

    fun restore(track: T, next: List<T>, shuffle: Boolean) {
        start(track, listOf(track) + next, shuffle)
        pending.clear()
        pending.addAll(next.map(::entry))
    }

    fun clear() {
        nowPlaying = null
        context = emptyList()
        pending.clear()
        history.clear()
    }

    private fun initialOrder(track: T): List<T> = if (shuffled) {
        context.filterNot { it == track }.shuffled(random)
    } else {
        context.drop(context.indexOf(track) + 1)
    }

    fun setShuffle(enabled: Boolean) {
        if (shuffled == enabled) return
        shuffled = enabled
        val track = current ?: return
        val custom = pending.filterNot { it.track in context }
        val visited = history.mapTo(hashSetOf(), QueueEntry<T>::track)
        pending.clear()
        pending.addAll(custom)
        pending.addAll(initialOrder(track).filterNot { it in visited }.map(::entry))
    }

    fun insertNext(track: T) {
        val position = pending.indexOfFirst { it.track == track }
        pending.add(0, if (position == -1) entry(track) else pending.removeAt(position))
    }

    fun append(track: T) {
        pending.add(entry(track))
    }

    fun remove(id: Long) {
        pending.removeAll { it.id == id }
    }

    fun move(id: Long, targetId: Long) {
        if (id == targetId) return
        val from = pending.indexOfFirst { it.id == id }
        val to = pending.indexOfFirst { it.id == targetId }
        if (from >= 0 && to >= 0) pending.add(to, pending.removeAt(from))
    }

    fun playOccurrence(id: Long): T? {
        val position = pending.indexOfFirst { it.id == id }
        if (position == -1) return null
        nowPlaying?.let(history::add)
        return pending.removeAt(position).also { nowPlaying = it }.track
    }

    fun removeAll(predicate: (T) -> Boolean) {
        pending.removeAll { predicate(it.track) }
        history.removeAll { predicate(it.track) }
        context = context.filterNot(predicate)
    }

    fun remap(transform: (T) -> T?) {
        fun QueueEntry<T>.remapped() = transform(track)?.let { copy(track = it) }
        fun MutableList<QueueEntry<T>>.remapEntries() {
            val entries = mapNotNull { it.remapped() }
            clear()
            addAll(entries)
        }
        nowPlaying = nowPlaying?.remapped()
        context = context.mapNotNull(transform)
        pending.remapEntries()
        history.remapEntries()
    }

    fun peek(repeat: RepeatMode = RepeatMode.OFF, automatic: Boolean = false): T? = when {
        automatic && repeat == RepeatMode.ONE -> current
        pending.isNotEmpty() -> pending.first().track
        repeat == RepeatMode.ALL -> context.firstOrNull()
        else -> null
    }

    fun advance(repeat: RepeatMode = RepeatMode.OFF, automatic: Boolean = false): T? {
        val next = peek(repeat, automatic) ?: return null
        if (automatic && repeat == RepeatMode.ONE) return next
        pending.firstOrNull()?.let { return playOccurrence(it.id) }
        nowPlaying?.let(history::add)
        val following = context.drop(1).let { if (shuffled) it.shuffled(random) else it }
        pending.addAll(following.map(::entry))
        nowPlaying = entry(next)
        return next
    }

    fun back(): T? {
        val prior = history.removeLastOrNull() ?: return null
        nowPlaying?.let { pending.add(0, it) }
        nowPlaying = prior
        return prior.track
    }
}
