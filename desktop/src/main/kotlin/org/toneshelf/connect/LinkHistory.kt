package org.toneshelf.connect

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

internal inline fun <reified T> File.readLink(default: T): T =
    if (!isFile) default else wireJson.decodeFromString<T>(readText())

internal inline fun <reified T> File.writeLink(value: T) {
    parentFile?.mkdirs()
    val tmp = File(parentFile, name + ".new")
    tmp.writeText(wireJson.encodeToString(value))
    Files.move(tmp.toPath(),toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE)
}

internal fun LocalAudio.sha(): String = file.linkHash()

private fun File.linkHash(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val bytes = ByteArray(128*1024)
        while (true) {
            val n = input.read(bytes)
            if (n < 0) break
            digest.update(bytes,0,n)
        }
    }
    return digest.digest().hex()
}

@Serializable internal data class Imported(val track: String, val item: ListenEvent)
internal fun importedListens(root: File): List<Imported> =
    runCatching { File(root,"listens.json").readLink(emptyList<Imported>()) }.getOrDefault(emptyList())

internal fun qualified(ms: Long, duration: Long) =
    ms >= 30000L || duration > 0 && ms >= duration / 2

private val digests = ConcurrentHashMap<String, String>()
private fun File.cachedDigest(): String {
    val key = absolutePath + ":" + length() + ":" + lastModified()
    return digests.getOrPut(key) { linkHash() }
}

internal fun verifiedListen(file: File, hash: String): Boolean =
    runCatching { file.isFile && file.cachedDigest() == hash }.getOrDefault(false)

internal class LinkHistory(private val platform: LinkPlatform) {
    private val file = File(platform.root,"listens.json")
    private val lock = Any()

    suspend fun publish(peer: Peer, me: String, name: String, sizes: Set<Long>, allowed: () -> Boolean) {
        val owned = platform.history().groupBy { it.track }
        val relayed = importedListens(platform.root).groupBy { it.track }
        for (local in platform.historyTracks().distinctBy { it.id }) {
            currentCoroutineContext().ensureActive()
            if (!allowed()) break
            if (local.id !in owned && local.id !in relayed || !local.available() || local.file.length() !in sizes) continue
            val digest = runCatching { local.file.cachedDigest() }.getOrNull() ?: continue
            val rows = owned[local.id].orEmpty().map { event ->
                val key = listOf(me,digest,event.at,event.length,event.skip).joinToString("|").digest()
                ListenEvent(key,me,name,digest,event.at,event.length,event.counted,event.skip)
            } + relayed[local.id].orEmpty().map { it.item }.filter { it.hash == digest && it.source != peer.id }
            for (batch in rows.chunked(150)) {
                if (!allowed()) return
                peer.sendAwait(Packet("listens",number=local.file.length(),events=batch))
            }
        }
        if (allowed()) peer.sendAwait(Packet("synced"))
    }

    // One inventory per exchange. A cancelled sync discards its pending rows before any journal write.
    inner class Incoming(private val files: Map<Long, List<LocalAudio>>) {
        val sizes get() = files.keys
        private val entries = linkedMapOf<String, Imported>()
        fun accept(me: String, size: Long, rows: List<ListenEvent>) {
            if (rows.isEmpty() || rows.size > 150 || size <= 0) return
            val digest = rows.first().hash
            if (digest.length != 64) return
            val here = files[size]?.firstOrNull {
                it.available() && verifiedListen(it.file, digest)
            } ?: return
            val now = System.currentTimeMillis()
            for (event in rows) {
                if (event.source == me || event.source.length != 64 || event.device.length !in 1..50 ||
                    event.hash != digest || event.start !in 1..now+86400000 || event.length !in 0..604800000 ||
                    (!event.skip && event.length == 0L)) continue
                if (event.event != listOf(event.source,digest,event.start,event.length,event.skip).joinToString("|").digest()) continue
                entries[event.event] = Imported(here.id, event.copy(device=event.device.label()))
                require(entries.size <= 150_000)
            }
        }

        fun commit(allowed: () -> Boolean) {
            if (entries.isEmpty() || !allowed()) return
            synchronized(lock) {
                val store = file.readLink(emptyList<Imported>()).associateByTo(linkedMapOf()) { it.item.event }
                var changed = false
                for ((id, item) in entries) {
                    if (store[id]?.track == item.track) continue
                    store[id] = item
                    changed = true
                }
                if (changed && allowed()) file.writeLink(store.values.toList())
            }
        }
    }

    fun begin(): Incoming = Incoming(platform.historyTracks().asSequence().filter { it.available() }.groupBy { it.file.length() })
}
