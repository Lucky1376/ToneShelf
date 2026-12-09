package pixelplayer.desktop.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.DeflaterOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SoulseekClientTest {
    @Test
    fun `first login sends credentials and reports a rejected password`() = runBlocking {
        testServer().use { server ->
            val replies = async(Dispatchers.IO) {
                for (accepted in listOf(true, false)) {
                    server.accept().use { connected ->
                        connected.checkLogin()
                        connected.send {
                            int(1)
                            write(if (accepted) 1 else 0)
                            if (!accepted) string("INVALIDPASS")
                        }
                    }
                }
            }
            val client = SoulseekClient("127.0.0.1", server.localPort)
            client.login("tester", "password")
            val failure = assertFailsWith<SoulseekLoginRejected> { client.login("tester", "password") }
            assertEquals("INVALIDPASS", failure.reason)
            replies.await()
        }
    }

    @Test
    fun `search accepts direct and server mediated matches for the current query`() = runBlocking {
        testServer().use { server ->
            testServer().use { remotePeer ->
                val replies = async(Dispatchers.IO) {
                    server.accept().use { connected ->
                        connected.checkLogin()
                        connected.send {
                            int(1)
                            write(1)
                        }
                        val listenPort = connected.frame().let {
                            assertEquals(2, it.int)
                            it.int
                        }
                        val search = connected.frame()
                        assertEquals(26, search.int)
                        val token = search.int
                        assertTrue(token > 0)
                        assertEquals("some track", search.string())

                        val direct = InetSocketAddress("127.0.0.1", listenPort)
                        Socket().use { peer ->
                            peer.connect(direct, 2_000)
                            peer.identifyAs("direct")
                            peer.sendMatches("direct", token, "music\\song.FLAC", "cover.png")
                        }
                        Socket().use { peer ->
                            peer.connect(direct, 2_000)
                            peer.identifyAs("stale")
                            peer.sendMatches("stale", token xor 1, "wrong.mp3")
                        }
                        connected.send {
                            int(18)
                            string("indirect")
                            string("P")
                            write(byteArrayOf(1, 0, 0, 127))
                            int(remotePeer.localPort)
                            int(891)
                        }
                        remotePeer.accept().use { peer ->
                            peer.soTimeout = 2_000
                            val pierce = peer.frame()
                            assertEquals(0, pierce.get().toInt())
                            assertEquals(891, pierce.int)
                            peer.sendMatches("indirect", token, "album\\another.mp3")
                        }
                        val closed = try {
                            connected.getInputStream().read() == -1
                        } catch (_: SocketException) {
                            true
                        }
                        assertTrue(closed)
                    }
                }
                val client = SoulseekClient("127.0.0.1", server.localPort, searchMillis = 2_000,
                    allowPeerAddress = InetAddress::isLoopbackAddress)
                val matches = client.search("tester", "password", "some track")
                assertEquals(mapOf("direct" to "song.FLAC", "indirect" to "another.mp3"),
                    matches.associate { it.user to it.filename })
                replies.await()
            }
        }
    }

    @Test
    fun `proxied Soulseek search uses HTTP tunnels for the server and peer`() = proxiedSearch("http")

    @Test
    fun `proxied Soulseek search uses SOCKS5 for the server and peer`() = proxiedSearch("socks5")

    @Test
    fun `proxied Soulseek search authenticates HTTP tunnels`() = proxiedSearch("http", authenticated = true)

    @Test
    fun `proxied Soulseek search authenticates SOCKS5 tunnels`() = proxiedSearch("socks5", authenticated = true)

    private fun proxiedSearch(scheme: String, authenticated: Boolean = false) = runBlocking {
        testServer().use { proxyServer ->
            val proxy = OnlineServiceProxy.fromFields(scheme, "127.0.0.1", proxyServer.localPort.toString(),
                if (authenticated) "tester" else "", if (authenticated) "proxy-password" else "")!!
            val requests = async(Dispatchers.IO) {
                proxyServer.accept().use { central ->
                    central.acceptTunnel(scheme, "soulseek.invalid", 2242, authenticated)
                    central.checkLogin()
                    central.send {
                        int(1)
                        write(1)
                    }
                    val port = central.frame()
                    assertEquals(2, port.int)
                    assertEquals(0, port.int)
                    val query = central.frame()
                    assertEquals(26, query.int)
                    val searchToken = query.int
                    assertEquals("test query", query.string())
                    central.send {
                        int(18)
                        string("Peer")
                        string("P")
                        write(byteArrayOf(1, 0, 0, 127))
                        int(4567)
                        int(78)
                    }
                    proxyServer.accept().use { peer ->
                        peer.acceptTunnel(scheme, "127.0.0.1", 4567, authenticated)
                        val hello = peer.frame()
                        assertEquals(0, hello.get().toInt())
                        assertEquals(78, hello.int)
                        peer.sendMatches("Peer", searchToken, "tracks\\match.flac")
                    }
                    try {
                        assertEquals(-1, central.getInputStream().read())
                    } catch (_: SocketException) {}
                }
            }
            val client = SoulseekClient("soulseek.invalid", searchMillis = 2_000,
                allowPeerAddress = InetAddress::isLoopbackAddress, proxy = proxy)
            assertEquals("match.flac", client.search("tester", "password", "test query").single().filename)
            requests.await()
        }
    }

    private fun Socket.acceptTunnel(scheme: String, host: String, port: Int, authenticated: Boolean) {
        soTimeout = 5_000
        val input = getInputStream()
        if (scheme == "http") {
            val header = StringBuilder()
            while (!header.endsWith("\r\n\r\n") && header.length < 32768) {
                val next = input.read()
                assertTrue(next >= 0)
                header.append(next.toChar())
            }
            assertEquals("CONNECT $host:$port HTTP/1.1", header.toString().substringBefore("\r\n"))
            assertEquals(authenticated, header.contains("Proxy-Authorization: Basic dGVzdGVyOnByb3h5LXBhc3N3b3Jk"))
            getOutputStream().write("HTTP/1.1 200 Connection established\r\n\r\n".encodeToByteArray())
        } else {
            assertEquals(5, input.read())
            val method = if (authenticated) 2.toByte() else 0.toByte()
            assertTrue(method in input.readNBytes(input.read()))
            getOutputStream().write(byteArrayOf(5, method))
            if (authenticated) {
                assertEquals(1, input.read())
                assertEquals("tester", input.readNBytes(input.read()).decodeToString())
                assertEquals("proxy-password", input.readNBytes(input.read()).decodeToString())
                getOutputStream().write(byteArrayOf(1, 0))
            }
            assertContentEquals(byteArrayOf(5, 1, 0), input.readNBytes(3))
            val domain = when (input.read()) {
                1 -> input.readNBytes(4).joinToString(".") { (it.toInt() and 255).toString() }
                3 -> input.readNBytes(input.read()).decodeToString()
                else -> error("Unexpected SOCKS5 destination")
            }
            assertEquals(host, domain)
            assertEquals(port, (input.read() shl 8) or input.read())
            getOutputStream().write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0, 0))
        }
    }

    @Test
    fun `download preserves an existing file and receives bytes on a direct connection`() = downloadFixture(indirect = false)

    @Test
    fun `download accepts the server mediated control and file connections`() = downloadFixture(indirect = true)

    @Test
    fun `an interrupted download does not publish an incomplete track`() = downloadFixture(indirect = false, truncated = true)

    private fun downloadFixture(indirect: Boolean, truncated: Boolean = false) = runBlocking {
        val directory = Files.createTempDirectory("toneshelf-soulseek-test-")
        val original = directory.resolve("track.flac")
        Files.writeString(original, "original")
        try {
            testServer().use { server ->
                testServer().use { remotePeer ->
                    val content = "fixture payload".encodeToByteArray()
                    val path = "Music\\track.flac"
                    val match = SoulseekMatch("sender", path, content.size.toLong())
                    val replies = async(Dispatchers.IO) {
                        server.accept().use { connected ->
                            connected.checkLogin()
                            connected.send {
                                int(1)
                                write(1)
                            }
                            val listenPort = connected.frame().let {
                                assertEquals(2, it.int)
                                it.int
                            }
                            val addressRequest = connected.frame()
                            assertEquals(3, addressRequest.int)
                            assertEquals(match.user, addressRequest.string())
                            connected.send {
                                int(3)
                                string(match.user)
                                write(byteArrayOf(1, 0, 0, 127))
                                int(if (indirect) 0 else remotePeer.localPort)
                            }
                            val address = InetSocketAddress("127.0.0.1", listenPort)
                            val control = if (indirect) {
                                val reverse = connected.frame()
                                assertEquals(18, reverse.int)
                                val reverseToken = reverse.int
                                assertEquals(match.user, reverse.string())
                                assertEquals("P", reverse.string())
                                Socket().apply {
                                    connect(address, 2_000)
                                    send {
                                        write(0)
                                        int(reverseToken)
                                    }
                                }
                            } else remotePeer.accept().apply {
                                soTimeout = 2_000
                                val init = frame()
                                assertEquals(1, init.get().toInt())
                                assertEquals("tester", init.string())
                                assertEquals("P", init.string())
                            }
                            control.use { peer ->
                                peer.soTimeout = 3_000
                                val queue = peer.frame()
                                assertEquals(43, queue.int)
                                assertEquals(path, queue.string())
                                peer.send {
                                    int(40)
                                    int(1)
                                    int(3456)
                                    string(path)
                                    int(content.size)
                                    int(0)
                                }
                                val response = peer.frame()
                                assertEquals(41, response.int)
                                assertEquals(3456, response.int)
                                assertEquals(1, response.get().toInt())
                            }
                            val transfer = if (indirect) {
                                connected.send {
                                    int(18)
                                    string(match.user)
                                    string("F")
                                    write(byteArrayOf(1, 0, 0, 127))
                                    int(remotePeer.localPort)
                                    int(2345)
                                }
                                remotePeer.accept().apply {
                                    soTimeout = 3_000
                                    val pierce = frame()
                                    assertEquals(0, pierce.get().toInt())
                                    assertEquals(2345, pierce.int)
                                }
                            } else Socket().apply {
                                connect(address, 2_000)
                                identifyAs(match.user, "F")
                            }
                            transfer.use { file ->
                                file.soTimeout = 3_000
                                file.getOutputStream().write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(3456).array())
                                assertContentEquals(ByteArray(8), file.getInputStream().readNBytes(8))
                                file.getOutputStream().write(content, 0, if (truncated) 3 else content.size)
                            }
                        }
                    }
                    val client = SoulseekClient("127.0.0.1", server.localPort, allowPeerAddress = InetAddress::isLoopbackAddress)
                    if (truncated) {
                        assertFailsWith<java.io.IOException> { client.download("tester", "password", match, directory) {} }
                    } else {
                        val file = client.download("tester", "password", match, directory) {}
                        assertEquals(directory.resolve("track (2).flac").toRealPath(), file)
                        assertContentEquals(content, Files.readAllBytes(file))
                    }
                    replies.await()
                    assertEquals("original", Files.readString(original))
                    Files.list(directory).use { files ->
                        assertEquals(if (truncated) 1L else 2L, files.count())
                    }
                }
            }
        } finally {
            Files.list(directory).use { files -> files.forEach { Files.deleteIfExists(it) } }
            Files.deleteIfExists(directory)
        }
        Unit
    }

    private fun testServer() = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 5_000 }

    private fun Socket.checkLogin() {
        soTimeout = 6_000
        val packet = frame()
        assertEquals(1, packet.int)
        assertEquals("tester", packet.string())
        assertEquals("password", packet.string())
        assertEquals(177, packet.int)
        assertEquals("ed587b7e3f0dd7fcb43a73284f2e45fb", packet.string())
        assertEquals(1, packet.int)
    }

    private fun Socket.identifyAs(user: String, type: String = "P") = send {
        write(1)
        string(user)
        string(type)
        int(0)
    }

    private fun Socket.sendMatches(user: String, token: Int, vararg paths: String) {
        val payload = ByteArrayOutputStream().apply {
            string(user)
            int(token)
            int(paths.size)
            for (path in paths) {
                write(1)
                string(path)
                int(900_000)
                int(0)
                string(path.substringAfterLast('.'))
                int(1)
                int(1)
                int(180)
            }
        }
        val compressed = ByteArrayOutputStream()
        DeflaterOutputStream(compressed).use { it.write(payload.toByteArray()) }
        send {
            int(9)
            write(compressed.toByteArray())
        }
    }

    private fun Socket.send(fill: ByteArrayOutputStream.() -> Unit) {
        val payload = ByteArrayOutputStream().apply(fill).toByteArray()
        getOutputStream().write(ByteArrayOutputStream().apply {
            int(payload.size)
            write(payload)
        }.toByteArray())
    }

    private fun Socket.frame(): ByteBuffer {
        val input = getInputStream()
        val length = ByteBuffer.wrap(input.readNBytes(4)).order(ByteOrder.LITTLE_ENDIAN).int
        return ByteBuffer.wrap(input.readNBytes(length)).order(ByteOrder.LITTLE_ENDIAN)
    }

    private fun ByteArrayOutputStream.string(value: String) {
        val bytes = value.encodeToByteArray()
        int(bytes.size)
        write(bytes)
    }

    private fun ByteArrayOutputStream.int(value: Int) {
        write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array())
    }

    private fun ByteBuffer.string() = ByteArray(int).also { get(it) }.decodeToString()
}
