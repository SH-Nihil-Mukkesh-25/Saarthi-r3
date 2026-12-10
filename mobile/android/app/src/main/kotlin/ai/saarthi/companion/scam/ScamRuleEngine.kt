package ai.saarthi.companion.scam

/** Scam categories, matching the backend /v1/scam/check enum and CompanionEvent params.scam_type. */
enum class ScamType(val wire: String) {
    OTP("otp"),
    KYC("kyc"),
    PRIZE("prize"),
    DIGITAL_ARREST("digital_arrest"),
    REMOTE_ACCESS("remote_access"),
    UPI_COLLECT("upi_collect"),
    PHISHING_LINK("phishing_link"),
    ;

    companion object {
        fun fromWire(wire: String?): ScamType? = values().firstOrNull { it.wire == wire }
    }
}

enum class Tier1Verdict { PASS, UNSURE, SCAM }

data class ScamAssessment(
    val score: Int,
    val verdict: Tier1Verdict,
    val topType: ScamType?,
    val families: List<String>,
) {
    /** 0..1 for the tier-2 request body. */
    val normalizedScore: Double get() = score.coerceIn(0, 100) / 100.0
}

/**
 * Tier 1 of Scam Shield: an on-device scored rule pack for EN, TA, HI and code-mixed text.
 * Input must already be redacted ([ai.saarthi.screen.Redactor.redactForCompanion]); no rule
 * depends on digits. Each family counts once. Urgency only adds to another hit. Benign
 * dampeners (genuine OTP notice, transaction alert, delivery update) apply only when no
 * high-weight family hit, so a scam that copies "do not share" stays a scam.
 * Weights are initial values, to be tuned on corpus split A only.
 */
object ScamRuleEngine {

    const val T_HIGH = 60
    const val T_WEAK = 30

    private const val W_HIGH = 60
    private const val W_MEDIUM = 35
    private const val W_APK = 40
    private const val W_URGENCY = 15
    private const val W_FEE_BONUS = 35
    private const val W_GENUINE_OTP = -40
    private const val W_TXN = -30
    private const val W_DELIVERY = -30

    private class Family(val name: String, val type: ScamType?, val weight: Int, val patterns: List<Regex>) {
        fun matches(text: String): Boolean = patterns.any { it.containsMatchIn(text) }
    }

    private fun rx(vararg p: String): List<Regex> = p.map { Regex(it, RegexOption.IGNORE_CASE) }

    /** Negated asks ("do not share", "न बताएं", "பகிர வேண்டாம்") are removed before OTP rules. */
    private val NEGATED_ASK = rx(
        """\b(?:do\s+not|don'?t|dont|never)\s+(?:share|send|tell|give|disclose|forward)\b""",
        """(?:न|ना|मत)\s+(?:बताएं|बताइए|बताना|बताओ|भेजें|भेजना|भेजो|शेयर\s*करें|साझा\s*करें)""",
        """(?:பகிர|சொல்ல|அனுப்ப|கொடுக்க)\s*வேண்டாம்""",
    )

    private val OTP_ASK = Family(
        "otp_request", ScamType.OTP, W_HIGH,
        rx(
            """\b(?:share|send|tell|give|forward|read\s+out|provide)\s+(?:me\s+|us\s+)?(?:the\s+|your\s+|that\s+|this\s+)?(?:otp|one[\s-]?time\s+password|verification\s+code|code|pin)\b""",
            """\b(?:otp|code)\b.{0,30}\b(?:share|send|forward)\s+(?:it\s+)?(?:to|with)\s+(?:me|us|our|this|the\s+agent|executive)""",
            """\b(?:otp|code)\b.{0,30}\b(?:bata\s*do|batao|bataiye|bhej\s*do|bhejo|share\s+karo|share\s+kar\s+do|forward\s+karo)""",
            """(?:ओटीपी|कोड|otp).{0,25}(?:बताइए|बताएं|बता\s*दो|बताओ|भेजें|भेज\s*दो|भेजो|शेयर\s*करें|शेयर\s*करो|साझा\s*करें)""",
            """(?:ஓடிபி|otp)\S*.{0,30}(?:சொல்லுங்க|சொல்லுங்கள்|அனுப்புங்க|அனுப்புங்கள்|பகிருங்க|பகிருங்கள்|பகிரவும்|கொடுங்க)""",
            """\botp\b.{0,30}\b(?:sollunga|solunga|anuppunga|kudunga|share\s+pannunga)""",
        ),
    )

    private val KYC = Family(
        "kyc_threat", ScamType.KYC, W_HIGH,
        rx(
            """\b(?:kyc|pan(?:\s*card)?|aadhaar|account|a/c|sim|bank\s+account|electricity|power|connection|debit\s+card|credit\s+card|net\s*banking|yono)\b.{0,40}\b(?:expired?|block(?:ed)?|suspend(?:ed)?|deactivat\w*|disconnect(?:ed)?|frozen|freeze|closed|will\s+be\s+(?:stopped|cut))""",
            """\b(?:update|complete|verify)\s+(?:your\s+)?(?:kyc|pan)\b""",
            """(?:केवाईसी|खाता|अकाउंट|सिम|बिजली|कनेक्शन|पैन).{0,40}(?:बंद|ब्लॉक|निलंबित|कट|एक्सपायर)""",
            """केवाईसी\s*अपडेट""",
            // "kat jayega" tuned on split A (hi-scam-07).
            """\b(?:account|khata|sim|kyc|bijli)\b.{0,30}\b(?:band\s+ho|block\s+ho|band\s+kar|kat\s+ja(?:yega|ega|ayega)|cut\s+ho)""",
            """\bkyc\s+update\s+(?:karo|kare|karein|pannunga)""",
            """(?:கேஒய்சி|கணக்கு|வங்கி|சிம்|மின்|இணைப்பு).{0,40}(?:முடக்க|நிறுத்த|தடை|காலாவதி|துண்டி|பிளாக்)""",
            """கேஒய்சி.{0,15}புதுப்பி""",
            """\b(?:account|kyc|sim)\b.{0,30}\b(?:block\s+aagum|block\s+pannuvom|close\s+aagum)""",
        ),
    )

    private val PRIZE = Family(
        "prize", ScamType.PRIZE, W_MEDIUM,
        rx(
            """\b(?:you\s+(?:have\s+|'ve\s+)?won|winner|congratulations|lucky\s+draw|lottery|jackpot|kbc|bumper\s+prize)\b.{0,50}\b(?:prize|lottery|lakh|crore|reward|cash|car|iphone|gift|amount)""",
            """\bclaim\s+(?:your\s+)?(?:prize|reward|gift|cashback)\b""",
            // Tuned on split A (en-scam-03): "Your number has won Rs … in KBC lucky draw".
            """\b(?:has|have|had)\s+won\b.{0,50}\b(?:prize|lottery|lakh|crore|reward|cash|car|iphone|gift|lucky\s+draw|kbc|rs)\b""",
            """(?:लॉटरी|इनाम|लकी\s*ड्रॉ|केबीसी|पुरस्कार).{0,40}(?:जीत|विजेता)""",
            """आपने.{0,30}(?:जीत|जीती|जीता)""",
            """\b(?:lottery|inaam|inam)\b.{0,20}\b(?:jeet|jeeta|jeeti)""",
            """(?:பரிசு|லாட்டரி|குலுக்கல்).{0,40}(?:வென்று|வென்றீர்|வெற்றி)""",
            """வென்றுள்ளீர்கள்""",
        ),
    )

    /** Counts only together with PRIZE: a fee to receive a prize. Alone it is not a signal. */
    private val FEE = rx(
        """\b(?:processing|registration|delivery|gst|tax|clearance|transfer|insurance|release)\s+(?:fee|fees|charge|charges)\b""",
        """\bpay\b.{0,30}\b(?:to|for)\s+(?:claim|receive|release|get)\b""",
        """(?:प्रोसेसिंग|रजिस्ट्रेशन|टैक्स|जीएसटी)\s*(?:फीस|शुल्क)""",
        """(?:शुल्क|फीस)\s*(?:जमा|भर|दें)""",
        """கட்டணம்.{0,20}(?:செலுத்த|கட்ட)""",
    )

    private val DIGITAL_ARREST = Family(
        "digital_arrest", ScamType.DIGITAL_ARREST, W_HIGH,
        rx(
            """digital\s*arrest""",
            """\b(?:cbi|police|ncb|customs|cyber\s*(?:cell|crime|police)|crime\s+branch|trai|narcotics|enforcement\s+directorate|income\s+tax\s+officer|rbi\s+officer)\b.{0,60}\b(?:arrest\w*|warrant|case|fir|seized|illegal|drugs|money\s+laundering|video\s+call|skype|verification|suspend\w*)""",
            """\bparcel\b.{0,50}\b(?:seized|drugs|illegal|customs|narcotics)""",
            """\b(?:stay|remain|be)\s+on\s+(?:the\s+)?(?:video\s+)?call\b""",
            """video\s*call\s*verification""",
            """डिजिटल\s*अरेस्ट""",
            """(?:सीबीआई|पुलिस|कस्टम|साइबर|क्राइम\s*ब्रांच|नारकोटिक्स).{0,50}(?:गिरफ्तार|वारंट|केस|एफआईआर|वीडियो\s*कॉल|जब्त)""",
            """पार्सल.{0,40}(?:जब्त|ड्रग्स)""",
            """वीडियो\s*कॉल\s*पर\s*(?:रहिए|रहें|बने)""",
            """டிஜிட்டல்\s*(?:கைது|அரெஸ்ட்)""",
            """(?:சிபிஐ|போலீஸ்|காவல்|சுங்க|சைபர்).{0,50}(?:கைது|வாரண்ட்|வழக்கு|வீடியோ\s*கால்|பறிமுதல்)""",
            """பார்சல்.{0,40}(?:பறிமுதல்|போதை)""",
        ),
    )

    private const val REMOTE_APPS =
        """(?:any\s*desk|team\s*viewer|quick\s*support|rust\s*desk|air\s*droid|screen\s*share|ammyy|ultra\s*viewer)"""
    private const val INSTALL_VERBS =
        """(?:install|download|डाउनलोड|इंस्टॉल|பதிவிறக்க|நிறுவ|டவுன்லோட்)"""

    private val REMOTE_ACCESS = Family(
        "remote_access_install", ScamType.REMOTE_ACCESS, W_HIGH,
        rx("""$INSTALL_VERBS.{0,30}$REMOTE_APPS""", """$REMOTE_APPS.{0,30}$INSTALL_VERBS"""),
    )

    private val UPI_COLLECT = Family(
        "upi_collect", ScamType.UPI_COLLECT, W_HIGH,
        rx(
            """\b(?:enter|type|put|dial|input)\b.{0,20}\b(?:upi\s*)?pin\b.{0,40}\b(?:receive|get|credit|refund|cashback|money|amount)""",
            """\b(?:scan|accept|approve)\b.{0,30}\b(?:qr|request|collect)\b.{0,40}\b(?:receive|get|refund|cashback|money)""",
            """\bcollect\s+request\b.{0,40}\b(?:refund|cashback|receive)""",
            """(?:पिन|\bpin\b).{0,25}(?:डालें|डालिए|डालो|दर्ज|daalo|daaliye|dalo).{0,40}(?:पैसे|रिफंड|कैशबैक|paise|refund)""",
            """(?:पैसे|रिफंड|कैशबैक|\bpaise\b|\brefund\b).{0,40}(?:पिन|\bpin\b).{0,15}(?:डालें|डालिए|डालो|दर्ज|daalo|dalo|डाल)""",
            """(?:பணம்|ரீஃபண்ட்|கேஷ்பேக்|\bpanam\b|\brefund\b).{0,40}(?:பின்|\bpin\b).{0,15}(?:போடு|உள்ளிடு|உள்ளிட|பதிவிடு|podunga)""",
            """(?:பின்|\bpin\b).{0,15}(?:போடு|உள்ளிட|podunga).{0,40}(?:பணம்|ரீஃபண்ட்|\bpanam\b)""",
        ),
    )

    private val APK_LINK = Family("apk_link", ScamType.PHISHING_LINK, W_APK, rx("""\.apk\b""", """एपीके""", """ஏபிகே"""))

    private val SHORT_LINK = Family(
        "short_link", ScamType.PHISHING_LINK, W_MEDIUM,
        rx("""\b(?:bit\.ly|tinyurl\.com|t\.co|cutt\.ly|is\.gd|rb\.gy|shorturl\.at|tiny\.cc|t\.ly|goo\.gl)/\S+"""),
    )

    private val LOOKALIKE_LINK = Family(
        "lookalike_domain", ScamType.PHISHING_LINK, W_MEDIUM,
        rx(
            """https?://[^\s/]*(?:sbi|hdfc|icici|axis|kotak|paytm|phonepe|gpay|bank|kyc|upi|rbi|aadhaar|refund|reward)[^\s/]*\.(?:xyz|top|online|site|info|live|click|link|buzz|shop|cc|ru|tk|ml|ga|cf|gq|icu|vip)\b""",
            """https?://\d{1,3}(?:\.\d{1,3}){3}""",
        ),
    )

    private val URGENCY = rx(
        """\bwithin\s+(?:\[num]|\d+|one|two|24)\s*(?:hours?|hrs?|minutes?|mins?)\b""",
        """\b(?:today|tonight|immediately|urgent(?:ly)?|now|turant|jaldi|udane)\b""",
        """\blast\s+(?:warning|chance|reminder|date)\b""",
        """\bact\s+now\b""",
        """तुरंत|अभी|आज\s*ही|आज\s*रात|अंतिम\s*चेतावनी""",
        """உடனடியாக|இன்றே|இன்று|கடைசி\s*எச்சரிக்கை""",
    )

    private val GENUINE_OTP = rx(
        """\b(?:do\s+not|don'?t|dont|never)\s+(?:share|disclose|tell|give)\b""",
        """किसी\s*(?:के\s*साथ|से|को)\s*(?:साझा|शेयर)?\s*(?:न|ना|मत)""",
        """(?:न|मत)\s*(?:बताएं|बताना|बताओ)""",
        """பகிர\s*வேண்டாம்|பகிராதீர்கள்""",
    )
    private val TXN_ALERT = rx(
        """\b(?:debited|credited|withdrawn|spent|txn|transaction)\b""",
        """डेबिट|क्रेडिट|जमा\s*किए""",
        """பற்று\s*வைக்கப்|வரவு\s*வைக்கப்""",
    )
    private val DELIVERY = rx(
        """\bout\s+for\s+delivery\b|\bdelivered\b|\bshipped\b|\bdispatched\b|\btrack\s+your\s+(?:order|package)\b""",
        """\border\b.{0,20}\b(?:placed|confirmed)\b""",
        """डिलीवर|शिप\s*किया""",
        """டெலிவரி""",
    )

    /** Ordered so that ties pick the more dangerous category first. */
    private val FAMILIES = listOf(
        DIGITAL_ARREST, REMOTE_ACCESS, UPI_COLLECT, OTP_ASK, KYC, APK_LINK, PRIZE, LOOKALIKE_LINK, SHORT_LINK,
    )

    fun assess(redactedText: String): ScamAssessment {
        val text = redactedText.trim()
        if (text.isEmpty()) return ScamAssessment(0, Tier1Verdict.PASS, null, emptyList())

        val withoutNegatedAsks = NEGATED_ASK.fold(text) { acc, r -> r.replace(acc, " ") }
        val hits = FAMILIES.filter { fam ->
            fam.matches(if (fam === OTP_ASK) withoutNegatedAsks else text)
        }
        var score = hits.sumOf { it.weight }
        val names = hits.map { it.name }.toMutableList()

        if (PRIZE in hits && FEE.any { it.containsMatchIn(text) }) {
            score += W_FEE_BONUS
            names += "prize_fee"
        }
        if (score > 0 && URGENCY.any { it.containsMatchIn(text) }) {
            score += W_URGENCY
            names += "urgency"
        }
        if (hits.none { it.weight >= W_HIGH }) {
            if (GENUINE_OTP.any { it.containsMatchIn(text) }) {
                score += W_GENUINE_OTP
                names += "damp_genuine_otp"
            }
            if (TXN_ALERT.any { it.containsMatchIn(text) }) {
                score += W_TXN
                names += "damp_transaction"
            }
            if (DELIVERY.any { it.containsMatchIn(text) }) {
                score += W_DELIVERY
                names += "damp_delivery"
            }
        }
        score = score.coerceAtLeast(0)
        val verdict = when {
            score >= T_HIGH -> Tier1Verdict.SCAM
            score >= T_WEAK -> Tier1Verdict.UNSURE
            else -> Tier1Verdict.PASS
        }
        val top = if (verdict == Tier1Verdict.PASS) null else hits.maxByOrNull { it.weight }?.type
        return ScamAssessment(score, verdict, top, names)
    }
}
