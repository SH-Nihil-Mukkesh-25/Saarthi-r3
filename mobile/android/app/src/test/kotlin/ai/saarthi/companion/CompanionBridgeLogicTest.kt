package ai.saarthi.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionBridgeLogicTest {

    private class Mem : ConsentBackingStore {
        val v = mutableMapOf<String, String>()
        override fun read(key: String) = v[key]
        override fun write(key: String, value: String) { v[key] = value }
    }

    private val consent = ConsentStore(Mem(), clock = { 42L })
    private val lines = TemplateLines(mapOf(
        "en" to mapOf(
            "consent.scam_read_messages.disclosure" to TemplateLines.Entry("Say yes to turn this on.", "ok"),
            "family.connected" to TemplateLines.Entry("{family} is now connected.", "ok"),
        ),
        "ta" to mapOf("consent.scam_read_messages.disclosure" to TemplateLines.Entry("ஆம் என்று சொல்லுங்கள்.", "NEEDS NATIVE REVIEW")),
    ))
    private var family: Triple<String?, String?, String?>? = null
    private var cleared = false
    private val logic = CompanionBridgeLogic(consent, lines, { id, name, phone -> family = Triple(id, name, phone) }, clearFamily = { cleared = true })

    @Test
    fun everyConsentStartsOff() {
        @Suppress("UNCHECKED_CAST")
        val all = logic.handle("getConsents", emptyMap()) as Map<String, Boolean>
        assertEquals(ConsentKey.values().map { it.wire }.toSet(), all.keys)
        assertTrue(all.values.none { it })
    }

    @Test
    fun setConsentRecordsSourceAndCanBeRevoked() {
        assertEquals(true, logic.handle("setConsent", mapOf("key" to "scam_read_messages", "on" to true, "source" to "voice")))
        assertTrue(consent.isOn(ConsentKey.SCAM_READ_MESSAGES))
        assertEquals(ConsentSource.VOICE, consent.record(ConsentKey.SCAM_READ_MESSAGES)!!.source)
        logic.handle("setConsent", mapOf("key" to "scam_read_messages", "on" to false, "source" to "settings"))
        assertFalse(consent.isOn(ConsentKey.SCAM_READ_MESSAGES))
    }

    @Test
    fun badConsentArgumentsAreRefused() {
        assertEquals(false, logic.handle("setConsent", mapOf("key" to "read_everything", "on" to true, "source" to "settings")))
        assertEquals(false, logic.handle("setConsent", mapOf("key" to "scam_read_messages", "on" to "yes", "source" to "settings")))
        assertEquals(false, logic.handle("setConsent", mapOf("key" to "scam_read_messages", "on" to true, "source" to "web")))
        assertFalse(consent.isOn(ConsentKey.SCAM_READ_MESSAGES))
    }

    @Test
    fun disclosureComesFromVettedLines() {
        assertEquals("ஆம் என்று சொல்லுங்கள்.", logic.handle("getDisclosure", mapOf("key" to "scam_read_messages", "lang" to "ta")))
        assertNull(logic.handle("getDisclosure", mapOf("key" to "nope", "lang" to "en")))
    }

    @Test
    fun familyLinkIsPassedThroughAndUnknownMethodsAreNotHandled() {
        logic.handle("setFamilyLink", mapOf("familyId" to "fam-1", "name" to "Karthik", "phone" to "+91 98765 43210"))
        assertEquals(Triple("fam-1", "Karthik", "+91 98765 43210"), family)
        assertEquals(CompanionBridgeLogic.NOT_IMPLEMENTED, logic.handle("deleteEverything", emptyMap()))
    }

    @Test
    fun getLineFillsPlaceholdersFromStringVarsOnly() {
        assertEquals(
            "Kavya is now connected.",
            logic.handle("getLine", mapOf("key" to "family.connected", "lang" to "ta", "vars" to mapOf("family" to "Kavya", "n" to 3))),
        )
        assertNull(logic.handle("getLine", mapOf("key" to "no.such.line", "lang" to "en")))
    }

    @Test
    fun clearFamilyLinkForgetsTheFamily() {
        assertEquals(true, logic.handle("clearFamilyLink", emptyMap()))
        assertTrue(cleared)
    }

    @Test
    fun medMethodsGoOnlyToTheMedBridge() {
        assertEquals(CompanionBridgeLogic.NOT_IMPLEMENTED, logic.handle("med.list", emptyMap()))
        assertEquals(CompanionBridgeLogic.NOT_IMPLEMENTED, logic.handle("memory.people", emptyMap()))
    }

    private class FakeBanner : TaskBanner {
        var shown: TaskBanner.Text? = null
        var hidden = 0
        var allowed = true
        override fun show(text: TaskBanner.Text): Boolean {
            if (!allowed) return false
            shown = text
            return true
        }
        override fun hide() { hidden++ }
    }

    @Test
    fun taskBannerShowsTheLineAndHides() {
        val banner = FakeBanner()
        val withBanner = CompanionBridgeLogic(consent, lines, { _, _, _ -> }, taskBanner = banner)
        val args = mapOf("title" to "Saarthi", "line" to "Kavya wants to teach you a video call.", "open" to "Open", "later" to "Later")
        assertEquals(true, withBanner.handle("family.showTaskBanner", args))
        assertEquals("Kavya wants to teach you a video call.", banner.shown?.line)
        assertEquals("Open", banner.shown?.open)
        assertEquals(true, withBanner.handle("family.hideTaskBanner", emptyMap()))
        assertEquals(1, banner.hidden)
    }

    @Test
    fun taskBannerRefusesABlankLineOrNoOverlayPermission() {
        val banner = FakeBanner()
        val withBanner = CompanionBridgeLogic(consent, lines, { _, _, _ -> }, taskBanner = banner)
        assertEquals(false, withBanner.handle("family.showTaskBanner", mapOf("line" to "  ")))
        banner.allowed = false
        assertEquals(false, withBanner.handle("family.showTaskBanner", mapOf("line" to "Hello", "title" to "S", "open" to "O", "later" to "L")))
        assertNull(banner.shown)
    }

    @Test
    fun taskBannerWithoutAnOverlayIsNotImplemented() {
        assertEquals(CompanionBridgeLogic.NOT_IMPLEMENTED, logic.handle("family.showTaskBanner", mapOf("line" to "x")))
    }

    @Test
    fun memoryShareConsentAndMemoryOffReachTheFamilySync() {
        val shared = mutableListOf<Boolean>()
        var changed = 0
        val l = CompanionBridgeLogic(
            consent, lines, { _, _, _ -> },
            onMemoryChanged = { changed++ },
            onMemoryShareConsent = { shared += it },
        )
        assertEquals(true, l.handle("setConsent", mapOf("key" to "memory_family_share", "on" to true, "source" to "settings")))
        assertTrue(consent.isOn(ConsentKey.MEMORY_FAMILY_SHARE))
        l.handle("setConsent", mapOf("key" to "memory_family_share", "on" to false, "source" to "settings"))
        assertEquals(listOf(true, false), shared)
        l.handle("setConsent", mapOf("key" to "memory_save", "on" to false, "source" to "settings"))
        assertEquals(1, changed)
    }
}
