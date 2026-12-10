package ai.saarthi.companion.med

import ai.saarthi.accessibility.SaarthiAccessibilityService
import ai.saarthi.companion.CompanionOutbox
import ai.saarthi.companion.scam.CallSignal
import android.content.Context
import java.time.ZoneId
import java.util.concurrent.Executors

/**
 * Process-wide wiring of the medicine reminder: engine on [PrefsMedStateStore], notifications,
 * AlarmManager wake-ups and family events through [CompanionOutbox]. Receivers, the card and the
 * Flutter bridge all reach the same [MedController].
 */
object MedRuntime {
    @Volatile private var controller: MedController? = null
    @Volatile private var scheduler: AlarmWakeScheduler? = null
    private val io = Executors.newSingleThreadExecutor()

    /**
     * Short timings and a chosen wake mechanism for demos. Set only by code in the debug and demo
     * source sets; nothing in main or release assigns these, so release runs the defaults.
     */
    @Volatile var timingOverride: (() -> MedTiming?)? = null
    @Volatile var mechanismOverride: (() -> WakeMechanism?)? = null

    fun get(context: Context): MedController = controller ?: synchronized(this) {
        controller ?: build(context.applicationContext).also { controller = it }
    }

    fun timing(): MedTiming = runCatching { timingOverride?.invoke() }.getOrNull() ?: MedTiming()

    fun snoozeMinutes(): Long =
        (timing().snoozeMs / MedTiming.MINUTE).coerceAtLeast(1L)

    fun lastWakeMechanism(): WakeMechanism? = scheduler?.lastUsed

    fun policy(context: Context): PresentationPolicy {
        val app = context.applicationContext
        return PresentationPolicy(
            callActive = { CallSignal.forContext(app).isCallActive() },
            guidanceActive = { SaarthiAccessibilityService.instance?.isGuidanceActive() == true },
            fullScreenAllowed = { ReminderNotifier(app, { language(app) }).fullScreenAllowed() },
        )
    }

    /** The app language the senior picked (Flutter preference), "en" when unset. */
    fun language(context: Context): String =
        context.applicationContext.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
            .getString("flutter.saarthi_language", "en") ?: "en"

    /** App start: catch up on anything due while the app was stopped and re-arm. Off the main thread. */
    fun resume(context: Context) {
        val app = context.applicationContext
        io.execute { runCatching { get(app).onBoot() } }
    }

    private fun build(app: Context): MedController {
        val wake = AlarmWakeScheduler(app) {
            runCatching { mechanismOverride?.invoke() }.getOrNull() ?: WakeMechanism.ALARM_CLOCK
        }.also { scheduler = it }
        val policy = policy(app)
        return MedController(
            engine = ReminderEngine(PrefsMedStateStore(app), ::timing, System::currentTimeMillis, ZoneId::systemDefault),
            presenter = ReminderNotifier(app) { language(app) },
            scheduler = wake,
            emit = { CompanionOutbox.enqueue(app, it) },
            context = policy::context,
        )
    }
}
