package ai.saarthi.safety

import ai.saarthi.screen.ScreenNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScamGuardTextTest {

    private fun node(text: String) = ScreenNormalizer.RawNode(
        text = text,
        desc = null,
        viewId = null,
        role = "text",
        boundsNorm = listOf(0.1, 0.2, 0.9, 0.3),
        clickable = false,
        checked = null,
        visible = true,
    )

    @Test
    fun detects_digital_arrest_kyc_apk_lottery_and_otp_in_en_ta_hi() {
        val digitalArrest = ScamGuard.assessText(
            "CBI Digital Arrest order: stay on Skype and pay fine",
            language = "en",
        )
        assertTrue(digitalArrest.triggered)
        assertEquals("scam_digital_arrest", digitalArrest.reason)

        val kycTa = ScamGuard.assessText(
            "உங்கள் வங்கி கேஒய்சி கணக்கு இன்று முடக்கப்படும்",
            language = "ta",
        )
        assertTrue(kycTa.triggered)
        assertEquals("scam_fake_kyc", kycTa.reason)

        val apkHi = ScamGuard.assessText(
            "तुरंत support.apk डाउनलोड करें और OTP बताएं",
            language = "hi",
        )
        assertTrue(apkHi.triggered)

        val lotteryEn = ScamGuard.assessText(
            "Congratulations! You won a lottery prize. Claim reward now",
            language = "en",
        )
        assertTrue(lotteryEn.triggered)
        assertEquals("scam_lottery_prize", lotteryEn.reason)
    }

    @Test
    fun visibleNodes_catches_on_screen_scam_and_ignores_benign_ui() {
        val scamNodes = listOf(
            node("Chats"),
            node("Dear customer, bank account blocked. Update KYC immediately or SIM suspended"),
        )
        val alert = ScamGuard.assessVisibleNodes(scamNodes, language = "en")
        assertTrue(alert.triggered)

        val benignNodes = listOf(
            node("Settings"),
            node("Display & Brightness"),
            node("Font size"),
        )
        val safe = ScamGuard.assessVisibleNodes(benignNodes, language = "en")
        assertFalse(safe.triggered)
    }
}
