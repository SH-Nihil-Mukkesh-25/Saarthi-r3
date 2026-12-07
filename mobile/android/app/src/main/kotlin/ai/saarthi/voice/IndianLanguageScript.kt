package ai.saarthi.voice

import java.util.Locale

/**
 * Unicode script-aware language verification for TTS and captions.
 * Prevents romanized/Tanglish/Hinglish text from being sent to a non-Latin TTS locale,
 * while preserving code-switched Indic text ("amount यहाँ भरिए" -> hi-IN).
 */
object IndianLanguageScript {

    const val DEFAULT = "en-IN"

    val SUPPORTED = linkedSetOf(
        "en-IN", "hi-IN", "ta-IN", "te-IN", "kn-IN",
        "ml-IN", "mr-IN", "bn-IN", "gu-IN", "pa-IN",
    )

    private val NATIVE_NAME = mapOf(
        "en-IN" to "English",
        "hi-IN" to "हिन्दी",
        "ta-IN" to "தமிழ்",
        "te-IN" to "తెలుగు",
        "kn-IN" to "ಕನ್ನಡ",
        "ml-IN" to "മലയാളം",
        "mr-IN" to "मराठी",
        "bn-IN" to "বাংলা",
        "gu-IN" to "ગુજરાતી",
        "pa-IN" to "ਪੰਜਾਬੀ",
    )

    private val SCRIPT = mapOf(
        "en-IN" to Character.UnicodeScript.LATIN,
        "hi-IN" to Character.UnicodeScript.DEVANAGARI,
        "mr-IN" to Character.UnicodeScript.DEVANAGARI,
        "ta-IN" to Character.UnicodeScript.TAMIL,
        "te-IN" to Character.UnicodeScript.TELUGU,
        "kn-IN" to Character.UnicodeScript.KANNADA,
        "ml-IN" to Character.UnicodeScript.MALAYALAM,
        "bn-IN" to Character.UnicodeScript.BENGALI,
        "gu-IN" to Character.UnicodeScript.GUJARATI,
        "pa-IN" to Character.UnicodeScript.GURMUKHI,
    )

    private val CODE_FOR_SCRIPT: Map<Character.UnicodeScript, String> = mapOf(
        Character.UnicodeScript.LATIN to "en-IN",
        Character.UnicodeScript.DEVANAGARI to "hi-IN",
        Character.UnicodeScript.TAMIL to "ta-IN",
        Character.UnicodeScript.TELUGU to "te-IN",
        Character.UnicodeScript.KANNADA to "kn-IN",
        Character.UnicodeScript.MALAYALAM to "ml-IN",
        Character.UnicodeScript.BENGALI to "bn-IN",
        Character.UnicodeScript.GUJARATI to "gu-IN",
        Character.UnicodeScript.GURMUKHI to "pa-IN",
    )

    fun normalize(code: String?): String {
        val raw = code?.trim()?.replace('_', '-') ?: return DEFAULT
        if (raw.isEmpty()) return DEFAULT
        if (raw.equals("ta_mixed", ignoreCase = true) || raw.equals("ta-mixed", ignoreCase = true)) {
            return "ta-IN"
        }
        SUPPORTED.firstOrNull { it.equals(raw, ignoreCase = true) }?.let { return it }
        val base = raw.substringBefore('-').lowercase()
        return SUPPORTED.firstOrNull { it.substringBefore('-') == base } ?: DEFAULT
    }

    fun nativeName(code: String): String = NATIVE_NAME[normalize(code)] ?: code

    /**
     * Counts every character of each Unicode script (including combining vowel signs/matras
     * so Devanagari/Tamil strings are never undercounted).
     */
    fun scriptsIn(text: String): Map<Character.UnicodeScript, Int> {
        val counts = HashMap<Character.UnicodeScript, Int>()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            val script = runCatching { Character.UnicodeScript.of(cp) }.getOrNull() ?: continue
            if (script == Character.UnicodeScript.COMMON ||
                script == Character.UnicodeScript.UNKNOWN ||
                script == Character.UnicodeScript.INHERITED
            ) continue
            counts[script] = (counts[script] ?: 0) + 1
        }
        return counts
    }

    /**
     * Presence-not-majority reconciliation:
     * - If the claimed script appears anywhere in [text], keep it (supports code-switching).
     * - Else if another Indic script appears, use that Indic script's language code.
     * - Else fall back to en-IN (so romanized text is spoken cleanly).
     */
    fun reconcile(text: String, claimed: String?): String {
        val claim = normalize(claimed)
        val present = scriptsIn(text)
        if (present.isEmpty()) return claim

        SCRIPT[claim]?.let { expected ->
            if (present.containsKey(expected)) return claim
        }

        val indic = present.entries
            .filter { it.key != Character.UnicodeScript.LATIN }
            .maxByOrNull { it.value }
            ?.key
        if (indic != null) {
            CODE_FOR_SCRIPT[indic]?.let { return it }
        }
        return DEFAULT
    }

    fun safeTtsLocale(text: String, claimed: Locale): Locale {
        val reconciled = reconcile(text, claimed.toLanguageTag())
        val parts = reconciled.split('-')
        return if (parts.size >= 2) Locale(parts[0], parts[1]) else Locale(reconciled)
    }

    private val TAMIL_LOANWORDS: List<Pair<Regex, String>> = listOf(
        "WhatsApp Business" to "வாட்ஸ்அப் பிசினஸ்",
        "YouTube Music" to "யூடியூப் மியூசிக்",
        "Font size" to "ஃபான்ட் சைஸ்",
        "Dark mode" to "டார்க் மோட்",
        "Notifications" to "நோட்டிஃபிகேஷன்ஸ்",
        "Notification" to "நோட்டிஃபிகேஷன்",
        "WhatsApp" to "வாட்ஸ்அப்",
        "YouTube" to "யூடியூப்",
        "Settings" to "செட்டிங்ஸ்",
        "Setting" to "செட்டிங்",
        "Bluetooth" to "புளூடூத்",
        "Wi-Fi" to "வைஃபை",
        "WiFi" to "வைஃபை",
        "Battery" to "பேட்டரி",
        "Camera" to "கேமரா",
        "Chrome" to "குரோம்",
        "Alarm" to "அலாரம்",
        "Clock" to "கிளாக்",
        "Phone" to "ஃபோன்",
        "OTP" to "ஓடிபி",
        "PIN" to "பின்",
    ).map { (latin, spoken) ->
        Regex("(?<![A-Za-z0-9])${Regex.escape(latin)}(?![A-Za-z0-9])", RegexOption.IGNORE_CASE) to spoken
    }

    private val HINDI_LOANWORDS: List<Pair<Regex, String>> = listOf(
        "WhatsApp Business" to "व्हाट्सएप बिजनेस",
        "YouTube Music" to "यूट्यूब म्यूजिक",
        "Font size" to "फ़ॉन्ट साइज़",
        "Dark mode" to "डार्क मोड",
        "Notifications" to "नोटिफ़िकेशन्स",
        "Notification" to "नोटिफ़िकेशन",
        "WhatsApp" to "व्हाट्सएप",
        "YouTube" to "यूट्यूब",
        "Settings" to "सेटिंग्स",
        "Setting" to "सेटिंग",
        "Bluetooth" to "ब्लूटूथ",
        "Wi-Fi" to "वाई-फ़ाई",
        "WiFi" to "वाई-फ़ाई",
        "Battery" to "बैटरी",
        "Camera" to "कैमरा",
        "Chrome" to "क्रोम",
        "Alarm" to "अलार्म",
        "Clock" to "क्लॉक",
        "Phone" to "फ़ोन",
        "OTP" to "ओटीपी",
        "PIN" to "पिन",
    ).map { (latin, spoken) ->
        Regex("(?<![A-Za-z0-9])${Regex.escape(latin)}(?![A-Za-z0-9])", RegexOption.IGNORE_CASE) to spoken
    }

    /**
     * Converts common English UI/app loanwords into natural Tamil or Devanagari
     * phonetic spellings when speaking with ta/hi TTS engines, leaving en-IN untouched.
     */
    fun formatForTts(text: String, locale: Locale): String {
        val rules = when (locale.language.lowercase()) {
            "ta" -> TAMIL_LOANWORDS
            "hi" -> HINDI_LOANWORDS
            else -> return text
        }
        var out = text
        for ((pat, replacement) in rules) {
            out = pat.replace(out, replacement)
        }
        return out
    }
}
