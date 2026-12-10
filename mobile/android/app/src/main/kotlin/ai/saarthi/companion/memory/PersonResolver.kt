package ai.saarthi.companion.memory

/** What "call my son" resolved to. Null from [PersonResolver.resolve] means "not mine, pass it on". */
sealed class Resolution {
    abstract val whatsapp: Boolean

    data class Resolved(val person: Person, val phone: String, override val whatsapp: Boolean) : Resolution()
    data class NoNumber(val person: Person, override val whatsapp: Boolean) : Resolution()
    data class Ambiguous(val first: Person, val second: Person, override val whatsapp: Boolean) : Resolution()
}

/**
 * Matches a call request ("call my son", "magan-ukku call pannu", "बेटे को फोन करो") against
 * remembered people. Runs on the phone only. Never places a call: the caller opens the dialer.
 */
object PersonResolver {
    private val CALL_WORDS = listOf(
        "call", "phone", "ring", "dial", "kupidu", "koopidu", "lagao",
        "கூப்பிடு", "கால்", "போன்", "फोन", "फ़ोन", "कॉल", "लगाओ",
    ).map(MemoryNormalizer::normalize).distinct()

    private val WHATSAPP = Regex("""whats\s?app|watsapp|வாட்ஸ்\s?அப்|வாட்ஸ்அப்|व्हाट्सएप|वॉट्सऐप""")

    /** Case endings that may follow a name or relation word: -ukku, -kku, -ko, -ai, -kitta, -ji. */
    private val SUFFIXES = listOf("uku", "ku", "ko", "ki", "ke", "ka", "ai", "kita", "ta", "ji", "e", "a", "u")
        .map(MemoryNormalizer::normalize)
        .toSet()

    private const val MIN_PREFIX = 3

    fun isCallRequest(utterance: String): Boolean {
        val tokens = tokens(utterance)
        return tokens.any { t -> CALL_WORDS.any { tokenMatches(t, it) } }
    }

    fun resolve(utterance: String, people: List<Person>): Resolution? {
        if (!isCallRequest(utterance)) return null
        val tokens = tokens(utterance)
        val whatsapp = WHATSAPP.containsMatchIn(utterance.lowercase())
        val matched = people.filter { p -> p.aliases.any { matches(tokens, it.normalized) } }
        return when {
            matched.isEmpty() -> null
            matched.size > 1 -> Resolution.Ambiguous(matched[0], matched[1], whatsapp)
            else -> {
                val person = matched.single()
                val phone = person.phone
                if (phone == null) Resolution.NoNumber(person, whatsapp)
                else Resolution.Resolved(person, phone, whatsapp)
            }
        }
    }

    private fun tokens(utterance: String) =
        MemoryNormalizer.normalize(utterance).split(' ').filter { it.isNotEmpty() }

    private fun matches(tokens: List<String>, alias: String): Boolean {
        val parts = alias.split(' ').filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.size > tokens.size) return false
        return (0..tokens.size - parts.size).any { start ->
            parts.indices.all { i ->
                val token = tokens[start + i]
                // Only the last word may carry a case ending ("periya paiyan-ukku").
                if (i == parts.lastIndex) tokenMatches(token, parts[i]) else token == parts[i]
            }
        }
    }

    private fun tokenMatches(token: String, word: String): Boolean {
        if (token == word) return true
        if (word.length < MIN_PREFIX || !token.startsWith(word)) return false
        return token.removePrefix(word) in SUFFIXES
    }
}
