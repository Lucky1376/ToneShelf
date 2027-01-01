package org.toneshelf.connect

import java.io.*
import java.net.*
import java.security.*
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import javax.net.ssl.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.encodeToString

internal fun localAddresses(): List<Inet4Address> = runCatching {
    NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
        // Linux port: check this Windows-tested priority with Linux bridges, VPNs and multiple LAN interfaces.
        .sortedBy { nic ->
            val name = (nic.name + " " + nic.displayName).lowercase()
            when {
                listOf("virtual", "vethernet", "docker", "vbox", "vmware", "wsl").any(name::contains) -> 2
                nic.isVirtual || listOf("tailscale", "hamachi", "tun", "vpn").any(name::contains) -> 1
                else -> 0
            }
        }
        .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>()
        .filter { it.isSiteLocalAddress || it.isLinkLocalAddress || it.address[0].toInt() == 25 ||
            (it.address[0].toInt() == 100 && (it.address[1].toInt() and 255) in 64..127) }
}.getOrDefault(emptyList())

internal fun InetAddress.isLan(): Boolean {
    if (this !is Inet4Address || isAnyLocalAddress || isMulticastAddress) return false
    return isLoopbackAddress || isSiteLocalAddress || isLinkLocalAddress ||
        (address[0].toInt() == 100 && (address[1].toInt() and 255) in 64..127) ||
        (address[0].toInt() == 25 && localAddresses().any { it.address[0].toInt() == 25 })
}

internal fun lanEndpoint(raw: String): InetSocketAddress {
    val value = raw.trim()
    val address = when {
        value.startsWith("toneshelf://room/") -> value.removePrefix("toneshelf://room/")
        value.startsWith("toneshelf://pair/") -> value.removePrefix("toneshelf://pair/")
        else -> value
    }
    val text = if (':' in address) address else "$address:$LAN_PORT"
    require(text.matches(Regex("""(?:[0-9]{1,3}\.){3}[0-9]{1,3}:[0-9]{1,5}""")))
    val ip = text.substringBefore(':').split('.').map { it.toInt().also { n -> require(n in 0..255) }.toByte() }
    val host = InetAddress.getByAddress(ip.toByteArray())
    require(host.isLan() && ip.last() != (-1).toByte())
    return InetSocketAddress(host,text.substringAfter(':').toInt().also { require(it in 1024..65535) })
}

internal data class Invitation(val room: Boolean, val address: String)

internal fun invitation(raw: String): Invitation? {
    if (raw.length > 100) return null
    val room = when {
        raw.startsWith("toneshelf://room/") -> true
        raw.startsWith("toneshelf://pair/") -> false
        else -> return null
    }
    val address = raw.substringAfterLast('/')
    val endpoint = runCatching { lanEndpoint(raw) }.getOrNull() ?: return null
    if (address != endpoint.address.hostAddress + ":" + endpoint.port) return null
    return Invitation(room, address)
}

internal class Identity(private val entry: KeyStore.PrivateKeyEntry) {
    val id = fingerprint(entry.certificate as X509Certificate)
    private fun fingerprint(cert: X509Certificate) =
        MessageDigest.getInstance("SHA-256").digest(cert.publicKey.encoded).hex()

    // TLS proves possession. LinkHub grants no capabilities until both people compare codes or a saved pin matches.
    private val verifier = object : X509TrustManager {
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) = verify(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) = verify(chain)
        private fun verify(chain: Array<out X509Certificate>) {
            val cert = chain.single()
            cert.checkValidity()
            require(cert.publicKey.algorithm == "EC" && fingerprint(cert) != id)
            cert.verify(cert.publicKey)
        }
    }
    private val keys = object : X509ExtendedKeyManager() {
        override fun getPrivateKey(alias: String?) = entry.privateKey
        override fun getCertificateChain(alias: String?) = arrayOf(entry.certificate as X509Certificate)
        override fun getClientAliases(type: String?, issuers: Array<out Principal>?) = arrayOf("link")
        override fun getServerAliases(type: String?, issuers: Array<out Principal>?) = arrayOf("link")
        override fun chooseClientAlias(types: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) =
            "link".takeIf { types?.contains("EC") == true }
        override fun chooseServerAlias(type: String?, issuers: Array<out Principal>?, socket: Socket?) =
            "link".takeIf { type == "EC" }
    }
    private val context = SSLContext.getInstance("TLS").apply {
        init(arrayOf(keys), arrayOf(verifier), SecureRandom())
    }
    fun listen() = (context.serverSocketFactory.createServerSocket() as SSLServerSocket).apply {
        needClientAuth = true
        enabledProtocols = arrayOf("TLSv1.3")
        try { bind(InetSocketAddress(LAN_PORT), 12) }
        catch (_: BindException) { bind(InetSocketAddress(0), 12) }
    }
    fun connect(address: String) = (context.socketFactory.createSocket() as SSLSocket).apply {
        enabledProtocols = arrayOf("TLSv1.3")
        try { connect(lanEndpoint(address), 4500) } catch (e: Exception) { close(); throw e }
    }
    fun identify(socket: SSLSocket): String {
        socket.soTimeout = 8000
        socket.tcpNoDelay = true
        socket.startHandshake()
        return fingerprint(socket.session.peerCertificates.single() as X509Certificate)
    }
}

private data class Frame(val msg: Packet, val data: ByteArray? = null)
private const val MAX_FRAME = 1_048_576
internal class Peer(
    val socket: SSLSocket, val id: String, val incoming: Boolean, val room: Boolean,
    val name: String, val avatar: Int, val address: String,
) : Closeable {
    private val outgoing = Channel<Frame>(24)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<ByteArray>>()
    private val slots = Semaphore(6)
    @Volatile var admitted = false
    @Volatile var watching = false
    @Volatile var mirror = false
    var syncJob: Job? = null
    @Volatile var history: LinkHistory.Incoming? = null
    var lastNow: Playback? = null
    var lastPing = 0L
    var lag = 0L
    var sentAt = 0L
    val offered = ConcurrentHashMap<String, LocalAudio>()
    val seen = LinkedHashSet<String>()

    fun send(message: Packet, bytes: ByteArray? = null) {
        if (!outgoing.trySend(Frame(message,bytes)).isSuccess) close()
    }
    suspend fun sendAwait(message: Packet) { outgoing.send(Frame(message)) }
    suspend fun fetch(key: String, offset: Long): ByteArray {
        val token = newToken()
        val result = CompletableDeferred<ByteArray>()
        pending[token] = result
        try {
            send(Packet("part", id=token, key=key, number=offset))
            return withTimeout(12_000) { result.await() }.also { require(it.isNotEmpty()) }
        } finally { pending.remove(token) }
    }
    fun respond(scope: CoroutineScope, request: Packet, read: suspend () -> ByteArray) {
        if (!slots.tryAcquire()) return send(Packet("data",id=request.id),ByteArray(0))
        scope.launch(Dispatchers.IO) {
            try {
                val data = runCatching { read() }.getOrNull() ?: ByteArray(0)
                send(Packet("data",id=request.id),data)
            } finally { slots.release() }
        }
    }
    suspend fun pump(input: DataInputStream, output: DataOutputStream, receive: suspend (Packet) -> Unit) = coroutineScope {
        val sender = launch(Dispatchers.IO) {
            try { for (frame in outgoing) output.writeFrame(frame.msg, frame.data) }
            finally { close() }
        }
        try {
            socket.soTimeout = 28_000
            var start = System.nanoTime()
            var count = 0
            while (isActive) {
                val m = input.readFrame()
                if (System.nanoTime() - start > 1_000_000_000L) { start = System.nanoTime(); count = 0 }
                require(++count <= 512 && m.key.length <= 128 && m.id.length <= 128 && m.text.length <= 1024)
                if (m.type == "data") {
                    val size = input.readInt()
                    require(admitted && size in 0..BLOCK)
                    val block = ByteArray(size).also(input::readFully)
                    pending[m.id]?.complete(block)
                } else receive(m)
            }
        } finally {
            close()
            sender.cancel()
        }
    }
    override fun close() {
        admitted = false
        syncJob?.cancel()
        outgoing.close()
        pending.values.forEach { it.completeExceptionally(EOFException()) }
        runCatching { socket.close() }
    }
}
internal fun DataInputStream.readFrame(): Packet {
    val n = readInt()
    require(n in 2..MAX_FRAME)
    return wireJson.decodeFromString<Packet>(ByteArray(n).also(::readFully).decodeToString(throwOnInvalidSequence=true))
}
internal fun DataOutputStream.writeFrame(m: Packet, data: ByteArray? = null) {
    val bytes = wireJson.encodeToString(m).toByteArray()
    require(bytes.size in 2..MAX_FRAME)
    writeInt(bytes.size)
    write(bytes)
    if (data != null) {
        require(data.size <= BLOCK)
        writeInt(data.size)
        write(data)
    }
    flush()
}

internal class Discovery(scope: CoroutineScope, private val port: Int, private val id: String,
    private val announce: () -> Pair<String,Boolean>?, private val found: (Nearby) -> Unit,
) : Closeable {
    private val group = InetAddress.getByName("239.255.84.83")
    private val receiver = MulticastSocket(null).apply {
        reuseAddress = true
        bind(InetSocketAddress(LAN_PORT))
        timeToLive = 1
        soTimeout = 1500
    }
    private val job = scope.launch(Dispatchers.IO) {
        var next = 0L
        var members = emptyList<NetworkInterface>()
        val bytes = ByteArray(768)
        while (isActive && !receiver.isClosed) {
            val now = System.nanoTime()
            if (now >= next) {
                next = now + 3_000_000_000L
                val current = localAddresses().mapNotNull { NetworkInterface.getByInetAddress(it) }.distinct()
                for (nic in current - members.toSet()) runCatching {
                    receiver.joinGroup(InetSocketAddress(group,LAN_PORT),nic)
                }
                members = current
                announce()?.let { (name,room) ->
                    val payload = wireJson.encodeToString(Packet(LINK_VERSION,id=id,text=name.label(),number=port.toLong(),flag=room)).toByteArray()
                    for (nic in members) runCatching {
                        receiver.networkInterface = nic
                        receiver.send(DatagramPacket(payload,payload.size,group,LAN_PORT))
                    }
                }
            }
            val datagram = DatagramPacket(bytes,bytes.size)
            try {
                receiver.receive(datagram)
                if (!datagram.address.isLan()) continue
                val p = wireJson.decodeFromString<Packet>(String(bytes,0,datagram.length, Charsets.UTF_8))
                if (p.type != LINK_VERSION || p.id == id || p.id.length != 64 || p.number !in 1024..65535) continue
                val ip = datagram.address.hostAddress ?: continue
                found(Nearby(p.text.label(),ip + ":" + p.number, p.flag,System.nanoTime(),p.id))
            } catch (_: SocketTimeoutException) {
            } catch (_: Exception) { if (receiver.isClosed) break }
        }
    }
    override fun close() { receiver.close(); job.cancel() }
}
