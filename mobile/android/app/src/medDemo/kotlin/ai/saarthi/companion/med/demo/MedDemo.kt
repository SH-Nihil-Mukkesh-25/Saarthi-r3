package ai.saarthi.companion.med.demo

import ai.saarthi.companion.med.MedRuntime
import ai.saarthi.companion.med.MedTiming
import ai.saarthi.companion.med.WakeMechanism
import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri

/**
 * Medicine demo switches, compiled ONLY into the debug and demo builds (source dir src/medDemo).
 * Release has none of this; verifyNoTeachModeInRelease fails the build if any of these names
 * appear in src/main or src/release.
 *
 * Set from a computer with adb (the receiver needs the DUMP permission, which only the shell has):
 *   adb shell am broadcast -a ai.saarthi.med.demo.SET -n ai.saarthi/ai.saarthi.companion.med.demo.MedDemoReceiver --es timing fast
 *   adb shell am broadcast -a ai.saarthi.med.demo.SET -n ai.saarthi/ai.saarthi.companion.med.demo.MedDemoReceiver --es mechanism exact_idle
 *   adb shell am broadcast -a ai.saarthi.med.demo.SET -n ai.saarthi/ai.saarthi.companion.med.demo.MedDemoReceiver --es timing default
 */
object MedDemoFlags {
    const val PREFS = "saarthi_med_demo"
    private const val KEY_TIMING = "timing"
    private const val KEY_MECHANISM = "mechanism"

    /** One-minute steps so a full fire, repeat, snooze and miss fits in a few minutes. */
    val FAST = MedTiming(
        repeatStepMs = MedTiming.MINUTE,
        repeats = 2,
        snoozeMs = MedTiming.MINUTE,
        maxSnoozes = 2,
    )

    fun timingFor(name: String?): MedTiming? = when (name?.lowercase()) {
        "fast" -> FAST
        else -> null
    }

    fun install(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        MedRuntime.timingOverride = { timingFor(prefs.getString(KEY_TIMING, null)) }
        MedRuntime.mechanismOverride = { WakeMechanism.fromName(prefs.getString(KEY_MECHANISM, null)) }
    }

    fun apply(context: Context, timing: String?, mechanism: String?) {
        val edit = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        when {
            timing == null -> Unit
            timingFor(timing) != null -> edit.putString(KEY_TIMING, timing.lowercase())
            else -> edit.remove(KEY_TIMING)
        }
        when {
            mechanism == null -> Unit
            WakeMechanism.fromName(mechanism) != null -> edit.putString(KEY_MECHANISM, mechanism.lowercase())
            else -> edit.remove(KEY_MECHANISM)
        }
        edit.commit()
    }
}

/** adb-only switch (android:permission DUMP in the debug/demo manifests). Re-arms after a change. */
class MedDemoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SET) return
        MedDemoFlags.apply(context, intent.getStringExtra("timing"), intent.getStringExtra("mechanism"))
        MedRuntime.resume(context)
    }

    companion object {
        const val ACTION_SET = "ai.saarthi.med.demo.SET"
    }
}

/** Installs the demo switches at process start, before any receiver or the app runs. */
class MedDemoInit : ContentProvider() {
    override fun onCreate(): Boolean {
        context?.let(MedDemoFlags::install)
        return true
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
