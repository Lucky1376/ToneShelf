package pixelplayer.desktop.online

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import java.nio.channels.SocketChannel
import java.util.Base64

internal data class ProxyCredentials(val username: String, val password: String) {
    override fun toString() = "ProxyCredentials([redacted])"
}

@ConsistentCopyVisibility
internal data class OnlineServiceProxy private constructor(val uri: URI, val credentials: ProxyCredentials? = null) {
    private val address get() = InetSocketAddress(uri.host, uri.port)
    private val socks get() = uri.scheme.equals("socks5", ignoreCase = true)
    private val javaProxy get() = Proxy(if (socks) Proxy.Type.SOCKS else Proxy.Type.HTTP, address)

    fun socket(): Socket = SocketChannel.open().socket()

    fun connect(socket: Socket, host: String, port: Int, timeout: Int) {
        if (credentials?.password?.isEmpty() == true) throw OnlineProxyException()
        socket.connect(address, timeout)
        val previousTimeout = socket.soTimeout
        socket.soTimeout = timeout
        try {
            if (socks) connectSocks(socket, host, port) else connectHttp(socket, host, port)
        } finally {
            socket.soTimeout = previousTimeout
        }
    }

    private fun connectHttp(socket: Socket, host: String, port: Int) {
        val authority = proxyAuthority(host, port)
        val authorization = basicCredentials()?.let { "Proxy-Authorization: $it\r\n" }.orEmpty()
        socket.getOutputStream().write(
            "CONNECT $authority HTTP/1.1\r\nHost: $authority\r\n$authorization\r\n".toByteArray(Charsets.US_ASCII),
        )
        if (!Success.matches(socket.getInputStream().readProxyHeader().substringBefore("\r\n"))) throw OnlineProxyException()
    }

    private fun connectSocks(socket: Socket, host: String, port: Int) {
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        val authentication = if (credentials == null) 0.toByte() else 2.toByte()
        output.write(byteArrayOf(5, 1, authentication))
        if (!input.readNBytes(2).contentEquals(byteArrayOf(5, authentication))) throw OnlineProxyException()
        credentials?.let {
            val user = it.username.encodeToByteArray()
            val password = it.password.encodeToByteArray()
            if (user.size !in 1..255 || password.size !in 1..255) throw OnlineProxyException()
            output.write(byteArrayOf(1, user.size.toByte()) + user + byteArrayOf(password.size.toByte()) + password)
            if (!input.readNBytes(2).contentEquals(byteArrayOf(1, 0))) throw OnlineProxyException()
        }
        val target = host.removeSurrounding("[", "]").toByteArray(Charsets.US_ASCII)
        if (target.size !in 1..255) throw OnlineProxyException()
        output.write(byteArrayOf(5, 1, 0, 3, target.size.toByte()) + target + byteArrayOf((port shr 8).toByte(), port.toByte()))
        if (!input.readNBytes(3).contentEquals(byteArrayOf(5, 0, 0))) throw OnlineProxyException()
        val length = when (input.read()) {
            1 -> 4
            3 -> input.read().also { if (it <= 0) throw OnlineProxyException() }
            4 -> 16
            else -> throw OnlineProxyException()
        }
        if (input.readNBytes(length + 2).size != length + 2) throw EOFException()
    }

    fun open(uri: URI): HttpURLConnection = (uri.toURL().openConnection(javaProxy) as HttpURLConnection).apply {
        connectTimeout = 5_000
        readTimeout = 12_000
        instanceFollowRedirects = false
        if (!socks && uri.scheme == "http") basicCredentials()?.let { setRequestProperty("Proxy-Authorization", it) }
    }

    private fun basicCredentials() = credentials?.let {
        "Basic " + Base64.getEncoder().encodeToString("${it.username}:${it.password}".encodeToByteArray())
    }

    fun withCredentials(username: String, password: String) =
        copy(credentials = username.takeIf(String::isNotEmpty)?.let { ProxyCredentials(it, password) })

    companion object {
        private val Success = Regex("HTTP/1\\.[01] 200(?: .*)?")

        fun parse(value: String): OnlineServiceProxy? {
            val uri = runCatching { URI(value.trim()) }.getOrNull() ?: return null
            return uri.takeIf {
                it.scheme?.lowercase() in setOf("http", "socks5") && it.host != null && it.port in 1..65535 &&
                    it.userInfo == null && it.fragment == null && it.rawQuery == null && it.path in listOf("", "/")
            }?.let(::OnlineServiceProxy)
        }

        fun fromFields(scheme: String, host: String, port: String, login: String, password: String): OnlineServiceProxy? {
            val username = login.trim()
            if (username.isEmpty() != password.isEmpty() || (scheme == "http" && ':' in username)) return null
            if (username.any(Char::isISOControl) || password.any(Char::isISOControl) ||
                username.encodeToByteArray().size > 255 || password.encodeToByteArray().size > 255) return null
            val number = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            val endpoint = runCatching { URI(scheme, null, host.trim(), number, null, null, null) }.getOrNull() ?: return null
            return parse(endpoint.toString())?.withCredentials(username, password)
        }
    }
}

internal class OnlineProxyException : IOException()

internal fun proxyAuthority(host: String, port: Int) =
    if (':' in host && !host.startsWith("[")) "[$host]:$port" else "$host:$port"

internal fun InputStream.readProxyHeader(): String {
    val header = StringBuilder()
    while (header.length < 16_384) {
        val next = read()
        if (next < 0) throw EOFException()
        header.append(next.toChar())
        if (header.endsWith("\r\n\r\n")) return header.toString()
    }
    throw OnlineProxyException()
}
