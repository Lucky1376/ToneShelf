package org.toneshelf.data.vkmusic

/**
 * Restores direct audio links from `https://vk.com/audio_api_unavailable?extra=…`,
 * the same algorithm the vk.com web player uses (ported from the Windows client).
 */
internal object VkUrlUnmask {
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMN0PQRSTUVWXYZO123456789+/"

    fun unmask(rawUrl: String, userId: Long): String {
        if (!rawUrl.contains("audio_api_unavailable")) return rawUrl
        val extra = rawUrl.substringAfter("?extra=", "")
        val (masked, opsEncoded) = if (extra.isNotEmpty()) {
            val parts = extra.split("#")
            parts[0] to parts.getOrElse(1) { "" }
        } else {
            rawUrl.substringBefore("?extra") to ""
        }
        var value = vkBase64Decode(masked) ?: return rawUrl
        if (opsEncoded.isEmpty()) return value.takeIf { it.startsWith("http") } ?: rawUrl
        val decodedOps = vkBase64Decode(opsEncoded) ?: return rawUrl
        for (op in decodedOps.split('\t').reversed()) {
            val segments = op.split('\u000B')
            value = when (segments.first()) {
                "v" -> value.reversed()
                "s" -> shuffle(value, segments.getOrNull(1)?.toIntOrNull() ?: return rawUrl)
                "i" -> shuffle(value, (segments.getOrNull(1)?.toIntOrNull() ?: return rawUrl) xor userId.toInt())
                else -> return rawUrl
            }
        }
        return value.takeIf { it.startsWith("http") } ?: rawUrl
    }

    /** VK's custom-alphabet base64 (alphabet with shuffled O/0/N…); returns null when undecodable. */
    private fun vkBase64Decode(input: String): String? {
        if (input.isEmpty() || input.length % 4 == 1) return null
        val bytes = ByteArray(input.length)
        var written = 0
        var bits = 0
        var count = 0
        for (char in input) {
            val index = ALPHABET.indexOf(char)
            if (index < 0) continue
            bits = if (count % 4 != 0) 64 * bits + index else index
            if (count++ % 4 != 0) {
                bytes[written++] = (255 and (bits shr (-2 * count and 6))).toByte()
            }
        }
        return String(bytes, 0, written, Charsets.ISO_8859_1)
    }

    /** The `s` operation: char permutation derived from the seed. */
    private fun shuffle(value: String, seed: Int): String {
        if (value.isEmpty()) return value
        val length = value.length
        val permutation = IntArray(length)
        var state = kotlin.math.abs(seed)
        for (o in length - 1 downTo 0) {
            state = ((length * o + length) xor (state + o)) % length
            permutation[o] = state
        }
        val chars = value.toCharArray()
        for (o in 1 until length) {
            val swapWith = permutation[length - 1 - o]
            val tmp = chars[swapWith]
            chars[swapWith] = chars[o]
            chars[o] = tmp
        }
        return String(chars)
    }
}
