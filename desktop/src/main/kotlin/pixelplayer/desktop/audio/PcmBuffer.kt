package pixelplayer.desktop.audio

/** A bounded ring shared by one decoder and the audio writer. Only the decoder may wait for space. */
internal class PcmBuffer {
    private val lock = Object()
    private val bytes = ByteArray(PCM_CHUNK_BYTES * 64)
    private var head = 0
    private var size = 0
    private var prefilled = false
    private var finished = false
    private var failure: Throwable? = null

    val ready: Boolean
        get() = synchronized(lock) { finished || prefilled }

    fun write(source: ByteArray, count: Int) = synchronized(lock) {
        while (!finished && bytes.size - size < count) lock.wait()
        if (finished) throw InterruptedException()
        val tail = (head + size) % bytes.size
        val firstCount = minOf(count, bytes.size - tail)
        source.copyInto(bytes, tail, 0, firstCount)
        source.copyInto(bytes, 0, firstCount, count)
        size += count
        if (size >= STARTUP_BYTES) prefilled = true
        lock.notifyAll()
    }

    fun read(target: ByteArray, limit: Int): Int = synchronized(lock) {
        if (!finished && size < limit) return@synchronized WAITING
        if (size == 0) {
            failure?.let { throw it }
            return@synchronized 0
        }
        val count = minOf(size, limit)
        val firstCount = minOf(count, bytes.size - head)
        bytes.copyInto(target, 0, head, head + firstCount)
        bytes.copyInto(target, firstCount, 0, count - firstCount)
        head = (head + count) % bytes.size
        size -= count
        lock.notifyAll()
        count
    }

    fun waitForData(required: Int) = synchronized(lock) {
        if (!finished && size < required) lock.wait(10)
    }

    fun finish(error: Throwable? = null) = synchronized(lock) {
        if (!finished) {
            failure = error
            finished = true
            lock.notifyAll()
        }
    }

    companion object {
        const val WAITING = -1
        const val STARTUP_BYTES = PCM_CHUNK_BYTES * 12
    }
}
