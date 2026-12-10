package ai.saarthi.companion.scam

import android.content.Context
import android.provider.Telephony

/**
 * S5: gate for accessibility TYPE_NOTIFICATION_STATE_CHANGED events. No SMS permission and no
 * NotificationListenerService. An event from a package outside the allowlist, or while
 * scam_read_messages is OFF, is dropped before its text is read: [accept] never calls readText then.
 * Text is never logged or stored.
 */
class NotificationIntake(
    private val allowlist: () -> Set<String>,
    private val consentOn: () -> Boolean,
) {
    fun accept(packageName: String?, readText: () -> List<CharSequence?>): String? {
        if (packageName == null || packageName !in allowlist()) return null
        if (!consentOn()) return null
        val text = readText().mapNotNull { it?.toString()?.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
        return text.take(MAX_CHARS).ifBlank { null }
    }

    companion object {
        private const val MAX_CHARS = 1000
        val MESSAGING_PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")

        fun sourceFor(packageName: String): MessageSource =
            if (packageName.startsWith("com.whatsapp")) MessageSource.WHATSAPP else MessageSource.SMS

        /** WhatsApp, WhatsApp Business and the default SMS app (no permission needed to look it up). */
        fun defaultAllowlist(context: Context): Set<String> {
            val sms = runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()
            return if (sms != null) MESSAGING_PACKAGES + sms else MESSAGING_PACKAGES
        }
    }
}
