package ai.saarthi.companion

import android.content.Context

/** [OutboxStore] in private SharedPreferences, written with commit() so a queued event survives process death. */
class PrefsOutboxStore(context: Context) : OutboxStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun load(): OutboxState = OutboxCodec.decode(prefs.getString(KEY, null))

    override fun save(state: OutboxState) {
        prefs.edit().putString(KEY, OutboxCodec.encode(state)).commit()
    }

    private companion object {
        const val PREFS = "saarthi_event_outbox"
        const val KEY = "state"
    }
}
