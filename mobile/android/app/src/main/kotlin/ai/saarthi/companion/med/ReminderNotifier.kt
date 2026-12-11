package ai.saarthi.companion.med

import ai.saarthi.companion.TemplateLines
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * [MedPresenter] on notifications. FULL_SCREEN adds a full-screen intent to the card
 * ([MedReminderActivity]); Android shows it over the lock screen when the screen is off and as a
 * heads-up otherwise. HEADS_UP never takes over the screen. A quiet reminder (call or guidance
 * running) goes on a channel with no sound. Words come from [TemplateLines] only.
 * Whether MIUI shows either form reliably is NOT MEASURED.
 */
class ReminderNotifier(
    context: Context,
    private val language: () -> String,
) : MedPresenter {
    private val app = context.applicationContext
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val lines = TemplateLines.get(app)

    override fun show(present: MedEffect.Present, speak: Boolean) {
        val lang = language()
        ensureChannels(lang)
        val dose = present.dose
        val label = present.reminder.label
        val title = lines.text("med.card.title", lang)
        val timeLine = lines.text("med.card.time", lang, mapOf("time" to dose.time))
        val card = cardIntent(dose.id, speak)
        val builder = Notification.Builder(app, if (speak) CHANNEL_LOUD else CHANNEL_QUIET)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText("$label · $timeLine")
            .setCategory(if (present.mode == Presentation.FULL_SCREEN) Notification.CATEGORY_ALARM else Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(card)
            .setAutoCancel(false)
            .setOnlyAlertOnce(false)
            .addAction(action(dose.id, MedActionReceiver.ACTION_TAKEN, lines.text("med.card.taken", lang)))
            .addAction(action(dose.id, MedActionReceiver.ACTION_LATER, lines.text("med.card.later", lang)))
        if (present.mode == Presentation.FULL_SCREEN) builder.setFullScreenIntent(card, true)
        runCatching { manager.notify(notificationId(dose.id), builder.build()) }
        if (speak && screenOn()) openCard(dose.id)
    }

    /**
     * With the screen on, Android turns a full-screen intent into a heads-up that hides the
     * Taken / Later buttons (real-user test 2026-12-11), so the card is opened directly. The
     * alarm-clock wake-up and the overlay grant allow this start; if Android still blocks it,
     * the notification above remains.
     */
    private fun openCard(doseId: String) {
        val intent = Intent(app, MedReminderActivity::class.java)
            .putExtra(MedReminderActivity.EXTRA_DOSE_ID, doseId)
            .putExtra(MedReminderActivity.EXTRA_SPEAK, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        runCatching { app.startActivity(intent) }
    }

    private fun screenOn(): Boolean =
        app.getSystemService(android.os.PowerManager::class.java)?.isInteractive == true

    override fun dismiss(doseId: String) {
        runCatching { manager.cancel(notificationId(doseId)) }
        MedReminderActivity.closeIfShowing(doseId)
    }

    /** Android 14+: full-screen intents need the user's grant unless the app is a calling or alarm app. */
    fun fullScreenAllowed(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || manager.canUseFullScreenIntent()

    private fun ensureChannels(lang: String) {
        val loud = NotificationChannel(CHANNEL_LOUD, lines.text("med.channel.name", lang), NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val quiet = NotificationChannel(CHANNEL_QUIET, lines.text("med.channel.quiet", lang), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannels(listOf(loud, quiet))
    }

    private fun cardIntent(doseId: String, speak: Boolean): PendingIntent {
        val intent = Intent(app, MedReminderActivity::class.java)
            .putExtra(MedReminderActivity.EXTRA_DOSE_ID, doseId)
            .putExtra(MedReminderActivity.EXTRA_SPEAK, speak)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(app, notificationId(doseId), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun action(doseId: String, action: String, title: String): Notification.Action {
        val intent = Intent(app, MedActionReceiver::class.java)
            .setAction(action)
            .putExtra(MedActionReceiver.EXTRA_DOSE_ID, doseId)
        val code = (doseId + action).hashCode()
        val pending = PendingIntent.getBroadcast(app, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(null, title, pending).build()
    }

    companion object {
        const val CHANNEL_LOUD = "saarthi_med_reminders"
        const val CHANNEL_QUIET = "saarthi_med_reminders_quiet"

        fun notificationId(doseId: String): Int = 0x4D000000 or (doseId.hashCode() and 0x00FFFFFF)
    }
}
