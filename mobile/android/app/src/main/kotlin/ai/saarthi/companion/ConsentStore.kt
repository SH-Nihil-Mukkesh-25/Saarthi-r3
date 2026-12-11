package ai.saarthi.companion

import android.content.Context
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap

/** Companion consents. Every key defaults OFF and is separate (docs/contracts.md §3.2). */
enum class ConsentKey(val wire: String) {
    SCAM_READ_MESSAGES("scam_read_messages"),
    SHARE_WITH_FAMILY("share_with_family"),
    EMERGENCY_SHARING("emergency_sharing"),
    CAMERA_READING("camera_reading"),
    MEDICINE_FROM_FAMILY("medicine_from_family"),
    MEMORY_SAVE("memory_save"),
    // Maga port M1 (Tier B): the family website shows what Saarthi remembers. Needs memory_save.
    MEMORY_FAMILY_SHARE("memory_family_share"),
    ;

    companion object {
        fun fromWire(wire: String): ConsentKey? = values().firstOrNull { it.wire == wire }
    }
}

enum class ConsentSource(val wire: String) {
    VOICE("voice"),
    SETTINGS("settings"),
    ;

    companion object {
        fun fromWire(wire: String): ConsentSource? = values().firstOrNull { it.wire == wire }
    }
}

data class ConsentRecord(val key: ConsentKey, val on: Boolean, val atMs: Long, val source: ConsentSource)

interface ConsentBackingStore {
    fun read(key: String): String?
    fun write(key: String, value: String)
}

/**
 * On-device source of truth for companion consents, with revoke hooks.
 * Stored as "<1|0>|<epoch ms>|<source>"; anything unreadable counts as OFF.
 * Revoking (ON to OFF) runs every hook registered for that key so features stop and delete
 * what they stored; one failing hook never blocks the others or the revoke itself.
 */
class ConsentStore(
    private val store: ConsentBackingStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val hooks = ConcurrentHashMap<ConsentKey, CopyOnWriteArrayList<() -> Unit>>()

    fun record(key: ConsentKey): ConsentRecord? = decode(key, store.read(key.wire))

    fun isOn(key: ConsentKey): Boolean = record(key)?.on == true

    @Synchronized
    fun set(key: ConsentKey, on: Boolean, source: ConsentSource): ConsentRecord {
        val wasOn = isOn(key)
        val rec = ConsentRecord(key, on, clock(), source)
        store.write(key.wire, "${if (on) 1 else 0}|${rec.atMs}|${source.wire}")
        if (wasOn && !on) runRevokeHooks(key)
        return rec
    }

    fun onRevoke(key: ConsentKey, hook: () -> Unit) {
        hooks.getOrPut(key) { CopyOnWriteArrayList() }.add(hook)
    }

    private fun runRevokeHooks(key: ConsentKey) {
        hooks[key]?.forEach { hook -> runCatching(hook) }
    }

    private fun decode(key: ConsentKey, raw: String?): ConsentRecord? {
        val parts = raw?.split('|') ?: return null
        if (parts.size != 3) return null
        val on = when (parts[0]) {
            "1" -> true
            "0" -> false
            else -> return null
        }
        val at = parts[1].toLongOrNull() ?: return null
        val source = ConsentSource.fromWire(parts[2]) ?: return null
        return ConsentRecord(key, on, at, source)
    }

    companion object {
        private const val PREFS = "saarthi_companion_consent"

        @Volatile private var shared: ConsentStore? = null

        fun get(context: Context): ConsentStore = shared ?: synchronized(this) {
            shared ?: ConsentStore(PrefsBackingStore(context.applicationContext)).also { shared = it }
        }
    }

    private class PrefsBackingStore(context: Context) : ConsentBackingStore {
        private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        override fun read(key: String): String? = prefs.getString(key, null)
        override fun write(key: String, value: String) {
            prefs.edit().putString(key, value).apply()
        }
    }
}
