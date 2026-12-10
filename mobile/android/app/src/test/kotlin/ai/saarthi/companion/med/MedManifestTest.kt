package ai.saarthi.companion.med

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Guards the manifest surface the medicine reminder added (rule R: only the approved permissions). */
class MedManifestTest {
    private val manifest: String by lazy {
        listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.exists() }.readText()
    }

    private fun block(name: String): String = manifest.substringAfter("android:name=\"$name\"").substringBefore(">")

    @Test
    fun onlyApprovedPermissionsAndNothingForbidden() {
        val permissions = Regex("<uses-permission android:name=\"android\\.permission\\.([A-Z_]+)\"").findAll(manifest).map { it.groupValues[1] }.toSet()
        val expected = setOf(
            "INTERNET", "ACCESS_NETWORK_STATE", "READ_PHONE_STATE", "RECORD_AUDIO", "FOREGROUND_SERVICE",
            "FOREGROUND_SERVICE_MICROPHONE", "FOREGROUND_SERVICE_SPECIAL_USE", "POST_NOTIFICATIONS",
            "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", "SYSTEM_ALERT_WINDOW",
            // Phase 4, approved list.
            "SCHEDULE_EXACT_ALARM", "USE_FULL_SCREEN_INTENT", "RECEIVE_BOOT_COMPLETED", "VIBRATE", "WAKE_LOCK",
        )
        assertEquals(expected, permissions)
        listOf("SMS", "CALL_LOG", "CONTACTS", "CALL_PHONE", "BIND_NOTIFICATION_LISTENER_SERVICE", "USE_EXACT_ALARM").forEach {
            assertFalse(it, manifest.contains(it))
        }
    }

    @Test
    fun reminderComponentsAreNotExportedExceptTheSystemReceiver() {
        listOf(".companion.med.MedReminderActivity", ".companion.med.MedAlarmReceiver", ".companion.med.MedActionReceiver").forEach {
            assertTrue(it, "android:exported=\"false\"" in block(it))
        }
        val system = manifest.substringAfter("android:name=\".companion.med.MedSystemReceiver\"").substringBefore("</receiver>")
        listOf("BOOT_COMPLETED", "MY_PACKAGE_REPLACED", "TIME_SET", "TIMEZONE_CHANGED").forEach {
            assertTrue(it, "android.intent.action.$it\"" in system)
        }
    }
}
