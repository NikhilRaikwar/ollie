package ai.ollie.app

/** Local suggestions only. Never use a phonetic match to verify a destination. */
internal object SpokenContact {
    private val sounds = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'च' to "ch", 'छ' to "ch",
        'ज' to "j", 'झ' to "jh", 'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh",
        'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n", 'ण' to "n",
        'प' to "p", 'फ' to "f", 'ब' to "b", 'भ' to "bh", 'म' to "m", 'य' to "y",
        'र' to "r", 'ल' to "l", 'व' to "v", 'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h"
    )
    private fun key(word: String) = word.map { sounds[it] ?: it.toString() }.joinToString("")
        .replace('w', 'v').replace(Regex("[aeiouअ-औािीुूृेैोौ़्]"), "").replace("sht", "st")
        .replace(Regex("([a-z])\\1+"), "$1")
    private fun words(value: String) = value.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}]+"))
        .filter { it.isNotBlank() && it !in setOf("bhai", "bhaiya", "bhaiyaa", "bhiya", "ji", "भाई", "भैया", "भईया", "जी", "sir", "madam") }

    fun rank(spoken: String, saved: String): Int {
        val asked = words(spoken)
        val name = words(saved)
        if (asked.isEmpty() || asked.size > name.size) return 0
        if (asked == name) return 4
        if (name.take(asked.size) == asked) return 3
        if (asked.zip(name).all { (a, b) -> a == b || key(a).let { it.length >= 2 && it == key(b) } }) return 2
        return if (asked.size == 1 && asked.first() in name) 1 else 0
    }
}
