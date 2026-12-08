package ai.saarthi.overlay

/** U10 — the on-screen instruction stays short; the full sentence is still spoken. */
object CalloutText {
    private val SPACE = Regex("\\s+")

    fun wordCount(text: String): Int = text.trim().split(SPACE).count { it.isNotEmpty() }

    /** Keeps at most [maxWords] whole words and adds "…" when something was cut. */
    fun shorten(text: String, maxWords: Int = OverlayTokens.current.calloutMaxWords): String {
        val trimmed = text.trim()
        val words = trimmed.split(SPACE).filter { it.isNotEmpty() }
        if (words.size <= maxWords) return trimmed
        return words.take(maxWords).joinToString(" ").trimEnd(',', ';', ':', '—', '-') + "…"
    }
}

/**
 * U10 — the step pill. "Step n of N" only when the plan is fixed (recipe-grounded); live plans
 * can change length, so they show "Step n" (fixes B-11).
 */
object StepPill {
    enum class Dot { DONE, CURRENT, TODO }

    /** More steps than this are not shown as dots (they would be too small to read). */
    const val MAX_DOTS = 8

    fun label(lang: String, index: Int, total: Int, totalKnown: Boolean): String {
        val i = if (totalKnown) index.coerceIn(1, total.coerceAtLeast(1)) else index.coerceAtLeast(1)
        return when (GuidedStrings.normalizeLang(lang)) {
            "ta" -> if (totalKnown) "படி $i / $total" else "படி $i"
            "hi" -> if (totalKnown) "चरण $i / $total" else "चरण $i"
            else -> if (totalKnown) "Step $i of $total" else "Step $i"
        }
    }

    fun dots(index: Int, total: Int, totalKnown: Boolean): List<Dot> {
        if (!totalKnown || total < 2 || total > MAX_DOTS) return emptyList()
        return (1..total).map { n ->
            when {
                n < index -> Dot.DONE
                n == index -> Dot.CURRENT
                else -> Dot.TODO
            }
        }
    }
}
