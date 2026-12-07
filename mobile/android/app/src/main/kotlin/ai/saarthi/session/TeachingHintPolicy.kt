package ai.saarthi.session

import android.content.Context

/**
 * T2 Adaptive Fading Hints:
 * - Runs 1–2 (0–1 prior completions): FULL bright box, arrow pulse, spoken cue, and why line.
 * - Runs 3–4 (2–3 prior completions): FADING subtle outline + encouraging independence cue.
 * - Run 5+ (4+ prior completions): PROMPT_ONLY light outline; user taps Repeat / hesitates / errs -> FULL immediately.
 */
object TeachingHintPolicy {

    enum class HintLevel { FULL, FADING, PROMPT_ONLY }

    fun levelForCompletions(completedCount: Int): HintLevel = when {
        completedCount < 2 -> HintLevel.FULL
        completedCount < 4 -> HintLevel.FADING
        else -> HintLevel.PROMPT_ONLY
    }

    fun cueFor(level: HintLevel, language: String): String? {
        if (level == HintLevel.FULL) return null
        val norm = when {
            language.startsWith("ta", ignoreCase = true) -> "ta"
            language.startsWith("hi", ignoreCase = true) -> "hi"
            else -> "en"
        }
        return when (level) {
            HintLevel.FULL -> null
            HintLevel.FADING -> when (norm) {
                "ta" -> "நீங்களே கண்டுபிடிக்க முயற்சிக்கவும் — உதவிக்கு Repeat தட்டவும்."
                "hi" -> "खुद ढूँढने की कोशिश करें — मदद के लिए Repeat दबाएँ।"
                else -> "Try finding it yourself — tap Repeat if you want a full hint."
            }
            HintLevel.PROMPT_ONLY -> when (norm) {
                "ta" -> "உங்களுக்கு இது தெரியும்! உதவி தேவைப்பட்டால் Repeat தட்டவும்."
                "hi" -> "आप यह कर सकते हैं! मदद चाहिए तो Repeat दबाएँ।"
                else -> "You've got this! Tap Repeat anytime for full guidance."
            }
        }
    }

    class SessionHintState(completedCount: Int) {
        var currentLevel: HintLevel = levelForCompletions(completedCount)
            private set

        val useSoftOutline: Boolean
            get() = currentLevel != HintLevel.FULL

        fun restoreFullHint() {
            currentLevel = HintLevel.FULL
        }
    }

    private val UNSAFE_PRACTICE_KEYWORDS = listOf(
        "call ", "send ", "voice message", "share ", "block ",
        "delete", "pay", "transfer", "otp", "password", "save a new contact",
    )
    private val SAFE_PRACTICE_KEYWORDS = listOf(
        "font", "text", "bigger", "larger", "brightness", "torch", "flashlight",
        "wi-fi", "wifi", "volume", "ringtone", "caption", "notification", "dark mode",
    )

    fun isSafeForTryYourself(packageName: String?, goalOrSummary: String?): Boolean {
        val text = " ${goalOrSummary.orEmpty().lowercase()} "
        if (UNSAFE_PRACTICE_KEYWORDS.any { it in text }) return false
        val pkg = packageName.orEmpty().lowercase()
        if (pkg == "com.android.settings" || pkg == "com.google.android.youtube") return true
        return SAFE_PRACTICE_KEYWORDS.any { it in text }
    }
}

object CompletionCounterStore {
    private const val PREFS_NAME = "saarthi_teaching_stats"

    fun taskKey(packageName: String?, goalOrSummary: String?): String {
        val pkg = (packageName ?: "generic").trim().lowercase()
        val goal = (goalOrSummary ?: "task").trim().lowercase().take(48)
        return "done_${pkg}_${goal.hashCode()}"
    }

    fun getCount(context: Context, key: String): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(key, 0)

    fun increment(context: Context, key: String): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val next = prefs.getInt(key, 0) + 1
        prefs.edit().putInt(key, next).apply()
        return next
    }
}
