package pixelplayer.desktop

enum class RepeatMode { OFF, ALL, ONE }

enum class QueueSource { COLLECTION, MANUAL, LAST, AUTOMATIC }
data class QueueEntry<T : Any>(val id: Long, val track: T, val source: QueueSource = QueueSource.COLLECTION)

internal class PlaybackQueue<T : Any>(private val random: kotlin.random.Random = kotlin.random.Random.Default) {
    private var nextId = 0L
    private var nowPlaying: QueueEntry<T>? = null
    val current: T? get() = nowPlaying?.track
    val currentSource get() = nowPlaying?.source ?: QueueSource.COLLECTION
    private var context = emptyList<QueueEntry<T>>()
    private val pending = mutableListOf<QueueEntry<T>>()
    private val history = mutableListOf<QueueEntry<T>>()
    private var shuffled = false
    val entries: List<QueueEntry<T>> get() = pending.toList()
    val size get() = pending.size
    fun excluded() = buildSet {
        current?.let { add(it) }
        history.forEach { add(it.track) }
        pending.forEach { add(it.track) }
    }
    fun hasAutomatic() = pending.any { it.source == QueueSource.AUTOMATIC }
    fun clearAutomatic() { pending.removeAll { it.source == QueueSource.AUTOMATIC } }
    val upcoming: List<T> get() = pending.map(QueueEntry<T>::track)

    fun nearbyTracks(): List<T> = buildList {
        current?.let(::add)
        pending.asSequence().take(2).forEach { add(it.track) }
        history.asReversed().asSequence().take(2).forEach { add(it.track) }
    }.distinct()

    private fun entry(track: T, source: QueueSource = QueueSource.COLLECTION) = QueueEntry(nextId++, track, source)

    fun start(track: T, tracks: List<T>, shuffle: Boolean = shuffled, occurrence: Int? = null) {
        clear()
        val items = when {
            occurrence != null -> tracks
            track in tracks -> tracks.distinct()
            else -> listOf(track) + tracks.distinct()
        }
        context = items.map(::entry)
        val index = occurrence?.takeIf { items.getOrNull(it) == track } ?: items.indexOf(track)
        nowPlaying = context.getOrNull(index) ?: entry(track)
        shuffled = shuffle
        pending.addAll(if (shuffle) context.filterIndexed { i, _ -> i != index }.shuffled(random) else context.drop(index + 1))
    }

    fun restore(track: T, next: List<T>, shuffle: Boolean, manual: Set<Int> = emptySet(), automatic: Set<Int> = emptySet(),
                last: Set<Int> = emptySet(), active: QueueSource = QueueSource.COLLECTION) {
        clear()
        val head = entry(track, active)
        nowPlaying = head
        shuffled = shuffle
        context = buildList {
            if (active == QueueSource.COLLECTION) add(head)
            next.forEachIndexed { index, item ->
                val source = when (index) {
                    in manual -> QueueSource.MANUAL
                    in automatic -> QueueSource.AUTOMATIC
                    in last -> QueueSource.LAST
                    else -> QueueSource.COLLECTION
                }
                val record = entry(item, source)
                if (source == QueueSource.COLLECTION) add(record)
                pending.add(record)
            }
        }
    }

    fun clear() {
        nowPlaying = null
        context = emptyList()
        pending.clear()
        history.clear()
    }

    fun setShuffle(enabled: Boolean) {
        if (shuffled == enabled) return
        shuffled = enabled
        val current = nowPlaying ?: return
        val manual = pending.filter { it.source == QueueSource.MANUAL }
        val tail = pending.filter { it.source == QueueSource.LAST || it.source == QueueSource.AUTOMATIC }
        // IDs distinguish repeated album tracks from extra manual requests for the same file.
        val used = history.mapTo(hashSetOf()) { it.id }
        used.add(current.id)
        manual.forEach { used.add(it.id) }
        val anchor = if (current.source == QueueSource.COLLECTION) current else history.lastOrNull { it.source == QueueSource.COLLECTION }
        val start = if (enabled) 0 else context.indexOfFirst { it.id == anchor?.id } + 1
        val rest = context.subList(start, context.size).filterNot { it.id in used }
        pending.clear()
        pending.addAll(manual)
        pending.addAll(if (enabled) rest.shuffled(random) else rest)
        pending.addAll(tail)
    }

    fun insertNext(track: T) {
        val position = pending.indexOfFirst { it.track == track }
        val item = if (position == -1) entry(track) else pending.removeAt(position)
        pending.add(0, item.copy(source = QueueSource.MANUAL))
    }

    fun enqueue(track: T) {
        val afterRequests = pending.indexOfFirst { it.source != QueueSource.MANUAL }
        pending.add(if (afterRequests < 0) pending.size else afterRequests, entry(track, QueueSource.MANUAL))
    }

    fun append(track: T) {
        val end = pending.indexOfFirst { it.source == QueueSource.AUTOMATIC }
        pending.add(if (end < 0) pending.size else end, entry(track, QueueSource.LAST))
    }

    fun suggest(tracks: List<T>) {
        tracks.forEach { pending.add(entry(it, QueueSource.AUTOMATIC)) }
    }

    fun remove(id: Long) {
        pending.removeAll { it.id == id }
        context = context.filterNot { it.id == id }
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
        context = context.filterNot { predicate(it.track) }
    }

    fun remap(transform: (T) -> T?) {
        fun QueueEntry<T>.remapped() = transform(track)?.let { copy(track = it) }
        fun MutableList<QueueEntry<T>>.remapEntries() {
            val entries = mapNotNull { it.remapped() }
            clear()
            addAll(entries)
        }
        nowPlaying = nowPlaying?.remapped()
        context = context.mapNotNull { it.remapped() }
        pending.remapEntries()
        history.remapEntries()
    }

    fun peek(repeat: RepeatMode = RepeatMode.OFF, automatic: Boolean = false): T? = when {
        automatic && repeat == RepeatMode.ONE -> current
        pending.isNotEmpty() -> pending.first().track
        repeat == RepeatMode.ALL -> context.firstOrNull()?.track
        else -> null
    }

    fun advance(repeat: RepeatMode = RepeatMode.OFF, automatic: Boolean = false): T? {
        val next = peek(repeat, automatic) ?: return null
        if (automatic && repeat == RepeatMode.ONE) return next
        pending.firstOrNull()?.let { return playOccurrence(it.id) }
        nowPlaying?.let(history::add)
        context = context.map { entry(it.track) }
        pending.addAll(context.drop(1).let { if (shuffled) it.shuffled(random) else it })
        nowPlaying = context.first()
        return next
    }

    fun peekBack(): T? = history.lastOrNull()?.track

    fun back(): T? {
        val prior = history.removeLastOrNull() ?: return null
        nowPlaying?.let { pending.add(0, it) }
        nowPlaying = prior
        return prior.track
    }
}

internal data class SavedQueue(
    val paths: List<String> = emptyList(),
    val manual: Set<Int> = emptySet(),
    val automatic: Set<Int> = emptySet(),
    val last: Set<Int> = emptySet(),
)

// Build this only after a queue change, never for a position or volume update.
internal fun List<QueueEntry<String>>.savedQueue(local: (String) -> String?): SavedQueue {
    val paths = ArrayList<String>(size)
    val manual = hashSetOf<Int>()
    val automatic = hashSetOf<Int>()
    val last = hashSetOf<Int>()
    for (item in this) {
        val path = local(item.track) ?: continue
        when (item.source) {
            QueueSource.MANUAL -> manual += paths.size
            QueueSource.AUTOMATIC -> automatic += paths.size
            QueueSource.LAST -> last += paths.size
            QueueSource.COLLECTION -> Unit
        }
        paths += path
    }
    return SavedQueue(paths, manual, automatic, last)
}
