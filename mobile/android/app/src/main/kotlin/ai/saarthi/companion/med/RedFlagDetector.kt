package ai.saarthi.companion.med

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/** One rule: any phrase matches, or one term from every group matches; an `unless` phrase cancels. */
data class RedFlagRule(
    val id: String,
    val any: List<String>,
    val all: List<List<String>>,
    val unless: List<String>,
)

data class RedFlagRules(val rules: List<RedFlagRule>, val unless: List<String>) {
    companion object {
        private const val ASSET = "companion/redflag_rules.json"
        private val PUNCT = Regex("""[^\p{L}\p{M}\p{N}\s]""")
        private val SPACES = Regex("""\s+""")
        private val CANT = Regex("""\b(cannot|can not)\b""")
        private const val NUKTA = '़'
        private const val CHANDRABINDU = 'ँ'
        private const val ANUSVARA = 'ं'

        @Volatile private var shared: RedFlagRules? = null

        /**
         * Lower case, apostrophes dropped ("can't" to "cant", "cannot" to "cant"), punctuation to
         * spaces, Hindi nukta removed and chandrabindu folded into anusvara. Rules and speech go
         * through the same function, so Tamil and Hindi spellings compare in one form.
         */
        fun normalize(text: String): String {
            val decomposed = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
                .replace(NUKTA.toString(), "")
                .replace(CHANDRABINDU, ANUSVARA)
                .replace("'", "").replace("’", "").replace("`", "")
            val spaced = SPACES.replace(PUNCT.replace(decomposed, " "), " ").trim()
            return CANT.replace(spaced, "cant")
        }

        fun parse(json: String): RedFlagRules = runCatching {
            val root = JSONObject(json)
            val rules = root.getJSONArray("rules").let { a ->
                (0 until a.length()).map { i ->
                    val o = a.getJSONObject(i)
                    RedFlagRule(
                        id = o.getString("id"),
                        any = strings(o.optJSONArray("any")),
                        all = o.optJSONArray("all")?.let { g -> (0 until g.length()).map { strings(g.getJSONArray(it)) } }.orEmpty(),
                        unless = strings(o.optJSONArray("unless")),
                    )
                }
            }
            RedFlagRules(rules, strings(root.optJSONArray("unless")))
        }.getOrDefault(RedFlagRules(emptyList(), emptyList()))

        fun get(context: Context): RedFlagRules = shared ?: synchronized(this) {
            shared ?: parse(context.assets.open(ASSET).use { it.readBytes().toString(Charsets.UTF_8) }).also { shared = it }
        }

        private fun strings(array: JSONArray?): List<String> =
            if (array == null) emptyList() else (0 until array.length()).map { normalize(array.getString(it)) }.filter { it.isNotEmpty() }
    }
}

data class RedFlagHit(val ruleId: String)

/**
 * Finds emergency phrases in what the senior said, on the phone, before any text leaves it.
 * A hit only opens a confirmation (108 / family / no); nothing is dialled automatically.
 * Never logs the text.
 */
class RedFlagDetector(private val rules: RedFlagRules) {

    fun detect(text: String): RedFlagHit? {
        val t = " ${RedFlagRules.normalize(text)} "
        if (t.isBlank()) return null
        if (rules.unless.any { contains(t, it) }) return null
        val hit = rules.rules.firstOrNull { rule ->
            rule.unless.none { contains(t, it) } &&
                (rule.any.any { contains(t, it) } || (rule.all.isNotEmpty() && rule.all.all { group -> group.any { contains(t, it) } }))
        }
        return hit?.let { RedFlagHit(it.id) }
    }

    /** Phrases match from a word start, so "fits" in "benefits" does not count; endings may vary. */
    private fun contains(text: String, phrase: String): Boolean = text.contains(" $phrase")
}
