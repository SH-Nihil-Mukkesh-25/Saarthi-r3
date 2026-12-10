package ai.saarthi.companion.med

import java.time.ZoneId

/**
 * Reminder timings. Defaults are the product rule; debug and demo builds may shorten them
 * (see MedRuntime.timingOverride). Missed is reported [missedAfterMs] after the first presentation:
 * repeats at T+10, T+20, T+30, missed at T+40.
 */
data class MedTiming(
    val repeatStepMs: Long = 10 * MINUTE,
    val repeats: Int = 3,
    val snoozeMs: Long = 15 * MINUTE,
    val maxSnoozes: Int = 2,
    /** Slots older than this when the phone wakes are ignored entirely. */
    val lookBackMs: Long = 24 * HOUR,
    /** Closed doses are kept this long (for "did I take it?"), then pruned. */
    val historyKeepMs: Long = 3 * DAY,
) {
    val missedAfterMs: Long get() = repeatStepMs * (repeats + 1)

    companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val DAY = 24 * HOUR
    }
}

data class MedState(
    val reminders: List<MedReminder> = emptyList(),
    val doses: List<Dose> = emptyList(),
    /** Every slot up to this instant has been considered. */
    val lastScanMs: Long? = null,
)

interface MedStateStore {
    fun load(): MedState
    fun save(state: MedState)
}

class InMemoryMedStateStore(private var state: MedState = MedState()) : MedStateStore {
    override fun load(): MedState = state
    override fun save(state: MedState) {
        this.state = state
    }
}

/**
 * What the phone is doing when a reminder is due. [quiet] = a guided session or a call is active,
 * so the reminder must not take over the screen.
 */
data class PresentContext(val quiet: Boolean, val fullScreenAllowed: Boolean)

enum class OutcomeKind { TAKEN, SNOOZED, MISSED, MISSED_UNSEEN }

/** What the card should say after the senior's tap. */
enum class Feedback { TAKEN, SNOOZED, SNOOZE_LIMIT, NOT_OPEN }

sealed interface MedEffect {
    data class Present(val dose: Dose, val reminder: MedReminder, val mode: Presentation) : MedEffect
    data class Dismiss(val doseId: String) : MedEffect
    data class Outcome(val kind: OutcomeKind, val dose: Dose, val reminder: MedReminder) : MedEffect
}

data class EngineResult(
    val effects: List<MedEffect>,
    val nextWakeAtMs: Long?,
    val feedback: Feedback? = null,
    /** Validation errors when an upsert was refused. */
    val rejected: List<String> = emptyList(),
)

/**
 * The reminder state machine. Pure Kotlin: the clock, zone, timings and storage are injected,
 * and Android work (alarms, notifications, events) is returned as [MedEffect]s for an adapter.
 *
 * One wake handles everything that is due, so a duplicate or late alarm is harmless: a dose is
 * keyed by reminder and local slot and is created once. After every call the adapter re-arms a
 * single alarm at [EngineResult.nextWakeAtMs].
 */
class ReminderEngine(
    private val store: MedStateStore,
    private val timing: () -> MedTiming,
    private val clock: () -> Long,
    private val zone: () -> ZoneId,
) {
    fun reminders(): List<MedReminder> = store.load().reminders

    fun doses(): List<Dose> = store.load().doses

    @Synchronized
    fun nextWakeAt(): Long? = nextWake(store.load(), clock())

    @Synchronized
    fun upsert(reminder: MedReminder): EngineResult {
        val now = clock()
        val clean = reminder.normalized().copy(activatedAtMs = now)
        val errors = clean.validate()
        val state = store.load()
        if (errors.isNotEmpty()) return EngineResult(emptyList(), nextWake(state, now), rejected = errors)
        val next = state.copy(
            reminders = state.reminders.filterNot { it.id == clean.id } + clean,
            lastScanMs = state.lastScanMs ?: now,
        )
        store.save(next)
        return EngineResult(emptyList(), nextWake(next, now))
    }

    @Synchronized
    fun removeWhere(predicate: (MedReminder) -> Boolean): EngineResult {
        val now = clock()
        val state = store.load()
        val gone = state.reminders.filter(predicate).map { it.id }.toSet()
        val effects = state.doses
            .filter { it.reminderId in gone && it.state.isOpen }
            .map { MedEffect.Dismiss(it.id) }
        val next = state.copy(
            reminders = state.reminders.filterNot { it.id in gone },
            doses = state.doses.filterNot { it.reminderId in gone },
        )
        store.save(next)
        return EngineResult(effects, nextWake(next, now))
    }

    fun remove(id: String): EngineResult = removeWhere { it.id == id }

    /** Wall clock or timezone changed: never leave the scan window ahead of the clock. */
    @Synchronized
    fun clockChanged(ctx: PresentContext): EngineResult {
        val now = clock()
        val state = store.load()
        val scan = state.lastScanMs
        if (scan != null && scan > now) store.save(state.copy(lastScanMs = now))
        return wakeLocked(ctx, now)
    }

    @Synchronized
    fun wake(ctx: PresentContext): EngineResult = wakeLocked(ctx, clock())

    @Synchronized
    fun taken(doseId: String): EngineResult = answer(doseId) { dose, reminder, now, _ ->
        val closed = dose.copy(state = DoseState.TAKEN, nextActionAtMs = null, updatedAtMs = now)
        Triple(closed, listOf(MedEffect.Dismiss(dose.id), MedEffect.Outcome(OutcomeKind.TAKEN, closed, reminder)), Feedback.TAKEN)
    }

    @Synchronized
    fun later(doseId: String): EngineResult = answer(doseId) { dose, reminder, now, t ->
        if (dose.snoozes < t.maxSnoozes) {
            val snoozed = dose.copy(
                state = DoseState.SNOOZED,
                snoozes = dose.snoozes + 1,
                nextActionAtMs = now + t.snoozeMs,
                updatedAtMs = now,
            )
            Triple(snoozed, listOf(MedEffect.Dismiss(dose.id), MedEffect.Outcome(OutcomeKind.SNOOZED, snoozed, reminder)), Feedback.SNOOZED)
        } else {
            // No more snoozes: the card goes away and the escalation keeps its schedule.
            Triple(dose, listOf(MedEffect.Dismiss(dose.id)), Feedback.SNOOZE_LIMIT)
        }
    }

    private fun answer(
        doseId: String,
        change: (Dose, MedReminder, Long, MedTiming) -> Triple<Dose, List<MedEffect>, Feedback>,
    ): EngineResult {
        val now = clock()
        val state = store.load()
        val dose = state.doses.firstOrNull { it.id == doseId }
        val reminder = dose?.let { d -> state.reminders.firstOrNull { it.id == d.reminderId } }
        if (dose == null || reminder == null || !dose.state.isOpen) {
            return EngineResult(listOf(MedEffect.Dismiss(doseId)), nextWake(state, now), Feedback.NOT_OPEN)
        }
        val (updated, effects, feedback) = change(dose, reminder, now, timing())
        val next = state.copy(doses = state.doses.map { if (it.id == doseId) updated else it })
        store.save(next)
        return EngineResult(effects, nextWake(next, now), feedback)
    }

    private fun wakeLocked(ctx: PresentContext, now: Long): EngineResult {
        val t = timing()
        val z = zone()
        val state = store.load()
        val effects = mutableListOf<MedEffect>()
        val doses = state.doses.associateBy { it.id }.toMutableMap()
        val from = maxOf(state.lastScanMs ?: now, now - t.lookBackMs)
        val firedNow = mutableSetOf<String>()

        for (reminder in state.reminders.filter { it.active }) {
            val start = maxOf(from, reminder.activatedAtMs)
            for (slot in ReminderSchedule.slotsBetween(reminder, start, now, z)) {
                val id = "${reminder.id}@${slot.key}"
                if (id in doses) continue
                // The next dose has arrived: an open earlier dose of the same reminder is missed.
                doses.values.filter { it.reminderId == reminder.id && it.state.isOpen }.forEach { open ->
                    val missed = open.copy(state = DoseState.MISSED, nextActionAtMs = null, updatedAtMs = now)
                    doses[open.id] = missed
                    effects += MedEffect.Dismiss(open.id)
                    effects += MedEffect.Outcome(OutcomeKind.MISSED, missed, reminder)
                }
                val dose = if (now - slot.epochMs > t.missedAfterMs) {
                    // The phone was off or asleep past the whole escalation: report, do not nag hours late.
                    Dose(reminder.id, slot.key, slot.epochMs, DoseState.MISSED, nextActionAtMs = null, updatedAtMs = now)
                        .also { effects += MedEffect.Outcome(OutcomeKind.MISSED_UNSEEN, it, reminder) }
                } else {
                    val mode = presentation(ctx)
                    Dose(
                        reminder.id, slot.key, slot.epochMs, DoseState.FIRED,
                        nextActionAtMs = now + t.repeatStepMs, updatedAtMs = now, presentedVia = mode,
                    ).also { effects += MedEffect.Present(it, reminder, mode) }
                }
                doses[id] = dose
                firedNow += id
            }
        }

        val byId = state.reminders.associateBy { it.id }
        for (dose in doses.values.toList()) {
            val due = dose.nextActionAtMs ?: continue
            if (!dose.state.isOpen || dose.id in firedNow || due > now) continue
            val reminder = byId[dose.reminderId]
            if (reminder == null) {
                doses[dose.id] = dose.copy(state = DoseState.CLOSED, nextActionAtMs = null, updatedAtMs = now)
                effects += MedEffect.Dismiss(dose.id)
                continue
            }
            val lateBeyondAStep = now - due > t.repeatStepMs
            val updated = when {
                lateBeyondAStep || (dose.state != DoseState.SNOOZED && dose.repeats >= t.repeats) -> {
                    dose.copy(state = DoseState.MISSED, nextActionAtMs = null, updatedAtMs = now).also {
                        effects += MedEffect.Dismiss(dose.id)
                        effects += MedEffect.Outcome(OutcomeKind.MISSED, it, reminder)
                    }
                }
                dose.state == DoseState.SNOOZED -> present(dose.copy(state = DoseState.FIRED, repeats = 0), reminder, ctx, now, t, effects)
                else -> present(dose.copy(state = DoseState.ESCALATING, repeats = dose.repeats + 1), reminder, ctx, now, t, effects)
            }
            doses[dose.id] = updated
        }

        val kept = doses.values
            .filter { it.state.isOpen || now - it.updatedAtMs <= t.historyKeepMs }
            .sortedBy { it.dueAtMs }
        val next = state.copy(doses = kept, lastScanMs = now)
        store.save(next)
        return EngineResult(effects, nextWake(next, now))
    }

    private fun present(
        dose: Dose,
        reminder: MedReminder,
        ctx: PresentContext,
        now: Long,
        t: MedTiming,
        effects: MutableList<MedEffect>,
    ): Dose {
        val mode = presentation(ctx)
        return dose.copy(nextActionAtMs = now + t.repeatStepMs, updatedAtMs = now, presentedVia = mode)
            .also { effects += MedEffect.Present(it, reminder, mode) }
    }

    private fun presentation(ctx: PresentContext): Presentation =
        if (!ctx.quiet && ctx.fullScreenAllowed) Presentation.FULL_SCREEN else Presentation.HEADS_UP

    private fun nextWake(state: MedState, now: Long): Long? {
        val z = zone()
        val slots = state.reminders.mapNotNull { r ->
            ReminderSchedule.nextAfter(r, maxOf(now, r.activatedAtMs), z)?.epochMs
        }
        val actions = state.doses.filter { it.state.isOpen }.mapNotNull { it.nextActionAtMs }
        return (slots + actions).minOrNull()
    }
}
