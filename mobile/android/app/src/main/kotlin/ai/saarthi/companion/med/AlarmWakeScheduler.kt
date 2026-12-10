package ai.saarthi.companion.med

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * [WakeScheduler] on AlarmManager. One PendingIntent, so arming replaces the previous wake-up.
 * [mechanism] is the requested way to arm (see [WakeMechanism]); without exact alarm access the
 * reminder still fires, but Android may deliver it late. Device behaviour is NOT MEASURED.
 */
class AlarmWakeScheduler(
    context: Context,
    private val mechanism: () -> WakeMechanism = { WakeMechanism.ALARM_CLOCK },
) : WakeScheduler {
    private val app = context.applicationContext
    private val alarms = app.getSystemService(AlarmManager::class.java)

    /** The mechanism actually used last time, for the debug status line. */
    @Volatile var lastUsed: WakeMechanism? = null
        private set

    override fun arm(atMs: Long) {
        val pending = wakeIntent()
        val chosen = WakeMechanism.choose(mechanism(), canExact())
        val armed = runCatching {
            when (chosen) {
                WakeMechanism.ALARM_CLOCK -> alarms.setAlarmClock(AlarmManager.AlarmClockInfo(atMs, showIntent()), pending)
                WakeMechanism.EXACT_IDLE -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pending)
                WakeMechanism.INEXACT_IDLE -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pending)
            }
        }.isSuccess
        lastUsed = if (armed) {
            chosen
        } else {
            // Exact access can be withdrawn between the check and the call.
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pending)
            WakeMechanism.INEXACT_IDLE
        }
    }

    override fun cancel() {
        alarms.cancel(wakeIntent())
        lastUsed = null
    }

    private fun canExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    private fun wakeIntent(): PendingIntent = PendingIntent.getBroadcast(
        app,
        REQUEST_WAKE,
        Intent(app, MedAlarmReceiver::class.java).setAction(MedAlarmReceiver.ACTION_WAKE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** What the system opens from the alarm icon in the status bar: the app itself. */
    private fun showIntent(): PendingIntent? =
        app.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
            PendingIntent.getActivity(app, REQUEST_SHOW, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

    private companion object {
        const val REQUEST_WAKE = 4101
        const val REQUEST_SHOW = 4102
    }
}
