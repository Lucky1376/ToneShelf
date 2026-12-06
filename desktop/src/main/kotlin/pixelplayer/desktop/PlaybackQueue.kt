package pixelplayer.desktop

enum class RepeatMode { OFF, ALL, ONE }

internal class PlaybackQueue<T : Any>(private val random: kotlin.random.Random = kotlin.random.Random.Default) {
    var current: T? = null
        private set
    private var context = emptyList<T>()
    private val pending = mutableListOf<T>()
    private val history = mutableListOf<T>()
    private var shuffled = false
    val upcoming: List<T> get() = pending.toList()

    fun start(track: T, tracks: List<T>, shuffle: Boolean = shuffled) {
        current = track
        context = if (track in tracks) tracks.distinct() else listOf(track) + tracks.distinct()
        history.clear()
        pending.clear()
        shuffled = shuffle
        pending.addAll(initialOrder(track))
    }

    fun restore(track: T, next: List<T>, shuffle: Boolean) {
        start(track, listOf(track) + next, shuffle)
        pending.clear()
        pending.addAll(next)
    }

    fun clear() {
        current = null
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
        val custom = pending.filterNot { it in context }
        val visited = history.toSet()
        pending.clear()
        pending.addAll(custom)
        pending.addAll(initialOrder(track).filterNot { it in visited })
    }

    fun insertNext(track: T) {
        pending.remove(track)
        pending.add(0, track)
    }

    fun append(track: T) {
        pending.add(track)
    }

    fun remove(index: Int) {
        if (index in pending.indices) pending.removeAt(index)
    }

    fun move(from: Int, to: Int) {
        if (from in pending.indices && to in pending.indices) pending.add(to, pending.removeAt(from))
    }

    fun removeAll(predicate: (T) -> Boolean) {
        pending.removeAll(predicate)
        history.removeAll(predicate)
        context = context.filterNot(predicate)
    }

    fun peek(repeat: RepeatMode = RepeatMode.OFF, automatic: Boolean = false): T? = when {
        automatic && repeat == RepeatMode.ONE -> current
        pending.isNotEmpty() -> pending.first()
        repeat == RepeatMode.ALL -> context.firstOrNull()
        else -> null
    }

    fun advance(repeat: RepeatMode = RepeatMode.OFF, automatic: Boolean = false): T? {
        val next = peek(repeat, automatic) ?: return null
        if (automatic && repeat == RepeatMode.ONE) return next
        current?.let { history.add(it) }
        if (pending.isEmpty()) {
            pending.addAll(if (shuffled) context.drop(1).shuffled(random) else context.drop(1))
        } else {
            pending.removeAt(0)
        }
        current = next
        return next
    }

    fun back(): T? {
        val prior = history.removeLastOrNull() ?: return null
        current?.let { pending.add(0, it) }
        current = prior
        return prior
    }
}
