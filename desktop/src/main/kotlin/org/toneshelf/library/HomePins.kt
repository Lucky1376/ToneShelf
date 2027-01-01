package org.toneshelf.library

import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import kotlinx.serialization.Serializable

@Serializable
data class HomePin(val kind: String, val key: String, val modified: Long, val pinned: Boolean) {
    fun valid(now: Long): Boolean =
        kind in listOf("song", "album", "playlist") && key.length == 43 &&
            key.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' } &&
            modified > 0 && modified <= now + 300_000
}

private val pinSpaces = Regex("""\s+""")
private val pinEncoder = Base64.getUrlEncoder().withoutPadding()

// Local IDs and file paths have no meaning on the other device. Neither belongs on the wire.
internal fun homeKey(kind: String, name: String, artist: String = "", duration: Long = 0): String {
    fun clean(value: String) = value.trim().lowercase(Locale.ROOT).replace('ё', 'е').replace(pinSpaces, " ")
    val text = listOf(kind, clean(name), clean(artist), ((duration + 500) / 1000).toString()).joinToString("\u0000")
    return pinEncoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))
}

internal fun List<HomePin>.isPinned(key: String) = any { it.key == key && it.pinned }

internal fun List<HomePin>.togglePin(kind: String, key: String, now: Long = System.currentTimeMillis()): List<HomePin> {
    val old = firstOrNull { it.key == key }
    val stamp = maxOf(now, (old?.modified ?: 0) + 1)
    return listOf(HomePin(kind, key, stamp, old?.pinned != true)) + filterNot { it.key == key }
}

internal fun List<HomePin>.mergePins(incoming: List<HomePin>, now: Long = System.currentTimeMillis()): List<HomePin> {
    if (incoming.size > 128 || incoming.any { !it.valid(now) }) return this
    val current = associateByTo(linkedMapOf()) { it.key }
    for (pin in incoming) {
        val old = current[pin.key]
        if (old == null || pin.modified > old.modified || (pin.modified == old.modified && !pin.pinned)) current[pin.key] = pin
    }
    return current.values.sortedWith(compareByDescending<HomePin> { it.modified }.thenBy { it.key })
}

// Skip ambiguous items in the other library instead of starting the wrong recording.
internal fun <T> List<HomePin>.matching(kind: String, entries: List<T>, key: (T) -> String): Map<String, T> {
    val wanted = filter { it.kind == kind && it.pinned }.mapTo(hashSetOf()) { it.key }
    if (wanted.isEmpty()) return emptyMap()
    val found = mutableMapOf<String, T>()
    for (entry in entries) {
        val token = key(entry)
        if (token in wanted && found.put(token, entry) != null) {
            found.remove(token)
            wanted.remove(token)
        }
    }
    return found
}
