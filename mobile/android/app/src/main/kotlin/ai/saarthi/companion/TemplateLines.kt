package ai.saarthi.companion

import android.content.Context
import org.json.JSONObject

/**
 * Vetted senior-facing lines (F6). Every word Saarthi speaks about scams, medicine or emergencies
 * comes from here, never from the LLM. Assets: assets/companion/templates.<lang>.json shaped as
 * {"key": {"text": "...", "review": "ok" | "NEEDS NATIVE REVIEW"}}. Placeholders look like {family}.
 */
class TemplateLines(private val byLang: Map<String, Map<String, Entry>>) {

    data class Entry(val text: String, val review: String)

    fun keys(lang: String): Set<String> = byLang[normalize(lang)]?.keys ?: emptySet()

    fun review(key: String, lang: String): String? = byLang[normalize(lang)]?.get(key)?.review

    /** Unfilled template in [lang], falling back to English; "" when the key does not exist. */
    fun raw(key: String, lang: String): String =
        byLang[normalize(lang)]?.get(key)?.text ?: byLang[FALLBACK]?.get(key)?.text ?: ""

    fun text(key: String, lang: String, vars: Map<String, String> = emptyMap()): String =
        vars.entries.fold(raw(key, lang)) { acc, (name, value) -> acc.replace("{$name}", value) }

    companion object {
        val SUPPORTED = listOf("en", "ta", "hi")
        private const val FALLBACK = "en"
        private const val ASSET_DIR = "companion"

        /** Maps "ta", "ta-IN", "ta_mixed" to "ta"; anything unsupported to English. */
        fun normalize(lang: String): String {
            val base = lang.lowercase().take(2)
            return if (base in SUPPORTED) base else FALLBACK
        }

        fun parse(json: String): Map<String, Entry> {
            val root = JSONObject(json)
            return root.keys().asSequence().associateWith { key ->
                val o = root.getJSONObject(key)
                Entry(o.getString("text"), o.optString("review", "ok"))
            }
        }

        @Volatile private var shared: TemplateLines? = null

        fun get(context: Context): TemplateLines = shared ?: synchronized(this) {
            shared ?: TemplateLines(SUPPORTED.associateWith { lang ->
                val text = context.assets.open("$ASSET_DIR/templates.$lang.json").use {
                    it.readBytes().toString(Charsets.UTF_8)
                }
                parse(text)
            }).also { shared = it }
        }
    }
}
