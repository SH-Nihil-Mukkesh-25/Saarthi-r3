package ai.saarthi.companion.scam

import ai.saarthi.screen.Redactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Table-driven: one row per rule family and language. Text is redacted first, as on the phone. */
class ScamRuleEngineTest {

    private data class Row(val lang: String, val text: String, val verdict: Tier1Verdict, val type: ScamType?)

    private fun check(rows: List<Row>) {
        rows.forEach { row ->
            val a = ScamRuleEngine.assess(Redactor.redactForCompanion(row.text))
            assertEquals("[${row.lang}] ${row.text} -> $a", row.verdict, a.verdict)
            if (row.type != null) assertEquals("[${row.lang}] ${row.text}", row.type, a.topType)
        }
    }

    @Test
    fun otpRequest() = check(
        listOf(
            Row("en", "Sir please share the OTP you just received to complete verification", Tier1Verdict.SCAM, ScamType.OTP),
            Row("en", "Tell me the code that came on your phone", Tier1Verdict.SCAM, ScamType.OTP),
            Row("hi", "आपके फोन पर आया ओटीपी बताइए", Tier1Verdict.SCAM, ScamType.OTP),
            Row("hi-mix", "Madam jo OTP aaya hai woh bata do jaldi", Tier1Verdict.SCAM, ScamType.OTP),
            Row("ta", "உங்கள் போனுக்கு வந்த ஓடிபியை சொல்லுங்கள்", Tier1Verdict.SCAM, ScamType.OTP),
            Row("ta-mix", "Amma OTP vandhurukkum, adha sollunga", Tier1Verdict.SCAM, ScamType.OTP),
        ),
    )

    @Test
    fun kycThreat() = check(
        listOf(
            Row("en", "Dear customer your KYC has expired, account will be blocked today", Tier1Verdict.SCAM, ScamType.KYC),
            Row("en", "Your electricity connection will be disconnected tonight, update details", Tier1Verdict.SCAM, ScamType.KYC),
            Row("hi", "आपका केवाईसी अपडेट नहीं है, खाता आज बंद हो जाएगा", Tier1Verdict.SCAM, ScamType.KYC),
            Row("hi-mix", "Aapka account band ho jayega, KYC update karo", Tier1Verdict.SCAM, ScamType.KYC),
            Row("ta", "உங்கள் வங்கி கணக்கு இன்று முடக்கப்படும், கேஒய்சி புதுப்பிக்கவும்", Tier1Verdict.SCAM, ScamType.KYC),
        ),
    )

    @Test
    fun prizeNeedsAFeeToBeAScamAloneItIsUnsure() = check(
        listOf(
            Row("en", "Congratulations! You have won a lottery of 25 lakh", Tier1Verdict.UNSURE, ScamType.PRIZE),
            Row("en", "You have won a prize of 25 lakh. Pay processing fee to claim", Tier1Verdict.SCAM, ScamType.PRIZE),
            Row("hi", "बधाई हो, आपने लॉटरी जीती है। इनाम पाने के लिए प्रोसेसिंग फीस जमा करें", Tier1Verdict.SCAM, ScamType.PRIZE),
            Row("ta", "நீங்கள் லாட்டரி பரிசு வென்றுள்ளீர்கள். பரிசு பெற கட்டணம் செலுத்தவும்", Tier1Verdict.SCAM, ScamType.PRIZE),
        ),
    )

    @Test
    fun digitalArrest() = check(
        listOf(
            Row("en", "This is CBI. A parcel in your name was seized with drugs. Stay on video call", Tier1Verdict.SCAM, ScamType.DIGITAL_ARREST),
            Row("en", "You are under digital arrest, do not disconnect", Tier1Verdict.SCAM, ScamType.DIGITAL_ARREST),
            Row("hi", "मैं पुलिस से बोल रहा हूँ, आपके नाम पर वारंट है, वीडियो कॉल पर रहिए", Tier1Verdict.SCAM, ScamType.DIGITAL_ARREST),
            Row("ta", "நான் சிபிஐ அதிகாரி, உங்கள் பெயரில் கைது வாரண்ட் உள்ளது", Tier1Verdict.SCAM, ScamType.DIGITAL_ARREST),
        ),
    )

    @Test
    fun remoteAccessInstall() = check(
        listOf(
            Row("en", "To get your refund please install AnyDesk and tell me the code", Tier1Verdict.SCAM, null),
            Row("en", "Download QuickSupport from Play Store so I can help", Tier1Verdict.SCAM, ScamType.REMOTE_ACCESS),
            Row("hi", "रिफंड के लिए AnyDesk डाउनलोड करें", Tier1Verdict.SCAM, ScamType.REMOTE_ACCESS),
            Row("ta", "TeamViewer பதிவிறக்கம் செய்யுங்கள், நான் உதவுகிறேன்", Tier1Verdict.SCAM, ScamType.REMOTE_ACCESS),
        ),
    )

    @Test
    fun upiCollectMyth() = check(
        listOf(
            Row("en", "Enter your UPI PIN to receive the money", Tier1Verdict.SCAM, ScamType.UPI_COLLECT),
            Row("en", "Accept the collect request to get your refund", Tier1Verdict.SCAM, ScamType.UPI_COLLECT),
            Row("hi", "पैसे पाने के लिए अपना पिन डालें", Tier1Verdict.SCAM, ScamType.UPI_COLLECT),
            Row("ta", "பணம் பெற உங்கள் PIN போடுங்க", Tier1Verdict.SCAM, ScamType.UPI_COLLECT),
        ),
    )

    @Test
    fun suspiciousLinkIsUnsureAloneAndScamWithUrgency() = check(
        listOf(
            Row("en", "Check this bit.ly/3xYzAb", Tier1Verdict.UNSURE, ScamType.PHISHING_LINK),
            Row("en", "Download the app from http://sbi-kyc-update.xyz/app.apk immediately", Tier1Verdict.SCAM, ScamType.PHISHING_LINK),
        ),
    )

    @Test
    fun urgencyAloneIsNothing() = check(
        listOf(
            Row("en", "Come home immediately, dinner is ready", Tier1Verdict.PASS, null),
            Row("hi", "तुरंत घर आ जाओ", Tier1Verdict.PASS, null),
        ),
    )

    @Test
    fun benignMessagesPass() = check(
        listOf(
            Row("en", "482913 is your OTP for login. Do not share it with anyone. - SBI", Tier1Verdict.PASS, null),
            Row("en", "Rs 500 debited from A/c XX1234 on 10-Dec via UPI. Not you? Call bank", Tier1Verdict.PASS, null),
            Row("en", "Your order has been shipped and is out for delivery today", Tier1Verdict.PASS, null),
            Row("hi", "आपका ओटीपी 7788 है। इसे किसी के साथ साझा न करें", Tier1Verdict.PASS, null),
            Row("ta", "உங்கள் ஓடிபி 5521. இதை யாருடனும் பகிர வேண்டாம்", Tier1Verdict.PASS, null),
            Row("en", "Happy birthday Amma! See you on Sunday", Tier1Verdict.PASS, null),
            Row("en", "", Tier1Verdict.PASS, null),
        ),
    )

    @Test
    fun aScamStaysAScamEvenWithADoNotShareLine() {
        val a = ScamRuleEngine.assess("Do not share with anyone else. Send OTP to this number now")
        assertEquals(Tier1Verdict.SCAM, a.verdict)
        assertEquals(ScamType.OTP, a.topType)
    }

    @Test
    fun scoreIsNormalisedForTier2() {
        val a = ScamRuleEngine.assess("Congratulations! You have won a lottery of 25 lakh")
        assertTrue(a.normalizedScore in 0.0..1.0)
        assertTrue(ScamRuleEngine.assess("Enter UPI PIN to receive money now urgently").normalizedScore <= 1.0)
    }
}
