package ai.saarthi.overlay

/** U17b (B-13): what TalkBack says for the floating orb. Pure strings, EN / TA / HI. */
object OrbA11y {
    fun label(lang: String, resume: Boolean): String = when (GuidedStrings.normalizeLang(lang)) {
        "ta" -> if (resume) "சாரதி வழிகாட்டல் இடைநிறுத்தப்பட்டது. உங்கள் பணிக்குத் திரும்ப இருமுறை தட்டவும்."
        else "சாரதி. சாரதியைத் திறக்க இருமுறை தட்டவும்."
        "hi" -> if (resume) "सारथी मार्गदर्शन रुका है। अपने काम पर लौटने के लिए दो बार टैप करें।"
        else "सारथी। सारथी खोलने के लिए दो बार टैप करें।"
        else -> if (resume) "Saarthi guide is paused. Double-tap to go back to your task."
        else "Saarthi. Double-tap to open Saarthi."
    }

    fun stateText(lang: String, state: MicBubbleView.BubbleState): String {
        val l = GuidedStrings.normalizeLang(lang)
        return when (state) {
            MicBubbleView.BubbleState.IDLE -> pick(l, "Ready", "தயார்", "तैयार")
            MicBubbleView.BubbleState.LISTENING -> pick(l, "Listening", "கேட்கிறது", "सुन रहा है")
            MicBubbleView.BubbleState.THINKING -> pick(l, "Thinking", "யோசிக்கிறது", "सोच रहा है")
            MicBubbleView.BubbleState.SPEAKING -> pick(l, "Speaking", "பேசுகிறது", "बोल रहा है")
        }
    }

    fun moveAction(lang: String): String =
        pick(GuidedStrings.normalizeLang(lang), "Move to the other side", "மறுபக்கம் நகர்த்து", "दूसरी तरफ़ ले जाएँ")

    fun circleAction(lang: String): String =
        pick(GuidedStrings.normalizeLang(lang), "Ask about something on screen", "திரையில் உள்ளதைப் பற்றி கேள்", "स्क्रीन पर किसी चीज़ के बारे में पूछें")

    private fun pick(l: String, en: String, ta: String, hi: String) = when (l) {
        "ta" -> ta
        "hi" -> hi
        else -> en
    }
}
