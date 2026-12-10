package ai.saarthi.screen

/**
 * Redactor — removes or masks sensitive information from an AccessibilityNode tree.
 *
 * Privacy rules (from 07-privacy-safety-compliance.md §3):
 * - Password fields: never read
 * - OTP near keywords: flagged as sensitive
 * - Indian phone numbers: replaced with [phone]
 * - Card-like numbers: replaced with [card]
 * - IFSC / account / UPI IDs: replaced with [account]
 * - Aadhaar-like numbers: replaced with [aadhaar]
 * - Email addresses: replaced with [email]
 * - WhatsApp chat rows: contact → [contact], message → [message]
 *
 * Invariant G3: BackendClient only accepts RedactedSnapshot.
 * Fails closed: any exception → nothing sent.
 *
 * Full implementation in P7.
 */
object Redactor {

    private val PHONE_REGEX = Regex("""(?<!\d)[6-9]\d{9}(?!\d)""")
    private val CARD_REGEX = Regex("""\b\d{4}[- ]?\d{4}[- ]?\d{4}[- ]?\d{4}\b""")
    private val AADHAAR_REGEX = Regex("""\b\d{4}[- ]?\d{4}[- ]?\d{4}\b""")
    private val IFSC_REGEX = Regex("""\b[A-Z]{4}0[A-Z0-9]{6}\b""")
    private val UPI_REGEX = Regex("""[a-zA-Z0-9.\-_]{2,256}@[a-zA-Z]{2,64}(?![a-zA-Z0-9]|\.[a-zA-Z])""")
    private val EMAIL_REGEX = Regex("""[a-zA-Z0-9._%+\-]+@[a-zA-Z0-9.\-]+\.[a-zA-Z]{2,}""")
    private val OTP_CONTEXT_KEYWORDS = setOf("otp", "one time", "verify", "code", "passcode")
    private val PRIVATE_CHAT_PACKAGES = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "com.google.android.apps.messaging",
        "com.instagram.android",
        "com.facebook.orca",
    )
    private val CHAT_ROW_VIEW_ID_HINTS = listOf(
        "conversations_row",
        "contact_row",
        "chat_row",
        "conversation_list_item",
        "single_msg",
        "message_text",
        "chat_preview",
        "row_inbox",
    )
    private val SAFE_CHAT_NAV_LABELS = setOf(
        "chats",
        "updates",
        "calls",
        "communities",
        "settings",
        "new chat",
        "search",
        "more options",
        "back",
        "camera",
        "archive",
        "locked chats",
        "voice message",
        "attach",
        "emoji",
        "send",
        "video call",
        "voice call",
    )

    /**
     * Redact a text string. Returns the redacted string.
     * Apply UPI before email so UPI IDs aren't mislabeled as email.
     */
    fun redactText(raw: String): String {
        var text = raw
        text = UPI_REGEX.replace(text, "[upi]")
        text = EMAIL_REGEX.replace(text, "[email]")
        text = CARD_REGEX.replace(text, "[card]")
        text = IFSC_REGEX.replace(text, "[account]")
        text = AADHAAR_REGEX.replace(text, "[aadhaar]")
        text = PHONE_REGEX.replace(text, "[phone]")
        return text
    }

    /**
     * Apply PII redaction plus default-deny chat-row masking on messaging apps so
     * merged clickable conversation rows never leak contact names or message snippets.
     */
    fun redactForNode(
        raw: String,
        viewId: String?,
        role: String,
        packageName: String,
        fromChatContainer: Boolean = false,
    ): String {
        val redacted = redactText(raw)
        if (packageName !in PRIVATE_CHAT_PACKAGES) return redacted
        val vidLow = viewId.orEmpty().lowercase()
        val hasChatVid = CHAT_ROW_VIEW_ID_HINTS.any { it in vidLow }
        val norm = redacted.trim().lowercase()
        val isSafeNav = norm in SAFE_CHAT_NAV_LABELS ||
            SAFE_CHAT_NAV_LABELS.any { norm.startsWith(it) && !norm.contains("·") }
        val isChatListRole = role in setOf("list_item", "link_or_row")
        if ((fromChatContainer || hasChatVid || isChatListRole) && !isSafeNav) {
            return "[chat_row]"
        }
        return redacted
    }

    // ---- Companion layer (docs/contracts.md): stricter masking for any companion request body.
    private const val SENSITIVE_WORDS =
        "(?:otp|one[\\s-]*time|code|passcode|password|pin|cvv" +
            "|ஓடிபி|ஒருமுறை|குறியீடு|கடவுச்சொல்|பின்" +
            "|ओटीपी|कोड|पासवर्ड|पिन)"
    private val OTP_NEAR_WORD = Regex(
        "$SENSITIVE_WORDS[^\\d]{0,30}(?<!\\d)\\d{4,8}(?!\\d)|(?<!\\d)\\d{4,8}(?!\\d)[^\\d]{0,30}$SENSITIVE_WORDS",
        RegexOption.IGNORE_CASE,
    )
    private val OTP_DIGITS = Regex("""\d{4,8}""")
    private val PAN_REGEX = Regex("""\b[A-Za-z]{5}\d{4}[A-Za-z]\b""")
    private val CARD_CANDIDATE = Regex("""(?<!\d)\d(?:[\s-]?\d){12,18}(?!\d)""")
    private val AADHAAR_SPACED = Regex("""(?<!\d)\d{4}[\s-]?\d{4}[\s-]?\d{4}(?!\d)""")
    private val ACCOUNT_RUN = Regex("""(?<!\d)\d{9,18}(?!\d)""")
    private val ANY_DIGIT_RUN = Regex("""(?<!\d)\d(?:[\s-]?\d){3,}(?!\d)""")

    fun luhnOk(number: String): Boolean {
        val digits = number.filter(Char::isDigit)
        if (digits.length !in 13..19) return false
        var total = 0
        digits.reversed().forEachIndexed { i, ch ->
            var d = ch - '0'
            if (i % 2 == 1) {
                d *= 2
                if (d > 9) d -= 9
            }
            total += d
        }
        return total % 10 == 0
    }

    /**
     * Masks OTPs and PINs near their words (EN/TA/HI), PAN, Luhn-valid cards, Aadhaar and
     * account numbers, then any remaining run of 4+ digits. Used for every companion request
     * body; the core guide keeps [redactText]. Mirror of backend app/companion/sensitive.py.
     */
    fun redactForCompanion(raw: String): String {
        var text = OTP_NEAR_WORD.replace(raw) { m -> OTP_DIGITS.replace(m.value, "[otp]") }
        text = PAN_REGEX.replace(text, "[pan]")
        text = CARD_CANDIDATE.replace(text) { m -> if (luhnOk(m.value)) "[card]" else m.value }
        text = AADHAAR_SPACED.replace(text, "[aadhaar]")
        text = ACCOUNT_RUN.replace(text, "[account]")
        return ANY_DIGIT_RUN.replace(text, "[num]")
    }

    /**
     * Returns true if the text looks like it contains a sensitive OTP context.
     */
    fun isSensitiveOtpContext(text: String): Boolean {
        val lower = text.lowercase()
        return OTP_CONTEXT_KEYWORDS.any { it in lower } && lower.any { it.isDigit() }
    }
}
