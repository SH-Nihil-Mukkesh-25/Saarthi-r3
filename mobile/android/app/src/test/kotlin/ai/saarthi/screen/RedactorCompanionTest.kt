package ai.saarthi.screen

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RedactorCompanionTest {

    private val digitRun = Regex("""\d{4,}""")
    private val spacedGroup = Regex("""\d{4}[\s-]\d{4}""")

    @Test
    fun knownSensitiveValuesAreMasked() {
        listOf(
            "Your OTP is 482913. Do not share it.",
            "482913 is your one time password",
            "உங்கள் ஓடிபி 5521 யாருடனும் பகிர வேண்டாம்",
            "आपका ओटीपी 778812 है",
            "Aadhaar 2345 6789 0123 linked",
            "Aadhaar 234567890123",
            "card 4111 1111 1111 1111 blocked",
            "account no 123456789012 frozen",
            "enter UPI PIN 1234 to receive money",
        ).forEach { raw ->
            val out = Redactor.redactForCompanion(raw)
            assertFalse("$raw -> $out", digitRun.containsMatchIn(out))
        }
        assertFalse(Redactor.redactForCompanion("PAN ABCDE1234F").contains("ABCDE1234F"))
    }

    @Test
    fun wordsSurviveSoTheRuleEngineStillWorks() {
        val out = Redactor.redactForCompanion("KYC expired, account will be blocked today, share OTP 9911")
        assertTrue(out.contains("KYC expired"))
        assertTrue(out.contains("blocked today"))
        assertFalse(out.contains("9911"))
    }

    @Test
    fun propertyNoSensitiveDigitRunSurvives() {
        val rng = Random(20261210)
        val words = listOf("otp", "code", "pin", "account", "card", "aadhaar", "hello", "bank", "ओटीपी", "ஓடிபி")
        repeat(500) {
            val parts = (1..rng.nextInt(1, 9)).map {
                if (rng.nextBoolean()) {
                    words[rng.nextInt(words.size)]
                } else {
                    val n = rng.nextInt(4, 20)
                    val digits = (1..n).map { "0123456789"[rng.nextInt(10)] }.joinToString("")
                    if (n >= 8 && rng.nextInt(10) < 3) digits.chunked(4).joinToString(" ") else digits
                }
            }
            val out = Redactor.redactForCompanion(parts.joinToString(" "))
            assertFalse(out, digitRun.containsMatchIn(out))
            assertFalse(out, spacedGroup.containsMatchIn(out))
        }
    }

    @Test
    fun luhn() {
        assertTrue(Redactor.luhnOk("4111111111111111"))
        assertFalse(Redactor.luhnOk("4111111111111112"))
    }

    @Test
    fun existingRedactTextIsUnchanged() {
        // The core guide's redaction keeps its behaviour: build numbers etc. are not touched.
        assertTrue(Redactor.redactText("Build number 123456789").contains("123456789"))
    }
}
