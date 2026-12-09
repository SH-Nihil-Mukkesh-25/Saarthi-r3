package ai.saarthi.accessibility

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Device run J1_en_fix3 (Redmi, MIUI, 2026-12-10): the HOME query also returns
 * com.android.settings/.FallbackHome, the direct-boot placeholder. Counting Settings as a
 * launcher made the "Open Settings" step (pre = launcher) match inside Settings, so the session
 * re-anchored back to step 1 and never reached the WLAN step.
 */
class LauncherPackagesTest {

    @Test
    fun `settings fallback home is not a launcher`() {
        val handlers = listOf(
            "com.miui.home" to "com.miui.home.launcher.Launcher",
            "app.lawnchair" to "app.lawnchair.LawnchairLauncher",
            "com.android.settings" to "com.android.settings.FallbackHome",
        )
        assertEquals(setOf("com.miui.home", "app.lawnchair"), SaarthiAccessibilityService.launcherPackagesFrom(handlers))
    }
}
