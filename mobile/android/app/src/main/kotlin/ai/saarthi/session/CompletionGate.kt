package ai.saarthi.session

import ai.saarthi.net.model.StepAction
import ai.saarthi.overlay.GuidedStrings

/**
 * U13 — success is celebrated only with evidence observed on the phone (docs/GUIDANCE_CYCLE.md rule 5).
 * A server "complete" is accepted only when the goal post also holds on a fresh local snapshot;
 * otherwise Saarthi ends honestly, without praise or a success tick. A tap on the target is not
 * success by itself.
 */
object CompletionGate {
    enum class Source {
        /** GuidanceSessionController / PathVerifier saw the goal post on a settled snapshot. */
        ENGINE_GOAL_POST,
        /** The recipe navigator saw the final step's postcondition (screen or foreground package). */
        PHONE_POSTCONDITION,
        /** The backend live agent said the task is complete. */
        SERVER_DIRECTIVE,
    }

    enum class Outcome { VERIFIED, UNVERIFIED }

    /** U13: no tick on a bare tap; the tick appears on a verified step advance. */
    const val showTickOnTap = false

    fun decide(source: Source, localGoalHolds: Boolean?): Outcome = when (source) {
        Source.ENGINE_GOAL_POST, Source.PHONE_POSTCONDITION -> Outcome.VERIFIED
        Source.SERVER_DIRECTIVE -> if (localGoalHolds == true) Outcome.VERIFIED else Outcome.UNVERIFIED
    }

    fun unverifiedText(lang: String): String = when (GuidedStrings.normalizeLang(lang)) {
        "ta" -> "முடிந்ததா என்று என்னால் உறுதிசெய்ய முடியவில்லை. திரையைச் சரிபார்க்கவும்."
        "hi" -> "मैं पक्का नहीं कर पा रहा कि काम पूरा हुआ। कृपया स्क्रीन देख लीजिए।"
        else -> "I can't confirm it's finished. Please check the screen."
    }

    /** Plain-words hint for steps that need a gesture other than a tap. */
    fun gestureHint(action: StepAction, lang: String): String? {
        val l = GuidedStrings.normalizeLang(lang)
        return when (action) {
            StepAction.LONG_PRESS -> when (l) {
                "ta" -> "ஏதாவது மாறும் வரை அழுத்திப் பிடியுங்கள்."
                "hi" -> "कुछ बदलने तक दबाकर रखें।"
                else -> "Press and hold until something changes."
            }
            StepAction.SWIPE -> when (l) {
                "ta" -> "குறிக்கப்பட்ட பகுதியில் விரலை வைத்து ஸ்வைப் செய்யுங்கள்."
                "hi" -> "चिह्नित जगह पर उंगली रखकर स्वाइप करें।"
                else -> "Put your finger on the marked area and swipe."
            }
            else -> null
        }
    }
}
