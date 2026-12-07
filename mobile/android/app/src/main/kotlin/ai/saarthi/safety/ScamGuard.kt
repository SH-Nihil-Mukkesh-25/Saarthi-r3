package ai.saarthi.safety

import ai.saarthi.screen.ScreenNormalizer
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/**
 * Scam guard: pauses guidance if a phone call is active while the user opens a
 * payment/banking or remote-access app, or when pasted/shared/visible screen text
 * exhibits high-confidence EN/TA/HI scam markers. Never reads raw SMS or notifications.
 */
object ScamGuard {

    data class ScamAlert(
        val triggered: Boolean,
        val reason: String? = null,
        val speechText: String = "",
        val captionText: String = "",
        val continueLabel: String = "Continue",
        val stopLabel: String = "Stop",
    )

    private val digitalArrestRegex = Regex(
        """digital\s+arrest|cyber\s*(?:crime|police).{0,25}arrest|(?:cbi|police|court|customs).{0,35}(?:warrant|skype|video\s*call|stay\s+on\s+call)|டிஜிட்டல்\s*கைது|डिजिटल\s*अरेस्ट|सुप्रीम\s*कोर्ट\s*वारंट""",
        RegexOption.IGNORE_CASE,
    )
    private val fakeKycRegex = Regex(
        """(?:kyc|sim|bank\s*account|account).{0,35}(?:expired|blocked|suspended|deactivat|update\s+immediately)|(?:கேஒய்சி|வங்கி).{0,35}(?:முடக்க|புதுப்பிக்க)|(?:केवाईसी|बैंक\s*खाता).{0,35}(?:बंद|ब्लॉक|अपडेट)""",
        RegexOption.IGNORE_CASE,
    )
    private val apkOrOtpRegex = Regex(
        """\.apk\b|(?:download|install).{0,20}\b(?:apk|anydesk|teamviewer|quicksupport)\b|(?:share|send|tell|give)\s+(?:your\s+)?otp\b|scan\s+qr\s+to\s+(?:receive|get)\s+(?:money|cash|refund)|(?:ஏபிகே|ஓடிபி).{0,25}(?:பதிவிறக்க|பகிர)|(?:\.apk|एपीके|ओटीपी|otp).{0,25}(?:डाउनलोड|बताएं|भेजें)""",
        RegexOption.IGNORE_CASE,
    )
    private val lotteryPrizeRegex = Regex(
        """(?:won|winner|congratulations).{0,35}(?:lottery|prize|lakh|crore|reward)|(?:claim|pay|fee).{0,25}(?:lottery|prize|reward)|(?:பரிசு|லாட்டரி).{0,25}(?:வென்று|கட்டணம்)|(?:लॉटरी|इनाम).{0,25}(?:जीती|जीते|फीस)""",
        RegexOption.IGNORE_CASE,
    )

    @SuppressLint("MissingPermission", "HardwareIds")
    fun isCallActive(context: Context): Boolean {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return false

        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return false
        return try {
            @Suppress("DEPRECATION")
            val state = tm.callState
            state == TelephonyManager.CALL_STATE_OFFHOOK || state == TelephonyManager.CALL_STATE_RINGING
        } catch (_: SecurityException) {
            false
        }
    }

    fun evaluate(
        packageName: String,
        callActive: Boolean,
        language: String = "en",
        paymentPackages: Set<String> = SafetyConfigCache.sensitivePackages,
        remoteAccessPackages: Set<String> = SafetyConfigCache.remoteAccessPackages,
    ): ScamAlert {
        if (!callActive) return ScamAlert(triggered = false)
        val reason = when (packageName) {
            in remoteAccessPackages -> "call_with_remote_access"
            in paymentPackages -> "call_with_payment_app"
            else -> return ScamAlert(triggered = false)
        }
        return ScamAlert(
            triggered = true,
            reason = reason,
            speechText = speechForLanguage(language),
            captionText = captionForLanguage(language),
            continueLabel = when (language.lowercase()) {
                "ta", "ta_mixed" -> "தொடர்"
                "hi" -> "जारी रखें"
                else -> "Continue"
            },
            stopLabel = when (language.lowercase()) {
                "ta", "ta_mixed" -> "நிறுத்து"
                "hi" -> "रोकें"
                else -> "Stop"
            },
        )
    }

    private fun speechForLanguage(language: String): String = when (language.lowercase()) {
        "ta", "ta_mixed" -> "Phone-la yaaravadhu idha seiya solraangala? Bank eppavum PIN kekkaadhu."
        "hi" -> "क्या फ़ोन पर कोई आपसे यह करने को कह रहा है? बैंक कभी आपका पिन नहीं माँगते।"
        else -> "Is someone on the phone asking you to do this? Banks never ask for your PIN."
    }

    private fun captionForLanguage(language: String): String = when (language.lowercase()) {
        "ta", "ta_mixed" -> "வங்கி ஒருபோதும் PIN கேட்காது. கவனமாக இருங்கள்."
        "hi" -> "बैंक कभी आपका PIN नहीं माँगते। सावधान रहें।"
        else -> "Banks never ask for your PIN."
    }

    fun assessText(text: String, language: String = "en"): ScamAlert {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return ScamAlert(triggered = false)
        val reason = when {
            digitalArrestRegex.containsMatchIn(cleaned) -> "scam_digital_arrest"
            fakeKycRegex.containsMatchIn(cleaned) -> "scam_fake_kyc"
            apkOrOtpRegex.containsMatchIn(cleaned) -> "scam_apk_or_otp"
            lotteryPrizeRegex.containsMatchIn(cleaned) -> "scam_lottery_prize"
            else -> return ScamAlert(triggered = false)
        }
        return ScamAlert(
            triggered = true,
            reason = reason,
            speechText = textScamSpeech(language),
            captionText = textScamCaption(language),
            continueLabel = when (language.lowercase()) {
                "ta", "ta_mixed" -> "தொடர்"
                "hi" -> "जारी रखें"
                else -> "Continue"
            },
            stopLabel = when (language.lowercase()) {
                "ta", "ta_mixed" -> "நிறுத்து"
                "hi" -> "रोकें"
                else -> "Stop"
            },
        )
    }

    fun assessVisibleNodes(
        nodes: List<ScreenNormalizer.RawNode>,
        language: String = "en",
    ): ScamAlert {
        if (nodes.isEmpty()) return ScamAlert(triggered = false)
        val joined = nodes.asSequence()
            .filter { it.visible }
            .mapNotNull { it.text?.trim()?.takeIf(String::isNotEmpty) ?: it.desc?.trim()?.takeIf(String::isNotEmpty) }
            .take(40)
            .joinToString(" | ")
        return assessText(joined, language)
    }

    private fun textScamSpeech(language: String): String = when (language.lowercase()) {
        "ta", "ta_mixed" -> "Idhu scam pola theriyudhu. Panam anuppadheenga, APK app poadadheenga."
        "hi" -> "यह स्कैम लग रहा है। पैसे न भेजें और अनजान ऐप या OTP साझा न करें।"
        else -> "This looks like a scam. Do not pay, install APKs, or share your OTP."
    }

    private fun textScamCaption(language: String): String = when (language.lowercase()) {
        "ta", "ta_mixed" -> "எச்சரிக்கை: இது மோசடியாக இருக்கலாம். பணம், APK அல்லது OTP பகிராதீர்கள்."
        "hi" -> "सावधान: यह धोखाधड़ी हो सकती है। पैसे, APK या OTP साझा न करें।"
        else -> "Scam warning: Do not pay, install APK links, or share OTPs. Ask a trusted family member."
    }
}
