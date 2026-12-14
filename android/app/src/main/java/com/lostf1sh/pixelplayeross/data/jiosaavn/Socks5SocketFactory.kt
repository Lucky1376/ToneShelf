package com.lostf1sh.pixelplayeross.data.jiosaavn

import okhttp3.Dns
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import javax.net.SocketFactory

/** Opens a SOCKS5 tunnel that leaves HTTP and TLS handling to OkHttp. */
internal class Socks5SocketFactory(
    private val proxy: InetSocketAddress,
    private val username: ByteArray,
    private val password: ByteArray,
) : SocketFactory() {
    // OkHttp resolves a direct route before creating the socket. Keep the requested host
    // on that route so the SOCKS server can resolve it during CONNECT.
    val proxyDns = Dns { hostname ->
        listOf(InetAddress.getByAddress(hostname, byteArrayOf(0, 0, 0, 0)))
    }

    override fun createSocket(): Socket = TunnelSocket()

    override fun createSocket(host: String, port: Int): Socket =
        connected(host, port, null)

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        connected(host, port, InetSocketAddress(localHost, localPort))

    override fun createSocket(host: InetAddress, port: Int): Socket =
        connected(host.hostName, port, null)

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
        connected(address.hostName, port, InetSocketAddress(localAddress, localPort))

    private fun connected(host: String, port: Int, local: InetSocketAddress?): Socket =
        createSocket().apply {
            if (local != null) bind(local)
            connect(InetSocketAddress.createUnresolved(host, port), 8_000)
        }

    private inner class TunnelSocket : Socket(Proxy.NO_PROXY) {
        override fun connect(endpoint: SocketAddress) = connect(endpoint, 8_000)

        override fun connect(endpoint: SocketAddress, timeout: Int) {
            val remote = endpoint as? InetSocketAddress ?: throw IOException("Invalid SOCKS5 destination")
            val domain = remote.hostString.toByteArray(Charsets.US_ASCII)
            if (domain.size !in 1..255) throw IOException("Invalid SOCKS5 destination name")
            val configuredTimeout = soTimeout
            val auth = if (username.isEmpty()) 0 else 2
            try {
                super.connect(proxy, timeout)
                soTimeout = timeout.takeIf { it > 0 } ?: 8_000
                val output = getOutputStream()
                val input = DataInputStream(getInputStream())
                output.write(byteArrayOf(5, 1, auth.toByte()))
                if (input.readUnsignedByte() != 5 || input.readUnsignedByte() != auth) {
                    throw IOException("SOCKS5 authentication method rejected")
                }
                if (auth == 2) {
                    output.write(byteArrayOf(1, username.size.toByte()) + username +
                        byteArrayOf(password.size.toByte()) + password)
                    if (input.readUnsignedByte() != 1 || input.readUnsignedByte() != 0) {
                        throw IOException("SOCKS5 authentication failed")
                    }
                }
                output.write(byteArrayOf(5, 1, 0, 3, domain.size.toByte()) + domain +
                    byteArrayOf((remote.port ushr 8).toByte(), remote.port.toByte()))
                if (input.readUnsignedByte() != 5 || input.readUnsignedByte() != 0 || input.readUnsignedByte() != 0) {
                    throw IOException("SOCKS5 connection rejected")
                }
                val addressSize = when (input.readUnsignedByte()) {
                    1 -> 4
                    3 -> input.readUnsignedByte()
                    4 -> 16
                    else -> throw IOException("Invalid SOCKS5 response")
                }
                input.readFully(ByteArray(addressSize + 2))
                soTimeout = configuredTimeout
            } catch (error: IOException) {
                try { close() } catch (_: IOException) { }
                throw error
            }
        }
    }
}
