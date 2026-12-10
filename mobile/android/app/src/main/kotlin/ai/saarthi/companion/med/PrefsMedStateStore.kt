package ai.saarthi.companion.med

import android.content.Context

/**
 * Engine state in private SharedPreferences. Written with commit() so the state is on disk
 * before an alarm receiver returns; the process can be killed right after.
 * Medicine labels live only here, on the phone (allowBackup is false for the app).
 */
class PrefsMedStateStore(context: Context) : MedStateStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun load(): MedState = MedStateCodec.decode(prefs.getString(KEY, null))

    override fun save(state: MedState) {
        prefs.edit().putString(KEY, MedStateCodec.encode(state)).commit()
    }

    companion object {
        private const val PREFS = "saarthi_med_state"
        private const val KEY = "state"
    }
}
