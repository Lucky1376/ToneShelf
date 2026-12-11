package pixelplayer.desktop.online

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel
import java.nio.file.DirectoryIteratorException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions

internal class PlaybackCache(private val directory: Path) {
    data class Status(val enabled: Boolean, val limit: Long, val used: Long)

    private data class Entry(val path: Path, val size: Long)
    private val entries = linkedMapOf<String, Entry>()
    private var used = 0L
    private var pendingBytes = 0L
    private val pending = mutableMapOf<String, Write>()
    private var loaded = false
    private val mutable = MutableStateFlow(Status(false, DEFAULT_LIMIT, 0))
    val status = mutable.asStateFlow()

    @Synchronized
    fun configure(enabled: Boolean, limit: Long) {
        mutable.value = Status(enabled, limit.takeIf { it in LIMITS } ?: DEFAULT_LIMIT, used)
        if (!enabled || used + pendingBytes > mutable.value.limit) stopWrites()
        try {
            if (Files.exists(directory, NOFOLLOW_LINKS)) load()
            makeRoom(0)
        } catch (_: IOException) {
            // Cache I/O is optional for playback.
        }
        publishUsage()
    }

    @Synchronized
    fun clear() {
        stopWrites()
        try {
            if (Files.exists(directory, NOFOLLOW_LINKS)) {
                loaded = false
                load()
            }
            for (key in entries.keys.toList()) remove(key)
        } finally {
            publishUsage()
        }
    }

    @Synchronized
    fun open(key: String): SeekableByteChannel? {
        if (!mutable.value.enabled || !Files.isDirectory(directory, NOFOLLOW_LINKS)) return null
        val entry = entries[key] ?: return null
        return try {
            val channel = Files.newByteChannel(entry.path, READ, NOFOLLOW_LINKS)
            entries.remove(key)
            entries[key] = entry
            try {
                Files.setLastModifiedTime(entry.path, FileTime.fromMillis(System.currentTimeMillis()))
            } catch (_: IOException) {
                // In-memory ordering still reflects the hit.
            }
            channel
        } catch (_: IOException) {
            if (Files.notExists(entry.path, NOFOLLOW_LINKS)) {
                entries.remove(key)
                used -= entry.size
                publishUsage()
            }
            null
        }
    }

    @Synchronized
    fun begin(key: String, length: Long): Write? {
        if (!mutable.value.enabled || length == 0L || length > mutable.value.limit ||
            key in pending || !KEY.matches(key)
        ) return null
        return try {
            load()
            if (key in entries) return null
            val partial = Files.createTempFile(directory, "$key-", ".part")
            try {
                Write(key, partial, Files.newOutputStream(partial), length).also { pending[key] = it }
            } catch (e: IOException) {
                Files.deleteIfExists(partial)
                throw e
            }
        } catch (_: IOException) {
            null
        }
    }

    inner class Write internal constructor(
        private val key: String, private val partial: Path, private val output: OutputStream, private val length: Long,
    ) : AutoCloseable {
        private var size = 0L

        fun append(buffer: ByteArray, count: Int) = synchronized(this@PlaybackCache) {
            if (pending[key] !== this) return@synchronized
            try {
                if (length > 0 && size + count > length || !makeRoom(count.toLong())) {
                    close()
                    return@synchronized
                }
                output.write(buffer, 0, count)
                size += count
                pendingBytes += count
            } catch (_: IOException) {
                close()
            } finally {
                publishUsage()
            }
        }

        fun commit() = synchronized(this@PlaybackCache) {
            if (pending[key] !== this || size == 0L || length > 0 && size != length) return@synchronized
            try {
                output.close()
                val destination = directory.resolve(key)
                Files.move(partial, destination, ATOMIC_MOVE)
                entries[key] = Entry(destination, size)
                used += size
            } catch (_: IOException) {
                // An unfinished write stays invisible to readers.
            } finally {
                close()
                publishUsage()
            }
        }

        override fun close() {
            synchronized(this@PlaybackCache) {
                if (pending[key] !== this) return
                pending.remove(key)
                pendingBytes -= size
                runCatching { output.close() }
                runCatching { Files.deleteIfExists(partial) }
            }
        }
    }

    private fun load() {
        if (loaded && Files.isDirectory(directory, NOFOLLOW_LINKS)) return
        if (!Files.exists(directory, NOFOLLOW_LINKS)) {
            Files.createDirectories(directory.parent)
            val permissions = if (Files.getFileStore(directory.parent).supportsFileAttributeView("posix")) {
                arrayOf(PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
            } else emptyArray()
            Files.createDirectory(directory, *permissions)
        }
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw IOException(directory.toString())
        val saved = try {
            Files.newDirectoryStream(directory).use { files ->
                files.mapNotNull { path ->
                    val name = path.fileName.toString()
                    if (PARTIAL.matches(name)) {
                        Files.deleteIfExists(path)
                        return@mapNotNull null
                    }
                    if (!KEY.matches(name)) return@mapNotNull null
                    val file = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                    if (!file.isRegularFile || file.size() == 0L) return@mapNotNull null
                    Entry(path, file.size()) to file.lastModifiedTime()
                }
            }
        } catch (e: DirectoryIteratorException) {
            throw e.cause ?: IOException(e)
        }
        entries.clear()
        for ((entry, _) in saved.sortedBy { it.second }) entries[entry.path.fileName.toString()] = entry
        used = entries.values.sumOf { it.size }
        loaded = true
    }

    private fun stopWrites() = pending.values.toList().forEach(Write::close)

    private fun makeRoom(bytes: Long): Boolean {
        val limit = mutable.value.limit
        if (pendingBytes + bytes > limit) return false
        while (used + pendingBytes + bytes > limit) remove(entries.keys.first())
        return true
    }

    private fun remove(key: String) {
        val entry = entries.getValue(key)
        Files.deleteIfExists(entry.path)
        entries.remove(key)
        used -= entry.size
    }

    private fun publishUsage() {
        if (mutable.value.used != used) mutable.value = mutable.value.copy(used = used)
    }

    companion object {
        private const val GIB = 1024L * 1024 * 1024
        const val DEFAULT_LIMIT = 2 * GIB
        val LIMITS = listOf(GIB / 2, GIB, DEFAULT_LIMIT, 5 * GIB, 10 * GIB)
        private val KEY = Regex("[0-9a-f]{64}")
        private val PARTIAL = Regex("[0-9a-f]{64}-[0-9]+\\.part")
    }
}
