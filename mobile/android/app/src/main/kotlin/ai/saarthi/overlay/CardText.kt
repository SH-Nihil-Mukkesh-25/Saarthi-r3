package ai.saarthi.overlay

import ai.saarthi.net.model.StepAction

/**
 * Phase 1b A8 — the instruction card's title and reason line, built on the phone from the control
 * that is actually highlighted ([label] is its on-screen text) and the step's action, in the app's
 * language. Never the recipe caption, which is English and can name the previous screen's row.
 *
 * Tamil and Hindi strings: NEEDS NATIVE REVIEW.
 */
object CardText {
    private const val MAX_LABEL_WORDS = 6

    private fun t(lang: String, en: String, ta: String, hi: String) = when (GuidedStrings.normalizeLang(lang)) {
        "ta" -> ta
        "hi" -> hi
        else -> en
    }

    private fun clean(label: String?): String? =
        label?.trim()?.takeIf { it.isNotEmpty() }?.let { CalloutText.shorten(it, MAX_LABEL_WORDS) }

    /** Short imperative naming the highlighted control. Falls back to the localized instruction. */
    fun title(action: StepAction, label: String?, lang: String, instruction: String?): String {
        val l = clean(label)
            ?: return instruction?.trim()?.takeIf { it.isNotEmpty() } ?: t(lang, "Tap here", "இங்கே தட்டவும்", "यहाँ दबाएँ")
        return when (action) {
            StepAction.TOGGLE -> t(lang, "Tap the $l switch", "$l சுவிட்சைத் தட்டவும்", "$l का स्विच दबाएँ")
            StepAction.LONG_PRESS -> t(lang, "Press and hold $l", "$l-ஐ அழுத்திப் பிடியுங்கள்", "$l को दबाकर रखें")
            StepAction.SCROLL_TO_FIND -> t(lang, "Scroll to find $l", "$l வரும் வரை உருட்டுங்கள்", "$l मिलने तक स्क्रॉल करें")
            StepAction.TYPE_TEXT -> t(lang, "Type in $l", "$l-இல் தட்டச்சு செய்யுங்கள்", "$l में लिखें")
            StepAction.SWIPE -> t(lang, "Swipe on $l", "$l-இல் ஸ்வைப் செய்யுங்கள்", "$l पर स्वाइप करें")
            StepAction.TAP -> t(lang, "Tap $l", "$l-ஐத் தட்டவும்", "$l दबाएँ")
        }
    }

    /** What this kind of control does, so the user knows what to expect. */
    fun reason(action: StepAction, label: String, lang: String): String {
        val l = clean(label) ?: label
        return when (action) {
            StepAction.TOGGLE -> t(
                lang,
                "This switch turns $l on or off.",
                "இந்தச் சுவிட்ச் $l-ஐ இயக்கும் அல்லது நிறுத்தும்.",
                "यह स्विच $l को चालू या बंद करता है।",
            )
            StepAction.LONG_PRESS -> t(
                lang,
                "Keep your finger on $l until something changes.",
                "ஏதாவது மாறும் வரை $l மீது விரலை வைத்திருங்கள்.",
                "कुछ बदलने तक $l पर उंगली रखे रहें।",
            )
            StepAction.SCROLL_TO_FIND -> t(
                lang,
                "Slide the list until $l comes into view.",
                "$l தெரியும் வரை பட்டியலை நகர்த்துங்கள்.",
                "$l दिखने तक सूची को खिसकाएँ।",
            )
            StepAction.TYPE_TEXT -> t(
                lang,
                "Tap $l, then type with the keyboard.",
                "$l-ஐத் தட்டி, விசைப்பலகையில் தட்டச்சு செய்யுங்கள்.",
                "$l दबाकर कीबोर्ड से लिखें।",
            )
            StepAction.SWIPE -> t(lang, "Slide your finger across $l.", "$l மீது விரலை நகர்த்துங்கள்.", "$l पर उंगली सरकाएँ।")
            StepAction.TAP -> t(
                lang,
                "Tapping $l opens the next screen.",
                "$l-ஐத் தட்டினால் அடுத்த திரை திறக்கும்.",
                "$l दबाने से अगली स्क्रीन खुलेगी।",
            )
        }
    }
}
