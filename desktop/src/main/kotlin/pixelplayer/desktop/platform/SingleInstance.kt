package pixelplayer.desktop.platform

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel

internal sealed interface SingleInstance {
    data object Activated : SingleInstance
    data object Unreachable : SingleInstance
    data class Activation(val input: Path?)

    class Primary internal constructor(
        private val server: ServerSocket,
        private val lock: FileChannel,
        private val endpoint: Path,
        private val token: String,
    ) : SingleInstance, AutoCloseable {
        private val requests = Channel<Activation>(capacity = 32)
        val activations: ReceiveChannel<Activation> = requests

        init {
            thread(name = "ToneShelf activation", isDaemon = true) {
                while (!server.isClosed) {
                    val peer = try { server.accept() } catch (_: IOException) { break }
                    peer.use { client ->
                        runCatching {
                            client.soTimeout = 800
                            val stream = DataInputStream(client.getInputStream())
                            if (stream.readUTF() == token) {
                                val path = stream.readUTF().takeIf(String::isNotEmpty)?.let(Path::of)
                                DataOutputStream(client.getOutputStream()).writeBoolean(requests.trySend(Activation(path)).isSuccess)
                            }
                        }
                    }
                }
            }
        }

        override fun close() {
            requests.close()
            lock.use {
                server.close()
                Files.deleteIfExists(endpoint)
            }
        }
    }

    companion object {
        private val loopback = InetAddress.getLoopbackAddress()

        /** The OS releases the lock on exit or crash. A second launcher only sends an activation request. */
        fun open(profile: Path, input: Path?, allowForeground: (Int) -> Unit): SingleInstance {
            val absolute = profile.toAbsolutePath().normalize()
            val parent = Files.createDirectories(checkNotNull(absolute.parent)).toRealPath()
            val name = absolute.fileName.toString()
            val lockPath = parent.resolve(".$name.instance.lock")
            val endpoint = parent.resolve(".$name.instance")
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            do {
                val lockChannel = FileChannel.open(lockPath, CREATE, WRITE)
                val acquired = try {
                    lockChannel.tryLock() != null
                } catch (_: OverlappingFileLockException) {
                    false
                } catch (failure: IOException) {
                    lockChannel.close()
                    throw failure
                }
                if (acquired) {
                    try {
                        val server = ServerSocket(0, 8, loopback)
                        try {
                            val token = UUID.randomUUID().toString()
                            Files.writeString(endpoint, "${ProcessHandle.current().pid()} ${server.localPort} $token")
                            return Primary(server, lockChannel, endpoint, token)
                        } catch (failure: Exception) {
                            server.close()
                            throw failure
                        }
                    } catch (failure: Exception) {
                        lockChannel.close()
                        throw failure
                    }
                }
                lockChannel.close()
                if (activate(endpoint, input, allowForeground)) return Activated
                Thread.sleep(40)
            } while (System.nanoTime() < deadline)
            return Unreachable
        }

        private fun activate(endpoint: Path, input: Path?, allowForeground: (Int) -> Unit): Boolean = runCatching {
            val (pid, port, token) = Files.readString(endpoint).split(' ')
            Socket().use { socket ->
                socket.connect(InetSocketAddress(loopback, port.toInt()), 180)
                socket.soTimeout = 400
                allowForeground(pid.toInt())
                val output = DataOutputStream(socket.getOutputStream())
                output.writeUTF(token)
                output.writeUTF(input?.toAbsolutePath()?.normalize()?.toString().orEmpty())
                DataInputStream(socket.getInputStream()).readBoolean()
            }
        }.getOrDefault(false)
    }
}
