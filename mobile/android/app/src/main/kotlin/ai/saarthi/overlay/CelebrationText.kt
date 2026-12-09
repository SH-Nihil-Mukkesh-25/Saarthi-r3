package ai.saarthi.overlay

/**
 * Phase 1b B2: the words on the celebration screen. ALREADY_DONE is shown when the goal was
 * already true when guidance started; DONE when the user finished it during the guide. Three
 * variants each, rotated per use. Tamil and Hindi lines: NEEDS NATIVE REVIEW.
 *
 * Every line is also spoken through the existing TTS, so lines carry no emoji, and the whole
 * list is given to the startup warm-up cache ([allSpokenLines]).
 */
object CelebrationText {
    enum class Kind { ALREADY_DONE, DONE }

    private val en = mapOf(
        Kind.ALREADY_DONE to listOf(
            "It's already done. Nothing to change!",
            "Good news: this is already on.",
            "You're all set already!",
        ),
        Kind.DONE to listOf(
            "You did it! Well done!",
            "Done! You did that yourself.",
            "Great job. That worked!",
        ),
    )

    // NEEDS NATIVE REVIEW
    private val ta = mapOf(
        Kind.ALREADY_DONE to listOf(
            "இது ஏற்கனவே முடிந்துவிட்டது. எதையும் மாற்ற வேண்டாம்!",
            "நல்ல செய்தி: இது ஏற்கனவே இயக்கத்தில் உள்ளது.",
            "எல்லாம் ஏற்கனவே தயார்!",
        ),
        Kind.DONE to listOf(
            "நீங்கள் செய்துவிட்டீர்கள்! அருமை!",
            "முடிந்தது! நீங்களே செய்தீர்கள்.",
            "சூப்பர். சரியாக வேலை செய்தது!",
        ),
    )

    // NEEDS NATIVE REVIEW
    private val hi = mapOf(
        Kind.ALREADY_DONE to listOf(
            "यह पहले से हो चुका है। कुछ बदलने की ज़रूरत नहीं!",
            "अच्छी ख़बर: यह पहले से चालू है।",
            "सब पहले से तैयार है!",
        ),
        Kind.DONE to listOf(
            "आपने कर दिखाया! शाबाश!",
            "हो गया! आपने ख़ुद किया।",
            "बहुत बढ़िया। काम हो गया!",
        ),
    )

    private fun table(lang: String) = when (GuidedStrings.normalizeLang(lang)) {
        "ta" -> ta
        "hi" -> hi
        else -> en
    }

    fun message(kind: Kind, lang: String, variant: Int): String {
        val lines = table(lang).getValue(kind)
        return lines[Math.floorMod(variant, lines.size)]
    }

    fun doneLabel(lang: String) = when (GuidedStrings.normalizeLang(lang)) {
        "ta" -> "சரி"
        "hi" -> "ठीक है"
        else -> "Done"
    }

    fun showAgainLabel(lang: String) = when (GuidedStrings.normalizeLang(lang)) {
        "ta" -> "மீண்டும் காட்டு"
        "hi" -> "फिर से दिखाएँ"
        else -> "Show me how again"
    }

    /** Text for TTS: emoji and other symbols outside the BMP removed. */
    fun forSpeech(text: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val keep = cp < 0x10000 && Character.getType(cp) != Character.OTHER_SYMBOL.toInt() &&
                cp != 0xFE0F && cp != 0x200D
            if (keep) sb.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    /** Every fixed line, for the startup TTS warm-up cache. */
    fun allSpokenLines(): List<String> =
        listOf(en, ta, hi).flatMap { t -> Kind.values().flatMap { t.getValue(it) } }.map(::forSpeech)
}
