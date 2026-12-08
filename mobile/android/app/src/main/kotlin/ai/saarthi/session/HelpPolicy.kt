package ai.saarthi.session

import ai.saarthi.overlay.GuidedStrings

/**
 * U12 — help and recovery (docs/GUIDANCE_CYCLE.md). Repeat says the same thing twice; from the third
 * repeat of one step, Saarthi changes approach and names the item and where it is (a landmark),
 * never looping on its own. "I need help" always says it differently. Positions come from the
 * phone's own geometry (HighlightGate.positionCue), never from coordinates in text.
 */
class HelpPolicy {
    enum class Action { REPEAT_SAME, SAY_DIFFERENTLY }

    private var step = -1
    private var repeats = 0

    fun reset() {
        step = -1
        repeats = 0
    }

    fun onRepeat(step: Int): Action {
        if (step != this.step) {
            this.step = step
            repeats = 0
        }
        repeats += 1
        return if (repeats >= REPEAT_CAP) Action.SAY_DIFFERENTLY else Action.REPEAT_SAME
    }

    fun onHelp(step: Int): Action {
        if (step != this.step) {
            this.step = step
            repeats = 0
        }
        return Action.SAY_DIFFERENTLY
    }

    companion object {
        const val REPEAT_CAP = 3

        fun helpText(lang: String, label: String?, positionCue: String?, caption: String): String {
            val item = label?.trim()?.takeIf { it.isNotEmpty() } ?: return caption
            val cue = positionCue?.trim()?.takeIf { it.isNotEmpty() }
            return when (GuidedStrings.normalizeLang(lang)) {
                "ta" -> if (cue != null) "“$item” $cue உள்ளது. அதைத் தட்டுங்கள்." else "திரையில் “$item” என்பதைத் தேடி, அதைத் தட்டுங்கள்."
                "hi" -> if (cue != null) "“$item” $cue है। उसे दबाइए।" else "स्क्रीन पर “$item” ढूँढिए और उसे दबाइए।"
                else -> if (cue != null) "Look for “$item” $cue. Tap it." else "Look for “$item” on this screen. Tap it."
            }
        }
    }
}
