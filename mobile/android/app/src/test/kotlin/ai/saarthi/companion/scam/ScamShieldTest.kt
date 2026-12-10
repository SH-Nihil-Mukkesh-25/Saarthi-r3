package ai.saarthi.companion.scam

import ai.saarthi.companion.ConsentBackingStore
import ai.saarthi.companion.ConsentKey
import ai.saarthi.companion.ConsentSource
import ai.saarthi.companion.ConsentStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream

class ScamShieldTest {

    private class Mem : ConsentBackingStore {
        val v = mutableMapOf<String, String>()
        override fun read(key: String) = v[key]
        override fun write(key: String, value: String) { v[key] = value }
    }

    private class FakeTier2(var result: Tier2Result?) : Tier2Checker {
        val seen = mutableListOf<String>()
        override fun check(text: CompanionRedactedText, source: MessageSource, tier1Score: Double, lang: String): Tier2Result? {
            seen += text.value
            return result
        }
    }

    private var now = 1_000_000L
    private var inCall = false
    private var familyCallable = true
    private val consent = ConsentStore(Mem(), clock = { now })
    private val remote = RemoteAccessTracker(packages = { setOf("com.anydesk.anydeskandroid") }, clock = { now })
    private val tier2 = FakeTier2(null)
    private val shield = ScamShield(
        consent = consent,
        callActive = { inCall },
        remote = remote,
        tier2 = tier2,
        familyCallable = { familyCallable },
        clock = { now },
    )

    private val kyc = "Dear customer your KYC has expired, account will be blocked today"
    private val unsure = "Congratulations! You have won a lottery of 25 lakh"

    private fun consentOn() = consent.set(ConsentKey.SCAM_READ_MESSAGES, true, ConsentSource.SETTINGS)

    @Test
    fun consentOffMeansScreenAndNotificationTextIsIgnored() {
        assertNull(shield.onMessageText(kyc, MessageSource.SMS, "en"))
        assertNull(shield.onMessageText(kyc, MessageSource.SCREEN, "en"))
    }

    @Test
    fun shareWorksWithConsentOff() {
        val w = shield.onMessageText(kyc, MessageSource.SHARE, "en")
        assertNotNull(w)
        assertEquals("scam.warn.kyc", w!!.lineKey)
    }

    @Test
    fun scamTextGivesAWarningFollowUpsAndAFamilyEvent() {
        consentOn()
        val w = shield.onMessageText(kyc, MessageSource.SMS, "en")!!
        assertEquals(ScamType.KYC, w.scamType)
        assertEquals(ShieldSeverity.WARN, w.severity)
        assertEquals(listOf(FollowUp.CALL_FAMILY, FollowUp.HELPLINE_1930), w.followUps)
        assertEquals("scam_flagged", w.event.kind)
        assertEquals(mapOf("scam_type" to "kyc", "source" to "sms"), w.event.params)
        assertEquals(emptyList<String>(), w.event.validate())
    }

    @Test
    fun noFamilyMeansNoCallFamilyFollowUp() {
        consentOn()
        familyCallable = false
        assertEquals(listOf(FollowUp.HELPLINE_1930), shield.onMessageText(kyc, MessageSource.SMS, "en")!!.followUps)
    }

    @Test
    fun sameMessageWarnsOncePerHour() {
        consentOn()
        assertNotNull(shield.onMessageText(kyc, MessageSource.SMS, "en"))
        assertNull(shield.onMessageText(kyc, MessageSource.WHATSAPP, "en"))
        now += ScamShield.DEDUP_MS + 1
        assertNotNull(shield.onMessageText(kyc, MessageSource.SMS, "en"))
    }

    @Test
    fun revokingConsentClearsTheCache() {
        consentOn()
        assertNotNull(shield.onMessageText(kyc, MessageSource.SMS, "en"))
        consent.set(ConsentKey.SCAM_READ_MESSAGES, false, ConsentSource.SETTINGS)
        assertEquals(0, shield.cachedCount())
        consentOn()
        assertNotNull(shield.onMessageText(kyc, MessageSource.SMS, "en"))
    }

    @Test
    fun scamDuringACallIsHigh() {
        consentOn()
        inCall = true
        val w = shield.onMessageText(kyc, MessageSource.SMS, "en")!!
        assertEquals(ShieldSeverity.HIGH, w.severity)
        assertEquals("scam.high", w.lineKey)
        assertEquals("scam_high", w.event.kind)
        assertEquals("high", w.event.severity)
    }

    @Test
    fun remoteAccessAfterAScamEscalatesOnceWithinTenMinutes() {
        consentOn()
        assertEquals(ShieldSeverity.WARN, shield.onMessageText(kyc, MessageSource.SMS, "en")!!.severity)
        now += 60_000
        remote.onForegroundPackage("com.anydesk.anydeskandroid")
        val high = shield.onContextChanged()
        assertNotNull(high)
        assertEquals(ShieldSeverity.HIGH, high!!.severity)
        assertEquals(ScamType.KYC, high.scamType)
        assertNull(shield.onContextChanged())
    }

    @Test
    fun contextLaterThanTenMinutesDoesNotEscalate() {
        consentOn()
        shield.onMessageText(kyc, MessageSource.SMS, "en")
        now += RemoteAccessTracker.HIGH_WINDOW_MS + 1
        inCall = true
        assertNull(shield.onContextChanged())
    }

    @Test
    fun unsureAsksTier2WithRedactedTextOnly() {
        consentOn()
        tier2.result = Tier2Result(ScamType.PRIZE, 0.9, fallback = null)
        val w = shield.onMessageText("$unsure. OTP 482913", MessageSource.SMS, "en")!!
        assertFalse(w.soft)
        assertEquals("scam.warn.prize", w.lineKey)
        assertEquals(1, tier2.seen.size)
        assertFalse(tier2.seen[0].contains("482913"))
    }

    @Test
    fun unsureThatTier2CallsCleanPasses() {
        consentOn()
        tier2.result = Tier2Result(null, 0.8, fallback = null)
        assertNull(shield.onMessageText(unsure, MessageSource.SMS, "en"))
    }

    @Test
    fun unsureWithTier2FallbackOrNoNetworkGivesTheSofterLineAndStillAnEvent() {
        consentOn()
        tier2.result = Tier2Result(null, 0.0, fallback = "timeout")
        val w = shield.onMessageText(unsure, MessageSource.SMS, "en")!!
        assertTrue(w.soft)
        assertEquals("scam.warn.soft", w.lineKey)
        assertEquals("scam_flagged", w.event.kind)
        tier2.result = null
        assertTrue(shield.onMessageText("$unsure today", MessageSource.SMS, "en")!!.soft)
    }

    @Test
    fun benignTextPasses() {
        consentOn()
        assertNull(shield.onMessageText("482913 is your OTP. Do not share it with anyone.", MessageSource.SMS, "en"))
    }

    @Test
    fun notificationIntakeDropsBeforeReadingText() {
        var reads = 0
        var on = false
        val intake = NotificationIntake(allowlist = { setOf("com.whatsapp") }, consentOn = { on })
        assertNull(intake.accept("com.example.game") { reads++; listOf("x") })
        assertNull(intake.accept(null) { reads++; listOf("x") })
        assertNull(intake.accept("com.whatsapp") { reads++; listOf("x") })
        assertEquals(0, reads)
        on = true
        assertEquals("hello there", intake.accept("com.whatsapp") { reads++; listOf("hello", "there") })
        assertEquals(1, reads)
        assertEquals(MessageSource.WHATSAPP, NotificationIntake.sourceFor("com.whatsapp.w4b"))
        assertEquals(MessageSource.SMS, NotificationIntake.sourceFor("com.google.android.apps.messaging"))
    }

    @Test
    fun nothingIsPrintedOrLogged() {
        val sentinel = "SENTINELMSG7731"
        val out = ByteArrayOutputStream()
        val oldOut = System.out
        val oldErr = System.err
        System.setOut(PrintStream(out))
        System.setErr(PrintStream(out))
        try {
            consentOn()
            inCall = true
            tier2.result = Tier2Result(null, 0.0, fallback = "unavailable")
            shield.onMessageText("$sentinel your KYC has expired, account will be blocked", MessageSource.SMS, "en")
            shield.onMessageText("$sentinel you have won a lottery of 5 lakh", MessageSource.WHATSAPP, "en")
            NotificationIntake(allowlist = { setOf("com.whatsapp") }, consentOn = { true })
                .accept("com.whatsapp") { listOf(sentinel) }
        } finally {
            System.setOut(oldOut)
            System.setErr(oldErr)
        }
        assertFalse(out.toString().contains(sentinel))
    }
}
