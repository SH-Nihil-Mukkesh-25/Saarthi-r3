package ai.saarthi.overlay

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Parity with mobile/design_tokens.json (shared with Flutter) + the contrast contract. */
class SaarthiTokensTest {

    private val spec: JSONObject by lazy {
        val candidates = listOf("../../design_tokens.json", "../design_tokens.json", "mobile/design_tokens.json")
        val f = candidates.map(::File).first { it.exists() }
        JSONObject(f.readText())
    }

    private fun lum(argb: Int): Double {
        fun ch(v: Int): Double {
            val c = v / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch((argb shr 16) and 0xFF) + 0.7152 * ch((argb shr 8) and 0xFF) + 0.0722 * ch(argb and 0xFF)
    }

    private fun contrast(a: Int, b: Int): Double {
        val la = lum(a); val lb = lum(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun hex(argb: Int) = String.format("%06X", argb and 0xFFFFFF)

    @Test
    fun palettesMatchSharedSpec() {
        for ((mode, palette) in listOf("light" to SaarthiTokens.LIGHT, "dark" to SaarthiTokens.DARK)) {
            val expected = spec.getJSONObject(mode)
            val actual = palette.asMap()
            val keys = expected.keys().asSequence().toSet()
            assertEquals("$mode keys", keys, actual.keys)
            for (k in keys) assertEquals("$mode $k", expected.getString(k), hex(actual.getValue(k)))
        }
    }

    @Test
    fun palettesMeetContrastContract() {
        val pairs = spec.getJSONArray("contrast")
        for ((mode, palette) in listOf("light" to SaarthiTokens.LIGHT, "dark" to SaarthiTokens.DARK)) {
            val c = palette.asMap()
            for (i in 0 until pairs.length()) {
                val p = pairs.getJSONArray(i)
                val ratio = contrast(c.getValue(p.getString(0)), c.getValue(p.getString(1)))
                assertTrue("$mode ${p.getString(0)}/${p.getString(1)} = $ratio", ratio >= p.getDouble(2))
            }
        }
    }

    @Test
    fun overlayTokensMatchSpecAndClamp() {
        val o = spec.getJSONObject("overlay")
        val d = OverlayTokens()
        assertEquals(o.getDouble("scrimOpacity").toFloat(), d.scrimOpacity, 0.0001f)
        assertEquals(o.getDouble("ringThicknessDp").toFloat(), d.ringThicknessDp, 0.0001f)
        assertEquals(o.getDouble("ringCornerRadiusDp").toFloat(), d.ringCornerRadiusDp, 0.0001f)
        assertEquals(o.getDouble("spotlightPaddingDp").toFloat(), d.spotlightPaddingDp, 0.0001f)
        assertEquals(o.getInt("calloutMaxWords"), d.calloutMaxWords)
        assertEquals(o.getLong("idleOfferMs"), d.idleOfferMs)
        assertEquals(0.6f, OverlayTokens(scrimOpacity = 0.95f).effectiveScrimOpacity, 0.0001f)
        assertEquals(0f, OverlayTokens(scrimOpacity = -1f).effectiveScrimOpacity, 0.0001f)
        assertEquals((0.45f * 255).toInt(), d.scrimAlpha255)
    }

    @Test
    fun sizesMatchSpec() {
        val s = spec.getJSONObject("size")
        assertEquals(s.getInt("minTarget"), SaarthiTokens.MIN_TARGET_DP)
        assertEquals(s.getInt("primaryButton"), SaarthiTokens.PRIMARY_BUTTON_DP)
        assertEquals(spec.getJSONObject("type").getInt("body"), SaarthiTokens.BODY_SP)
    }
}
