package com.lostf1sh.pixelplayeross.data.soulseek

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SocketChannel
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.InflaterInputStream
import kotlin.coroutines.coroutineContext

internal data class SoulseekMatch(val user: String, val path: String, val size: Long) {
    val filename get() = path.substringAfterLast('\\').substringAfterLast('/')
}

internal class SoulseekLoginRejected(val reason: String) : IOException()

internal class SoulseekClient(
    private val host: String = "server.slsknet.org",
    private val port: Int = 2242,
    private val searchMillis: Long = 8_000,
    private val allowPeerAddress: (InetAddress) -> Boolean = ::publicPeerAddress,
) {
    private val tokens = SecureRandom()

    suspend fun login(user: String, password: String) = runInterruptible(Dispatchers.IO) {
        openSocket().use { login(it, user, password) }
    }

    suspend fun search(user: String, password: String, query: String): List<SoulseekMatch> = coroutineScope {
        val server = openSocket()
        val listener = ServerSocket()
        val peers = mutableSetOf<Socket>()
        val matches = linkedMapOf<Pair<String, String>, SoulseekMatch>()
        val disconnected = CompletableDeferred<IOException>()
        val token = tokens.nextInt(Int.MAX_VALUE - 1) + 1

        fun readPeer(peer: Socket, handshake: (Socket) -> String?) {
            synchronized(peers) {
                if (server.isClosed || peers.size >= MAX_PEERS) {
                    peer.closeQuietly()
                    return
                }
                peers.add(peer)
            }
            launch(Dispatchers.IO) {
                try {
                    peer.soTimeout = 3_000
                    val expectedUser = handshake(peer) ?: return@launch
                    val frame = peer.getInputStream().readFrame()
                    for (match in parseMatches(frame, token, expectedUser)) {
                        synchronized(matches) {
                            if (matches.size < MAX_MATCHES) matches.putIfAbsent(match.user to match.path, match)
                        }
                    }
                } catch (_: IOException) {
                } catch (_: IllegalArgumentException) {
                } catch (_: java.nio.BufferUnderflowException) {
                } finally {
                    peer.closeQuietly()
                    synchronized(peers) { peers.remove(peer) }
                }
            }
        }

        try {
            runInterruptible(Dispatchers.IO) {
                listener.bind(InetSocketAddress("0.0.0.0", 0))
                login(server, user, password)
                server.soTimeout = 0
                server.sendFrame(Packet().int(SET_WAIT_PORT).int(listener.localPort.coerceAtLeast(0)))
                server.sendFrame(Packet().int(FILE_SEARCH).int(token).string(query))
            }
            launch(Dispatchers.IO) {
                try {
                    val input = server.getInputStream()
                    while (isActive) {
                        val frame = input.readFrame()
                        if (frame.int != CONNECT_TO_PEER) continue
                        val peerUser = frame.string()
                        if (frame.string() != "P") continue
                        val address = frame.ipv4()
                        val peerPort = frame.int
                        val peerToken = frame.int
                        if (peerPort !in 1..65535 || !allowPeerAddress(address)) continue
                        readPeer(openSocket()) { peer ->
                            connect(peer, address.hostAddress, peerPort, 2_500)
                            peer.sendFrame(Packet().byte(0).int(peerToken))
                            peerUser
                        }
                    }
                } catch (e: IOException) {
                    disconnected.complete(e)
                } catch (e: IllegalArgumentException) {
                    disconnected.complete(IOException(e))
                } catch (e: java.nio.BufferUnderflowException) {
                    disconnected.complete(IOException(e))
                }
            }
            if (listener.isBound) launch(Dispatchers.IO) {
                try {
                    while (isActive) {
                        readPeer(listener.accept()) { peer ->
                            val init = peer.getInputStream().readFrame()
                            if (init.get().toInt() != 1) return@readPeer null
                            val peerUser = init.string()
                            peerUser.takeIf { init.string() == "P" }
                        }
                    }
                } catch (e: IOException) {
                    disconnected.complete(e)
                }
            }
            val failure = withTimeoutOrNull(searchMillis) { disconnected.await() }
            synchronized(matches) {
                if (matches.isEmpty() && failure != null) throw failure
                matches.values.toList()
            }
        } finally {
            listener.closeQuietly()
            server.closeQuietly()
            synchronized(peers) { peers.forEach { it.closeQuietly() } }
        }
    }

    suspend fun download(
        user: String, password: String, match: SoulseekMatch, folder: Path, progress: (Long?) -> Unit,
    ): Path = coroutineScope {
        require(match.size in 1..MaxDownloadSize)
        val directory = runInterruptible(Dispatchers.IO) { folder.toRealPath() }
        val sockets = mutableSetOf<Socket>()
        val server = openSocket()
        val listener = ServerSocket()
        val requested = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val saved = CompletableDeferred<Path>()
        val queued = AtomicBoolean()
        val offer = AtomicLong(-1)
        val indirectToken = tokens.nextInt(Int.MAX_VALUE - 1) + 1

        fun handlePeer(socket: Socket, handshake: (Socket) -> String?) {
            synchronized(sockets) {
                if (server.isClosed || sockets.size >= MAX_PEERS) {
                    socket.closeQuietly()
                    return
                }
                sockets.add(socket)
            }
            launch(Dispatchers.IO) {
                var transferring = false
                try {
                    socket.soTimeout = 8_000
                    val type = handshake(socket) ?: return@launch
                    val input = socket.getInputStream()
                    if (type == "F") {
                        val token = Integer.toUnsignedLong(input.readAtMost(4).littleEndian().int)
                        if (token != offer.get() || !started.complete(Unit)) return@launch
                        transferring = true
                        socket.soTimeout = 30_000
                        socket.getOutputStream().write(ByteArray(8))
                        progress(0)
                        saved.complete(saveTransfer(input, match, directory, progress))
                        return@launch
                    }
                    if (queued.compareAndSet(false, true)) {
                        try {
                            socket.sendFrame(Packet().int(QUEUE_UPLOAD).string(match.path))
                        } catch (e: IOException) {
                            requested.completeExceptionally(e)
                            throw e
                        }
                        progress(null)
                        requested.complete(Unit)
                    }
                    socket.soTimeout = 0
                    while (isActive) {
                        val message = input.readFrame()
                        when (message.int) {
                            TRANSFER_REQUEST -> {
                                val direction = message.int
                                val token = message.int
                                val path = message.string()
                                val size = if (direction == 1) message.long else -1
                                val sameFile = direction == 1 && path == match.path
                                val unsignedToken = Integer.toUnsignedLong(token)
                                val allowed = sameFile && (size == match.size || size == 0L) &&
                                    (offer.compareAndSet(-1, unsignedToken) || offer.get() == unsignedToken)
                                val reply = Packet().int(TRANSFER_RESPONSE).int(token).byte(if (allowed) 1 else 0)
                                if (!allowed) reply.string("Cancelled")
                                socket.sendFrame(reply)
                                if (sameFile && size != match.size && size != 0L) {
                                    started.completeExceptionally(SoulseekDownloadFailed("size"))
                                }
                            }
                            UPLOAD_FAILED, UPLOAD_DENIED -> if (message.string() == match.path && !started.isCompleted) {
                                started.completeExceptionally(SoulseekDownloadFailed("denied"))
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    if (transferring) saved.completeExceptionally(e)
                } finally {
                    socket.closeQuietly()
                    synchronized(sockets) { sockets.remove(socket) }
                }
            }
        }

        try {
            val address = runInterruptible(Dispatchers.IO) {
                require(Files.isDirectory(directory) && match.size > 0)
                listener.bind(InetSocketAddress("0.0.0.0", 0))
                login(server, user, password)
                server.sendFrame(Packet().int(SET_WAIT_PORT).int(listener.localPort.coerceAtLeast(0)))
                server.sendFrame(Packet().int(GET_PEER_ADDRESS).string(match.user))
                val input = server.getInputStream()
                var peer: InetSocketAddress? = null
                while (peer == null) {
                    val frame = input.readFrame()
                    if (frame.int == GET_PEER_ADDRESS && frame.string().equals(match.user, ignoreCase = true)) {
                        val ip = frame.ipv4()
                        val port = frame.int
                        if (!allowPeerAddress(ip)) throw SoulseekDownloadFailed("offline")
                        peer = InetSocketAddress(ip, port.takeIf { it in 1..65535 } ?: 0)
                    }
                }
                server.soTimeout = 0
                peer
            }
            if (listener.isBound) launch(Dispatchers.IO) {
                try {
                    while (isActive) {
                        val socket = listener.accept()
                        if (socket.inetAddress != address.address) {
                            socket.closeQuietly()
                            continue
                        }
                        handlePeer(socket) { peer ->
                            val init = peer.getInputStream().readFrame()
                            when (init.get().toInt()) {
                                0 -> "P".takeIf { init.int == indirectToken }
                                1 -> if (init.string().equals(match.user, ignoreCase = true)) {
                                    init.string().takeIf { it == "P" || it == "F" }
                                } else null
                                else -> null
                            }
                        }
                    }
                } catch (_: IOException) {}
            }
            launch(Dispatchers.IO) {
                try {
                    val input = server.getInputStream()
                    while (isActive) {
                        val frame = input.readFrame()
                        if (frame.int != CONNECT_TO_PEER || !frame.string().equals(match.user, ignoreCase = true)) continue
                        val type = frame.string()
                        if (type != "P" && type != "F") continue
                        val ip = frame.ipv4()
                        val port = frame.int
                        val token = frame.int
                        if (!allowPeerAddress(ip) || port !in 1..65535) continue
                        handlePeer(openSocket()) { socket ->
                            connect(socket, ip.hostAddress, port, 2_500)
                            socket.sendFrame(Packet().byte(0).int(token))
                            type
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    requested.completeExceptionally(e)
                    started.completeExceptionally(e)
                }
            }
            handlePeer(openSocket()) { socket ->
                if (address.port != 0) {
                    try {
                        connect(socket, address.address.hostAddress, address.port, 2_500)
                        socket.sendFrame(Packet().byte(1).string(user).string("P").int(0))
                        return@handlePeer "P"
                    } catch (_: IOException) {}
                }
                server.sendFrame(Packet().int(CONNECT_TO_PEER).int(indirectToken).string(match.user).string("P"))
                null
            }
            withTimeoutOrNull(12_000) { requested.await() } ?: throw SoulseekDownloadFailed("offline")
            withTimeoutOrNull(600_000) { started.await() } ?: throw SoulseekDownloadFailed("timeout")
            saved.await()
        } finally {
            listener.closeQuietly()
            server.closeQuietly()
            synchronized(sockets) { sockets.forEach { it.closeQuietly() } }
        }
    }

    private fun openSocket(): Socket = SocketChannel.open().socket()

    private fun connect(socket: Socket, host: String, port: Int, timeout: Int) {
        socket.connect(InetSocketAddress(host, port), timeout)
    }

    private fun login(socket: Socket, user: String, password: String) {
        connect(socket, host, port, 5_000)
        socket.soTimeout = 6_000
        val checksum = MessageDigest.getInstance("MD5").digest((user + password).encodeToByteArray())
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        socket.sendFrame(Packet().int(LOGIN).string(user).string(password).int(177).string(checksum).int(1))
        val response = socket.getInputStream().readFrame()
        if (response.remaining() < 5 || response.int != LOGIN) throw IOException()
        if (response.get().toInt() == 0) {
            val reason = try {
                response.string()
            } catch (_: IllegalArgumentException) {
                ""
            } catch (_: java.nio.BufferUnderflowException) {
                ""
            }
            throw SoulseekLoginRejected(reason)
        }
    }
}

private val audioExtensions = setOf("mp3", "flac", "m4a", "aac", "wav", "opus", "ogg", "oga", "aiff", "aif", "wma", "ape", "wv")
private const val MaxDownloadSize = 512L * 1024 * 1024

private fun InputStream.readAtMost(size: Int): ByteArray {
    val result = ByteArray(size)
    var position = 0
    while (position < result.size) {
        val count = read(result, position, result.size - position)
        if (count < 0) break
        position += count
    }
    return if (position == size) result else result.copyOf(position)
}

private const val LOGIN = 1
private const val SET_WAIT_PORT = 2
private const val GET_PEER_ADDRESS = 3
private const val CONNECT_TO_PEER = 18
private const val FILE_SEARCH = 26
private const val FILE_SEARCH_RESPONSE = 9
private const val TRANSFER_REQUEST = 40
private const val TRANSFER_RESPONSE = 41
private const val QUEUE_UPLOAD = 43
private const val UPLOAD_FAILED = 46
private const val UPLOAD_DENIED = 50
private const val MAX_PEERS = 12
private const val MAX_MATCHES = 200
private const val MAX_FRAME = 2 * 1024 * 1024
private const val MAX_INFLATED = 4 * 1024 * 1024

internal class SoulseekDownloadFailed(val reason: String) : IOException()

private suspend fun saveTransfer(input: InputStream, match: SoulseekMatch, directory: Path, progress: (Long?) -> Unit): Path {
    val temporary = Files.createTempFile(directory, ".toneshelf-", ".part")
    try {
        Files.newOutputStream(temporary).buffered().use { output ->
            val buffer = ByteArray(64 * 1024)
            var received = 0L
            var lastUpdate = 0L
            while (received < match.size) {
                coroutineContext.ensureActive()
                val count = input.read(buffer, 0, minOf(buffer.size.toLong(), match.size - received).toInt())
                if (count < 0) throw EOFException()
                output.write(buffer, 0, count)
                received += count
                val now = System.nanoTime()
                if (now - lastUpdate >= 100_000_000L || received == match.size) {
                    progress(received)
                    lastUpdate = now
                }
            }
        }
        coroutineContext.ensureActive()
        return publishDownloadedTrack(temporary, match.filename)
    } finally {
        Files.deleteIfExists(temporary)
    }
}

internal fun safeDownloadedFilename(filename: String): String {
    val extension = filename.substringAfterLast('.')
    require(extension.lowercase(Locale.ROOT) in audioExtensions)
    val stem = filename.substringBeforeLast('.').map { char ->
        if (char.isISOControl() || char in "<>:\"/\\|?*") '_' else char
    }.joinToString("").take(120).trim(' ', '.').ifEmpty { "Soulseek" }
    val reserved = Regex("(?i)CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³]")
    val safeStem = if (reserved.matches(stem.substringBefore('.').trimEnd())) "_$stem" else stem
    return "$safeStem.$extension"
}

internal fun publishDownloadedTrack(temporary: Path, filename: String): Path {
    val name = safeDownloadedFilename(filename)
    val stem = name.substringBeforeLast('.')
    val extension = name.substringAfterLast('.')
    var index = 1
    while (true) {
        val suffix = if (index == 1) "" else " ($index)"
        val target = temporary.resolveSibling("$stem$suffix.$extension")
        try {
            return Files.move(temporary, target)
        } catch (_: FileAlreadyExistsException) {
            index++
        }
    }
}

private fun parseMatches(frame: ByteBuffer, token: Int, expectedUser: String): List<SoulseekMatch> {
    if (frame.int != FILE_SEARCH_RESPONSE) return emptyList()
    val compressed = ByteArray(frame.remaining()).also(frame::get)
    val bytes = InflaterInputStream(compressed.inputStream()).use { it.readAtMost(MAX_INFLATED + 1) }
    require(bytes.size <= MAX_INFLATED)
    val data = bytes.littleEndian()
    val user = data.string()
    if (data.int != token || !user.equals(expectedUser, ignoreCase = true)) return emptyList()
    val count = data.int
    require(count in 0..10_000)
    val matches = mutableListOf<SoulseekMatch>()
    repeat(count) {
        require(data.get().toInt() == 1)
        val match = SoulseekMatch(user, data.string(), data.long)
        data.string()
        val attributes = data.int
        require(attributes in 0..64 && attributes * 8 <= data.remaining())
        data.position(data.position() + attributes * 8)
        if (matches.size < MAX_MATCHES && match.size in 1..MaxDownloadSize &&
            match.filename.substringAfterLast('.', "").lowercase(Locale.ROOT) in audioExtensions
        ) matches.add(match)
    }
    return matches
}

private fun publicPeerAddress(address: InetAddress): Boolean {
    val octets = address.address
    val first = octets[0].toInt() and 255
    val second = octets[1].toInt() and 255
    return first in 1..223 && !(first == 100 && second in 64..127) &&
        !address.isLoopbackAddress && !address.isSiteLocalAddress && !address.isLinkLocalAddress
}

private fun java.io.Closeable.closeQuietly() {
    try { close() } catch (_: IOException) {}
}

private fun ByteArray.littleEndian(): ByteBuffer = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)

private fun ByteBuffer.ipv4(): InetAddress {
    val ip = ByteArray(4)
    get(ip)
    ip.reverse()
    return InetAddress.getByAddress(ip)
}

private fun ByteBuffer.string(): String {
    val size = int
    require(size in 0..minOf(16_384, remaining()))
    return ByteArray(size).also { get(it) }.decodeToString()
}

private fun InputStream.readFrame(): ByteBuffer {
    val header = readAtMost(4)
    if (header.size != 4) throw EOFException()
    val size = header.littleEndian().int
    if (size !in 1..MAX_FRAME) throw IOException()
    val payload = readAtMost(size)
    if (payload.size != size) throw EOFException()
    return payload.littleEndian()
}

private fun Socket.sendFrame(packet: Packet) {
    val bytes = packet.bytes()
    getOutputStream().write(Packet().int(bytes.size).bytes() + bytes)
}

private class Packet {
    private val buffer = ByteArrayOutputStream()

    fun byte(value: Int) = apply { buffer.write(value) }
    fun int(value: Int) = apply { repeat(4) { buffer.write(value ushr (8 * it)) } }
    fun string(value: String) = apply {
        val bytes = value.encodeToByteArray()
        int(bytes.size)
        buffer.write(bytes)
    }
    fun bytes(): ByteArray = buffer.toByteArray()
}
