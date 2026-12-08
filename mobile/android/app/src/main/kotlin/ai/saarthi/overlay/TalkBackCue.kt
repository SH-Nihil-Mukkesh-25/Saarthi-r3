package ai.saarthi.overlay

/**
 * U19c: what TalkBack says when a step appears. The spotlight window is hidden from TalkBack, so
 * the announcement adds where the target is, worked out from the phone's own geometry of the
 * matched element (never model coordinates).
 */
object TalkBackCue {
    fun stepAnnouncement(
        stepPrefix: String,
        caption: String,
        notice: String?,
        targetNorm: List<Float>?,
        lang: String,
    ): String {
        val parts = mutableListOf(stepPrefix, caption)
        if (!notice.isNullOrBlank()) parts += notice
        if (targetNorm != null && targetNorm.size >= 4) {
            parts += HighlightGate.positionCue(targetNorm, GuidedStrings.normalizeLang(lang))
        }
        return parts.filter { it.isNotBlank() }.joinToString(". ")
    }
}
