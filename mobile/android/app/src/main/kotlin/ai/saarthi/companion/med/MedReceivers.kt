package ai.saarthi.companion.med

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.concurrent.Executors

/** Runs [work] off the main thread while keeping the receiver alive (goAsync). */
private val medWorker = Executors.newSingleThreadExecutor()

private fun BroadcastReceiver.async(work: () -> Unit) {
    val pending = goAsync()
    medWorker.execute {
        try {
            runCatching(work)
        } finally {
            pending.finish()
        }
    }
}

/** The single medicine wake-up armed by [AlarmWakeScheduler]. Not exported. */
class MedAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_WAKE) return
        async { MedRuntime.get(context).onAlarm() }
    }

    companion object {
        const val ACTION_WAKE = "ai.saarthi.companion.med.WAKE"
    }
}

/**
 * Reboot, app update, time and timezone changes. Alarms do not survive a reboot or an update,
 * so both catch up and re-arm. These are protected system broadcasts; no app can send them.
 */
class MedSystemReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED ->
                async { MedRuntime.get(context).onBoot() }
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED ->
                async { MedRuntime.get(context).onClockChanged() }
        }
    }
}

/** Taken / Later from the notification. Not exported; reached only through our PendingIntents. */
class MedActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val doseId = intent.getStringExtra(EXTRA_DOSE_ID) ?: return
        when (intent.action) {
            ACTION_TAKEN -> async { MedRuntime.get(context).taken(doseId) }
            ACTION_LATER -> async { MedRuntime.get(context).later(doseId) }
        }
    }

    companion object {
        const val ACTION_TAKEN = "ai.saarthi.companion.med.TAKEN"
        const val ACTION_LATER = "ai.saarthi.companion.med.LATER"
        const val EXTRA_DOSE_ID = "dose_id"
    }
}
