package ai.saarthi.perception.ocr

import ai.saarthi.perception.OcrScript

/**
 * Script routing and bounded LRU recognizer cache (max 2 recognizers in memory at once).
 *
 * - Maps user app language (`ta` -> TAMIL, `hi` -> DEVANAGARI, `en`/other -> LATIN).
 * - When a second script is loaded, evicts the least-recently-used recognizer beyond [maxLoaded]
 *   and releases its native handle via [onEvict].
 */
class OcrScriptRouter<H : Any>(
    private val maxLoaded: Int = DEFAULT_MAX_RECOGNIZERS,
    private val loader: (OcrScript) -> H?,
    private val onEvict: (OcrScript, H) -> Unit,
) {
    private val cache = LinkedHashMap<OcrScript, H>(maxLoaded + 1, 0.75f, true)

    init {
        require(maxLoaded >= 1) { "maxLoaded must be >= 1" }
    }

    @Synchronized
    fun getOrLoad(script: OcrScript): H? {
        if (script == OcrScript.UNKNOWN) return null
        cache[script]?.let { return it }
        val loaded = loader(script) ?: return null
        cache[script] = loaded
        while (cache.size > maxLoaded) {
            val eldest = cache.entries.iterator().next()
            cache.remove(eldest.key)
            onEvict(eldest.key, eldest.value)
        }
        return loaded
    }

    @Synchronized
    fun loadedScripts(): List<OcrScript> = cache.keys.toList()

    @Synchronized
    fun releaseAll() {
        val entries = cache.entries.toList()
        cache.clear()
        for ((script, handle) in entries) {
            onEvict(script, handle)
        }
    }

    companion object {
        const val DEFAULT_MAX_RECOGNIZERS = 2

        /** Primary script for the active Saarthi UI language. */
        fun primaryScriptForLanguage(language: String): OcrScript =
            when (language.trim().lowercase()) {
                "ta", "ta_mixed", "ta-in" -> OcrScript.TAMIL
                "hi", "hi_mixed", "hi-in" -> OcrScript.DEVANAGARI
                else -> OcrScript.LATIN
            }

        /**
         * Ordered scripts to keep ready for [language]: indic languages always include LATIN
         * for mixed Tamil/English and Hindi/English UI screens.
         */
        fun scriptsForLanguage(language: String): Set<OcrScript> {
            val primary = primaryScriptForLanguage(language)
            return if (primary == OcrScript.LATIN) {
                setOf(OcrScript.LATIN)
            } else {
                linkedSetOf(primary, OcrScript.LATIN)
            }
        }
    }
}
