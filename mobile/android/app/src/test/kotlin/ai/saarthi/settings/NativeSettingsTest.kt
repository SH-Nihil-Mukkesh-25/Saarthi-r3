package ai.saarthi.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** U16: native copy of the settings that guidance needs. Smart sight defaults OFF (fixes B-07 wiring). */
class NativeSettingsTest {
    @Test fun `speech rate is clamped to the supported range`() {
        assertEquals(0.6f, NativeSettings.clampRate(0.1f), 0.0001f)
        assertEquals(1.2f, NativeSettings.clampRate(5f), 0.0001f)
        assertEquals(0.85f, NativeSettings.clampRate(0.85f), 0.0001f)
        assertEquals(NativeSettings.DEFAULT_RATE, NativeSettings.clampRate(Float.NaN), 0.0001f)
    }

    @Test fun `smart sight is off unless explicitly turned on`() {
        assertFalse(NativeSettings.DEFAULT_SMART_SIGHT)
    }
}
