package ai.saarthi.companion

import android.content.Context

/**
 * What the phone knows about its paired family. Empty until pairing exists on the phone
 * (BLOCKED-OWNER: no phone-side pairing flow yet). With no family id, family events are not sent;
 * with no phone number, "Shall I call <family>?" is not offered.
 */
interface FamilyLink {
    fun familyId(): String?
    fun familyName(): String?
    fun familyPhone(): String?
}

class PrefsFamilyLink private constructor(context: Context) : FamilyLink {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun familyId(): String? = prefs.getString(KEY_ID, null)
    override fun familyName(): String? = prefs.getString(KEY_NAME, null)
    override fun familyPhone(): String? = prefs.getString(KEY_PHONE, null)

    /** Stores the link; a phone number that is not 6..15 digits (optional +, spaces) is dropped. */
    fun set(familyId: String?, name: String?, phone: String?) {
        val cleanPhone = phone?.trim()?.takeIf { PHONE_RE.matches(it) }
        prefs.edit()
            .putString(KEY_ID, familyId?.trim()?.takeIf { it.isNotEmpty() })
            .putString(KEY_NAME, name?.trim()?.take(NAME_MAX)?.takeIf { it.isNotEmpty() })
            .putString(KEY_PHONE, cleanPhone)
            .apply()
    }

    fun clear() = prefs.edit().clear().apply()

    companion object {
        private const val PREFS = "saarthi_companion_family"
        private const val KEY_ID = "family_id"
        private const val KEY_NAME = "family_name"
        private const val KEY_PHONE = "family_phone"
        private const val NAME_MAX = 40
        private val PHONE_RE = Regex("""^\+?[0-9 ]{6,18}$""")

        @Volatile private var shared: PrefsFamilyLink? = null

        fun get(context: Context): PrefsFamilyLink = shared ?: synchronized(this) {
            shared ?: PrefsFamilyLink(context.applicationContext).also { shared = it }
        }
    }
}
