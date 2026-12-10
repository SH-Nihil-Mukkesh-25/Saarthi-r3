package ai.saarthi.companion.scam

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Guide-only follow-up: opens the dialer with the number filled in (ACTION_DIAL). The senior
 * presses call themselves. Saarthi never places a call (no ACTION_CALL, no CALL_PHONE permission).
 */
object DialFollowUp {
    private val NUMBER_RE = Regex("""^\+?[0-9]{3,15}$""")

    /** "tel:<digits>" for a plain phone number, or null for anything else (USSD codes, text). */
    fun telUri(number: String): String? {
        val compact = number.replace(" ", "")
        return if (NUMBER_RE.matches(compact)) "tel:$compact" else null
    }

    /** Returns false if the number is not valid or no dialer could be opened. */
    fun open(context: Context, number: String): Boolean {
        val uri = telUri(number) ?: return false
        return runCatching {
            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
    }
}
