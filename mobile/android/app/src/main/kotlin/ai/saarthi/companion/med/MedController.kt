package ai.saarthi.companion.med

import ai.saarthi.companion.CompanionEvent

/** Arms the single wake-up the engine asks for. The mechanism is chosen in the Android adapter. */
interface WakeScheduler {
    /** Replaces any armed wake-up with one at [atMs] (epoch ms). */
    fun arm(atMs: Long)
    fun cancel()
}

/** Shows and removes the reminder card or notification. */
interface MedPresenter {
    /** [speak] is false during a call or a guidance session: no voice, no full-screen takeover. */
    fun show(present: MedEffect.Present, speak: Boolean)
    fun dismiss(doseId: String)
}

/**
 * Runs [ReminderEngine] operations and applies their effects: card or notification, family
 * events (through [emit], normally the outbox) and the next wake-up. Every entry point ends by
 * re-arming, so a lost alarm is replaced on the next call of any kind.
 */
class MedController(
    private val engine: ReminderEngine,
    private val presenter: MedPresenter,
    private val scheduler: WakeScheduler,
    private val emit: (CompanionEvent) -> Unit,
    private val context: () -> PresentContext,
) {
    fun reminders(): List<MedReminder> = engine.reminders()
    fun doses(): List<Dose> = engine.doses()

    fun upsert(reminder: MedReminder): EngineResult = apply(engine.upsert(reminder), quiet = true)
    fun remove(id: String): EngineResult = apply(engine.remove(id), quiet = true)
    fun removeWhere(predicate: (MedReminder) -> Boolean): EngineResult = apply(engine.removeWhere(predicate), quiet = true)

    fun onAlarm(): EngineResult = context().let { apply(engine.wake(it), it.quiet) }

    /** After a reboot or app update: alarms are gone, so catch up and re-arm. */
    fun onBoot(): EngineResult = onAlarm()

    /** Time or timezone set by hand or by the network. */
    fun onClockChanged(): EngineResult = context().let { apply(engine.clockChanged(it), it.quiet) }

    fun taken(doseId: String): EngineResult = apply(engine.taken(doseId), quiet = true)
    fun later(doseId: String): EngineResult = apply(engine.later(doseId), quiet = true)

    private fun apply(result: EngineResult, quiet: Boolean): EngineResult {
        result.effects.forEach { effect ->
            when (effect) {
                is MedEffect.Present -> runCatching { presenter.show(effect, speak = !quiet) }
                is MedEffect.Dismiss -> runCatching { presenter.dismiss(effect.doseId) }
                is MedEffect.Outcome -> runCatching { emit(MedEvents.from(effect)) }
            }
        }
        result.nextWakeAtMs?.let(scheduler::arm) ?: scheduler.cancel()
        return result
    }
}
