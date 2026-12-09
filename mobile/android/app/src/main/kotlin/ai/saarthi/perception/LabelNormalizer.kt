package ai.saarthi.perception

import ai.saarthi.resolve.StepResolver
import java.text.Normalizer

/**
 * Script-aware normalisation for comparing on-screen text (accessibility or OCR) with a step's
 * target labels in English, Tamil and Hindi.
 *
 * Builds on [StepResolver.normalizeForLocaleMatch] (zero-width strip, NFKC then NFC, Latin
 * diacritics stripped, whitespace collapsed, lower-case) and adds:
 * - Tamil and Devanagari digits unified to ASCII digits.
 * - Devanagari nukta dropped and chandrabindu folded to anusvara (OCR often confuses or drops them).
 * - Tamil grantha ஶ folded to ஸ (two encodings of "ஸ்ரீ" in the wild).
 * - Final NFC so split Tamil vowel signs (ெ + ா) equal the precomposed sign (ொ).
 */
object LabelNormalizer {
    private const val TAMIL_DIGIT_ZERO = 0x0BE6
    private const val DEVANAGARI_DIGIT_ZERO = 0x0966
    private const val DEVANAGARI_NUKTA = '़'
    private const val DEVANAGARI_CHANDRABINDU = 'ँ'
    private const val DEVANAGARI_ANUSVARA = 'ं'
    private const val TAMIL_SHA = 'ஶ'
    private const val TAMIL_SSA = 'ஸ'

    fun normalize(raw: String): String {
        val base = StepResolver.normalizeForLocaleMatch(raw)
        if (base.isEmpty()) return base
        // NFD first so precomposed nukta letters (U+0958..U+095F) expose the nukta for removal.
        val decomposed = Normalizer.normalize(base, Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        for (ch in decomposed) {
            when {
                ch.code in TAMIL_DIGIT_ZERO..TAMIL_DIGIT_ZERO + 9 -> sb.append('0' + (ch.code - TAMIL_DIGIT_ZERO))
                ch.code in DEVANAGARI_DIGIT_ZERO..DEVANAGARI_DIGIT_ZERO + 9 ->
                    sb.append('0' + (ch.code - DEVANAGARI_DIGIT_ZERO))
                ch == DEVANAGARI_NUKTA -> Unit
                ch == DEVANAGARI_CHANDRABINDU -> sb.append(DEVANAGARI_ANUSVARA)
                ch == TAMIL_SHA -> sb.append(TAMIL_SSA)
                else -> sb.append(ch)
            }
        }
        return Normalizer.normalize(sb, Normalizer.Form.NFC)
    }
}
