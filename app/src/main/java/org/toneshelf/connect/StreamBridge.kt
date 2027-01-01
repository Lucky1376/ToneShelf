package org.toneshelf.connect

import java.io.*
import java.net.*
import java.util.concurrent.Semaphore
import kotlinx.coroutines.*

// Only a random loopback URL is exposed to the decoder. No local paths or peer URLs cross the connection.
internal class StreamBridge(scope: CoroutineScope) : Closeable {
    private val server = ServerSocket(0,6,InetAddress.getByName("127.0.0.1"))
    private val slots = Semaphore(6)
    @Volatile private var source: Feed? = null
    private data class Feed(val path: String, val media: Media, val read: suspend (Long) -> ByteArray)
    init {
        scope.launch(Dispatchers.IO) {
            while (isActive && !server.isClosed) {
                val sock = try { server.accept() } catch (_: IOException) { break }
                if (!slots.tryAcquire()) { sock.close(); continue }
                launch {
                    try { sock.use { serve(it) } } catch (_: Exception) { } finally { slots.release() }
                }
            }
        }
    }
    fun open(track: Media, read: suspend (Long) -> ByteArray): String {
        val path = "/" + newToken() + "." + track.ext
        source = Feed(path,track,read)
        return "http://127.0.0.1:" + server.localPort + path
    }
    fun clear() { source = null }
    override fun close() { clear(); server.close() }

    private suspend fun serve(socket: Socket) {
        val feed = source ?: return
        socket.soTimeout = 5000
        val input = socket.getInputStream().buffered()
        var budget = 8192
        fun line() = buildString {
            while (--budget > 0) {
                val c = input.read()
                if (c < 0) throw EOFException()
                if (c == 10) return@buildString
                if (c != 13) append(c.toChar())
            }
            throw IOException("header")
        }
        val request = line().split(' ')
        if (request.size != 3 || request[0] !in listOf("GET","HEAD") || request[1] != feed.path) return
        var range = ""
        while (true) {
            val h = line()
            if (h.isEmpty()) break
            if (h.startsWith("Range:",true)) range = h.substringAfter(':').trim()
        }
        val size = feed.media.bytes
        val out = socket.getOutputStream()
        var start = 0L
        var end = size-1
        if (range.isNotEmpty()) {
            val bounds = Regex("""bytes=(\d+)-(\d*)""").matchEntire(range)?.groupValues ?: return
            start = bounds[1].toLong()
            end = minOf(end,bounds[2].toLongOrNull() ?: end)
            if (start !in 0..end) {
                out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$size\r\nConnection: close\r\n\r\n".toByteArray())
                return
            }
        }
        val status = if (range.isEmpty()) "200 OK" else "206 Partial Content\r\nContent-Range: bytes $start-$end/$size"
        val type = when(feed.media.ext) { "mp3" -> "mpeg"; "m4a" -> "mp4"; "opus" -> "ogg"; else -> feed.media.ext }
        val length = end - start + 1
        out.write("HTTP/1.1 $status\r\nAccept-Ranges: bytes\r\nContent-Type: audio/$type\r\nContent-Length: $length\r\nConnection: close\r\n\r\n".toByteArray())
        if (request[0] == "HEAD") return
        while (start <= end && source === feed) {
            val bytes = feed.read(start)
            require(bytes.isNotEmpty() && source === feed)
            val n = minOf(bytes.size.toLong(),end-start+1).toInt()
            out.write(bytes,0,n)
            start += n
        }
    }
}
