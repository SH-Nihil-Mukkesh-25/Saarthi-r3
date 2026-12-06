package ai.saarthi.resolve

import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings

/**
 * m5 Safe Intent Shortcuts — opens only allow-listed Settings screens, Clock alarm confirmation
 * (`EXTRA_SKIP_UI = false`), or `ACTION_DIAL` prefill (never `ACTION_CALL`, never `upi://`).
 * The user performs every final action (Save, Call, toggle).
 */
object SafeIntentShortcuts {

    data class ShortcutSpec(
        val action: String,
        val dataUri: String? = null,
        val extras: Map<String, Any> = emptyMap(),
    )

    private val BLOCKED_PACKAGES = setOf(
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.google.android.apps.nbu.paisa.user",
        "com.amazon.mShop.android.shopping",
        "com.sbi.lotusintouch",
        "com.snapwork.hdfc",
        "com.csam.icici.bank.imobile",
        "com.axis.mobile",
        "com.msf.kbank.mobile",
    )

    private val SETTINGS_ALLOWLIST = mapOf(
        "OPEN_WIFI" to Settings.ACTION_WIFI_SETTINGS,
        "OPEN_BLUETOOTH" to Settings.ACTION_BLUETOOTH_SETTINGS,
        "OPEN_DISPLAY" to Settings.ACTION_DISPLAY_SETTINGS,
        "OPEN_SOUND" to Settings.ACTION_SOUND_SETTINGS,
        "OPEN_ACCESSIBILITY" to Settings.ACTION_ACCESSIBILITY_SETTINGS,
        "OPEN_SETTINGS" to Settings.ACTION_SETTINGS,
    )

    private val SAFE_RAW_SETTINGS_ACTIONS = setOf(
        Settings.ACTION_SETTINGS,
        Settings.ACTION_WIFI_SETTINGS,
        Settings.ACTION_BLUETOOTH_SETTINGS,
        Settings.ACTION_DISPLAY_SETTINGS,
        Settings.ACTION_SOUND_SETTINGS,
        Settings.ACTION_ACCESSIBILITY_SETTINGS,
        Settings.ACTION_LOCALE_SETTINGS,
        Settings.ACTION_DATE_SETTINGS,
        Settings.ACTION_SECURITY_SETTINGS,
        Settings.ACTION_PRIVACY_SETTINGS,
    )

    private val SAFE_PHONE_RE = Regex("^\\+?[0-9]{3,16}$")

    fun resolveSpec(rawAction: String): ShortcutSpec? {
        val trimmed = rawAction.trim()
        if (trimmed.isEmpty()) return null
        val low = trimmed.lowercase()
        if (low.startsWith("upi:") || low.contains("action.call") || "skip_ui" in low) return null

        SETTINGS_ALLOWLIST[trimmed.uppercase()]?.let { act ->
            return ShortcutSpec(action = act)
        }
        if (trimmed in SAFE_RAW_SETTINGS_ACTIONS) {
            return ShortcutSpec(action = trimmed)
        }

        if (trimmed.startsWith("OPEN_APP_DETAILS:", ignoreCase = true)) {
            val pkg = trimmed.substringAfter(':').trim()
            if (pkg.isBlank() || pkg.lowercase() in BLOCKED_PACKAGES || !pkg.contains('.')) return null
            return ShortcutSpec(
                action = Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                dataUri = "package:$pkg",
            )
        }

        if (trimmed.equals("OPEN_ALARM", ignoreCase = true)) {
            return ShortcutSpec(action = AlarmClock.ACTION_SHOW_ALARMS)
        }
        if (trimmed.startsWith("OPEN_ALARM:", ignoreCase = true)) {
            val hm = trimmed.substringAfter(':').trim().split(':')
            val hour = hm.getOrNull(0)?.toIntOrNull()
            val minute = hm.getOrNull(1)?.toIntOrNull()
            if (hour == null || minute == null || hour !in 0..23 || minute !in 0..59) {
                return ShortcutSpec(action = AlarmClock.ACTION_SHOW_ALARMS)
            }
            return ShortcutSpec(
                action = AlarmClock.ACTION_SET_ALARM,
                extras = mapOf(
                    AlarmClock.EXTRA_HOUR to hour,
                    AlarmClock.EXTRA_MINUTES to minute,
                    AlarmClock.EXTRA_SKIP_UI to false,
                ),
            )
        }

        if (trimmed.startsWith("PREFILL_DIALER:", ignoreCase = true)) {
            val digits = trimmed.substringAfter(':').trim().replace(Regex("[\\s-]"), "")
            if (!SAFE_PHONE_RE.matches(digits)) return null
            return ShortcutSpec(
                action = Intent.ACTION_DIAL,
                dataUri = "tel:$digits",
            )
        }

        return null
    }

    fun toAndroidIntent(spec: ShortcutSpec): Intent =
        Intent(spec.action).apply {
            spec.dataUri?.let { data = Uri.parse(it) }
            for ((k, v) in spec.extras) {
                when (v) {
                    is Int -> putExtra(k, v)
                    is Boolean -> putExtra(k, v)
                    is String -> putExtra(k, v)
                }
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun resolve(rawAction: String): Intent? =
        resolveSpec(rawAction)?.let(::toAndroidIntent)
}
