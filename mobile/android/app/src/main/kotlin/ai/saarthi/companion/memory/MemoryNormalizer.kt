package ai.saarthi.companion.memory

/**
 * Turns a spoken or typed name into a matching key so "Ravi", "ரவி" and "रवि" meet.
 * Steps: lowercase, Tamil/Devanagari to Latin (inherent a, pulli/virama, Hindi final schwa),
 * then a phonetic skeleton (voiced to unvoiced, aspirates dropped, long vowels shortened,
 * doubled letters collapsed). Pure Kotlin, no Android dependency.
 */
object MemoryNormalizer {
    fun normalize(raw: String): String {
        val latin = raw.lowercase().split(Regex("""\s+""")).joinToString(" ") { transliterate(it) }
        return skeleton(latin)
    }

    private fun transliterate(word: String): String {
        val out = StringBuilder()
        var inherent = false
        var devanagari = false
        for (ch in word) {
            val tamilCons = TAMIL_CONS[ch]
            val hindiCons = HINDI_CONS[ch]
            when {
                tamilCons != null || hindiCons != null -> {
                    devanagari = hindiCons != null
                    out.append(tamilCons ?: hindiCons).append('a')
                    inherent = true
                    continue
                }
                ch in SIGNS -> {
                    if (inherent) out.setLength(out.length - 1)
                    out.append(SIGNS.getValue(ch))
                }
                ch in KILLERS -> if (inherent) out.setLength(out.length - 1)
                ch in VOWELS -> out.append(VOWELS.getValue(ch))
                ch in NASALS -> out.append(NASALS.getValue(ch))
                ch == NUKTA -> continue
                else -> out.append(ch)
            }
            inherent = false
        }
        // Hindi drops the final inherent vowel: राम is "ram", not "rama".
        if (inherent && devanagari && out.length > 2) out.setLength(out.length - 1)
        return out.toString()
    }

    private fun skeleton(latin: String): String {
        var s = latin.replace(Regex("""[^a-z0-9 ]"""), "")
        s = s.replace("zh", "l").replace("ch", "s").replace("sh", "s")
            .replace(Regex("""([kgtdpbj])h"""), "$1")
        s = s.replace('g', 'k').replace('d', 't').replace('b', 'p').replace('w', 'v').replace('z', 's')
        s = s.replace("ee", "i").replace("oo", "u")
        s = s.replace(Regex("""([a-z])\1+"""), "$1")
        return s.replace(Regex("""\s+"""), " ").trim()
    }

    private const val NUKTA = '़'
    private val KILLERS = setOf('்', '्') // Tamil pulli, Devanagari virama

    private val TAMIL_CONS = mapOf(
        'க' to "k", 'ங' to "ng", 'ச' to "s", 'ஞ' to "nj", 'ட' to "t", 'ண' to "n", 'த' to "t",
        'ந' to "n", 'ப' to "p", 'ம' to "m", 'ய' to "y", 'ர' to "r", 'ல' to "l", 'வ' to "v",
        'ழ' to "l", 'ள' to "l", 'ற' to "r", 'ன' to "n", 'ஜ' to "j", 'ஷ' to "sh", 'ஸ' to "s",
        'ஹ' to "h",
    )

    private val HINDI_CONS = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "n", 'च' to "ch", 'छ' to "chh",
        'ज' to "j", 'झ' to "jh", 'ञ' to "n", 'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh",
        'ण' to "n", 'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n", 'प' to "p",
        'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m", 'य' to "y", 'र' to "r", 'ल' to "l",
        'व' to "v", 'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h",
    )

    private val VOWELS = mapOf(
        'அ' to "a", 'ஆ' to "aa", 'இ' to "i", 'ஈ' to "ii", 'உ' to "u", 'ஊ' to "uu", 'எ' to "e",
        'ஏ' to "ee", 'ஐ' to "ai", 'ஒ' to "o", 'ஓ' to "oo", 'ஔ' to "au",
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ii", 'उ' to "u", 'ऊ' to "uu", 'ऋ' to "ri",
        'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au",
    )

    private val SIGNS = mapOf(
        'ா' to "aa", 'ி' to "i", 'ீ' to "ii", 'ு' to "u", 'ூ' to "uu", 'ெ' to "e", 'ே' to "ee",
        'ை' to "ai", 'ொ' to "o", 'ோ' to "oo", 'ௌ' to "au",
        'ा' to "aa", 'ि' to "i", 'ी' to "ii", 'ु' to "u", 'ू' to "uu", 'ृ' to "ri", 'े' to "e",
        'ै' to "ai", 'ो' to "o", 'ौ' to "au",
    )

    private val NASALS = mapOf('ं' to "n", 'ँ' to "n", 'ः' to "h", 'ஃ' to "h")
}

/** Relation words a senior may say instead of a name, in EN/TA/HI (NEEDS NATIVE REVIEW). */
object AliasSeeds {
    private val BY_RELATION: Map<String, List<Pair<String, String>>> = mapOf(
        "son" to listOf(
            "son" to "en", "my son" to "en",
            "magan" to "ta", "paiyan" to "ta", "periya paiyan" to "ta", "chinna paiyan" to "ta",
            "மகன்" to "ta", "பையன்" to "ta",
            "beta" to "hi", "bete" to "hi", "बेटा" to "hi", "बेटे" to "hi",
        ),
        "daughter" to listOf(
            "daughter" to "en", "my daughter" to "en",
            "magal" to "ta", "ponnu" to "ta", "மகள்" to "ta", "பொண்ணு" to "ta",
            "beti" to "hi", "bitiya" to "hi", "बेटी" to "hi", "बिटिया" to "hi",
        ),
        "grandson" to listOf(
            "grandson" to "en", "peran" to "ta", "பேரன்" to "ta",
            "pota" to "hi", "pote" to "hi", "nati" to "hi", "पोता" to "hi", "पोते" to "hi", "नाती" to "hi",
        ),
        "granddaughter" to listOf(
            "granddaughter" to "en", "pethi" to "ta", "பேத்தி" to "ta",
            "poti" to "hi", "natin" to "hi", "पोती" to "hi", "नातिन" to "hi",
        ),
        "nephew" to listOf(
            "nephew" to "en", "marumagan" to "ta", "மருமகன்" to "ta",
            "bhatija" to "hi", "bhanja" to "hi", "भतीजा" to "hi", "भांजा" to "hi",
        ),
        "niece" to listOf(
            "niece" to "en", "marumagal" to "ta", "மருமகள்" to "ta",
            "bhatiji" to "hi", "bhanji" to "hi", "भतीजी" to "hi", "भांजी" to "hi",
        ),
        "sibling" to listOf(
            "brother" to "en", "sister" to "en",
            "anna" to "ta", "thambi" to "ta", "akka" to "ta", "thangai" to "ta",
            "அண்ணா" to "ta", "தம்பி" to "ta", "அக்கா" to "ta", "தங்கை" to "ta",
            "bhai" to "hi", "bhaiya" to "hi", "didi" to "hi", "behen" to "hi",
            "भाई" to "hi", "भैया" to "hi", "दीदी" to "hi", "बहन" to "hi",
        ),
        "spouse" to listOf(
            "husband" to "en", "wife" to "en",
            "veetukarar" to "ta", "manaivi" to "ta", "வீட்டுக்காரர்" to "ta", "மனைவி" to "ta",
            "pati" to "hi", "patni" to "hi", "पति" to "hi", "पत्नी" to "hi",
        ),
        // Maga port C18: the benchmark showed "call the doctor" found nobody.
        "doctor" to listOf(
            "doctor" to "en", "the doctor" to "en", "my doctor" to "en",
            "daktar" to "ta", "டாக்டர்" to "ta", "மருத்துவர்" to "ta",
            "doctor sahab" to "hi", "डॉक्टर" to "hi", "डाक्टर" to "hi",
        ),
    )

    val RELATIONS: Set<String> get() = BY_RELATION.keys

    fun forRelation(relation: String?): List<Pair<String, String>> = BY_RELATION[relation].orEmpty()

    /** The person's own name plus every relation word for them. */
    fun aliasesFor(name: String, relation: String?): List<Pair<String, String>> =
        listOf(name to "any") + forRelation(relation)
}
