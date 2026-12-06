package ai.saarthi.resolve

import android.content.Intent
import android.provider.AlarmClock
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SafeIntentShortcutsTest {

    @Test
    fun `resolves allowlisted settings and app details screens`() {
        val wifi = SafeIntentShortcuts.resolveSpec("OPEN_WIFI")
        assertNotNull(wifi)
        assertEquals(Settings.ACTION_WIFI_SETTINGS, wifi!!.action)

        val bt = SafeIntentShortcuts.resolveSpec("OPEN_BLUETOOTH")
        assertEquals(Settings.ACTION_BLUETOOTH_SETTINGS, bt?.action)

        val appInfo = SafeIntentShortcuts.resolveSpec("OPEN_APP_DETAILS:com.whatsapp")
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appInfo?.action)
        assertEquals("package:com.whatsapp", appInfo?.dataUri)
    }

    @Test
    fun `resolves alarm shortcut with EXTRA_SKIP_UI strictly false`() {
        val alarm = SafeIntentShortcuts.resolveSpec("OPEN_ALARM:07:30")
        assertNotNull(alarm)
        assertEquals(AlarmClock.ACTION_SET_ALARM, alarm!!.action)
        assertEquals(7, alarm.extras[AlarmClock.EXTRA_HOUR])
        assertEquals(30, alarm.extras[AlarmClock.EXTRA_MINUTES])
        assertEquals(false, alarm.extras[AlarmClock.EXTRA_SKIP_UI])

        val alarmsList = SafeIntentShortcuts.resolveSpec("OPEN_ALARM")
        assertEquals(AlarmClock.ACTION_SHOW_ALARMS, alarmsList?.action)
    }

    @Test
    fun `resolves dialer prefill strictly with ACTION_DIAL and blocks dangerous schemes`() {
        val dial = SafeIntentShortcuts.resolveSpec("PREFILL_DIALER:+919876543210")
        assertNotNull(dial)
        assertEquals(Intent.ACTION_DIAL, dial!!.action)
        assertEquals("tel:+919876543210", dial.dataUri)

        assertNull(SafeIntentShortcuts.resolveSpec("android.intent.action.CALL"))
        assertNull(SafeIntentShortcuts.resolveSpec("PREFILL_DIALER:*99#"))
        assertNull(SafeIntentShortcuts.resolveSpec("upi://pay?pa=fraud@upi"))
        assertNull(SafeIntentShortcuts.resolveSpec("OPEN_APP_DETAILS:com.phonepe.app"))
    }
}
