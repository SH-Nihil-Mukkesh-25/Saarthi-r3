package ai.saarthi.companion.scam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DialFollowUpTest {

    @Test
    fun helplineAndFamilyNumbersBecomeTelUris() {
        assertEquals("tel:1930", DialFollowUp.telUri(ScamShield.HELPLINE))
        assertEquals("tel:+919876543210", DialFollowUp.telUri("+91 98765 43210"))
    }

    @Test
    fun anythingThatIsNotAPhoneNumberIsRefused() {
        assertNull(DialFollowUp.telUri(""))
        assertNull(DialFollowUp.telUri("12"))
        assertNull(DialFollowUp.telUri("*#06#"))
        assertNull(DialFollowUp.telUri("1930;ussd"))
        assertNull(DialFollowUp.telUri("+91 98765 43210 x"))
    }
}
