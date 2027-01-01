package org.toneshelf.library

import java.text.Normalizer
import java.util.Locale

// Fold Latin accents and ё without changing й or voiced kana.
private val accents = Regex("""(?<=\p{IsLatin})\p{M}+""")
private val spaces = Regex("""\s+""")
private fun fold(value: String): String {
    val lower = value.trim().lowercase(Locale.ROOT).replace('ё', 'е')
    if (lower.all { it.code < 128 }) return lower
    return Normalizer.normalize(accents.replace(Normalizer.normalize(lower, Normalizer.Form.NFKD), ""), Normalizer.Form.NFC)
}

internal class MusicTerms(text: String) {
    private val phrase = fold(text).replace(spaces, " ")
    private val words = phrase.split(' ').distinct()
    val active get() = phrase.isNotEmpty()

    fun touches(text: String): Boolean {
        val value = fold(text)
        return words.any { it in value }
    }

    fun rank(name: String): Int {
        val title = fold(name)
        return when {
            title == phrase -> 0
            title.startsWith(phrase) -> 1
            phrase in title -> 2
            words.all { it in title } -> 3
            else -> 4
        }
    }

    fun matches(vararg fields: String): Boolean {
        if (!active) return true
        if (words.size == 1) return fields.any { phrase in fold(it) }
        val values = fields.map(::fold)
        return words.all { word -> values.any { word in it } }
    }

    // Stable buckets keep the library order within a rank. Apply the result cap after ranking.
    fun <T> ranked(items: List<T>, limit: Int = Int.MAX_VALUE, name: (T) -> String, fields: (T) -> String = { "" }): List<T> {
        if (!active) return emptyList()
        val buckets = List(5) { ArrayList<T>() }
        for (item in items) {
            val title = name(item)
            val score = rank(title)
            if (buckets[score].size < limit && (score < 4 || matches(title, fields(item)))) buckets[score].add(item)
        }
        return buckets.asSequence().flatten().take(limit).toList()
    }
}
