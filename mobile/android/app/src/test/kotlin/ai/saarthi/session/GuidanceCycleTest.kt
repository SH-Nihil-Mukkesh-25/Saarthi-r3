package ai.saarthi.session

import ai.saarthi.session.GuidanceCycle.Event
import ai.saarthi.session.GuidanceCycle.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** U11: one test per allowed transition, plus the ones the rules forbid. */
class GuidanceCycleTest {

    private fun cycleAt(state: State): GuidanceCycle {
        val c = GuidanceCycle()
        val path: List<Event> = when (state) {
            State.IDLE -> emptyList()
            State.LISTEN -> listOf(Event.LISTEN)
            State.UNDERSTAND -> listOf(Event.LISTEN, Event.TRANSCRIPT)
            State.CONFIRM -> listOf(Event.LISTEN, Event.TRANSCRIPT, Event.NEEDS_CONFIRM)
            State.OPEN -> listOf(Event.LISTEN, Event.TRANSCRIPT, Event.STARTED)
            State.ANALYSE -> listOf(Event.LISTEN, Event.TRANSCRIPT, Event.STARTED, Event.SCREEN_SETTLED)
            State.GUIDE -> listOf(Event.LISTEN, Event.TRANSCRIPT, Event.STARTED, Event.SCREEN_SETTLED, Event.TARGET_RESOLVED)
            State.WAIT -> listOf(Event.LISTEN, Event.TRANSCRIPT, Event.STARTED, Event.SCREEN_SETTLED, Event.TARGET_RESOLVED, Event.INSTRUCTION_SHOWN)
            State.REANALYSE -> listOf(Event.LISTEN, Event.TRANSCRIPT, Event.STARTED, Event.SCREEN_SETTLED, Event.TARGET_RESOLVED, Event.INSTRUCTION_SHOWN, Event.RELEVANT_EVENT)
            State.CONTINUE -> listOf(Event.LISTEN, Event.TRANSCRIPT, Event.STARTED, Event.SCREEN_SETTLED, Event.TARGET_RESOLVED, Event.INSTRUCTION_SHOWN, Event.RELEVANT_EVENT, Event.STEP_VERIFIED)
            State.COMPLETE -> listOf(Event.LISTEN, Event.TRANSCRIPT, Event.STARTED, Event.SCREEN_SETTLED, Event.TARGET_RESOLVED, Event.INSTRUCTION_SHOWN, Event.RELEVANT_EVENT, Event.GOAL_VERIFIED)
            State.HELP -> listOf(Event.LISTEN, Event.TRANSCRIPT, Event.STARTED, Event.SCREEN_SETTLED, Event.TARGET_MISSING)
            State.PAUSED -> listOf(Event.LISTEN, Event.TRANSCRIPT, Event.STARTED, Event.SCREEN_SETTLED, Event.TARGET_RESOLVED, Event.PAUSE)
            State.STOPPED -> listOf(Event.LISTEN, Event.STOP)
        }
        path.forEach { assertTrue("$it while reaching $state", c.on(it)) }
        assertEquals(state, c.state)
        return c
    }

    private fun assertMove(from: State, event: Event, to: State) {
        val c = cycleAt(from)
        assertTrue("$from + $event should be allowed", c.on(event))
        assertEquals(to, c.state)
    }

    private fun assertRefused(from: State, event: Event) {
        val c = cycleAt(from)
        assertFalse("$from + $event must be refused", c.on(event))
        assertEquals(from, c.state)
    }

    @Test fun `IDLE to LISTEN`() = assertMove(State.IDLE, Event.LISTEN, State.LISTEN)
    @Test fun `LISTEN to UNDERSTAND`() = assertMove(State.LISTEN, Event.TRANSCRIPT, State.UNDERSTAND)
    @Test fun `LISTEN cancel to IDLE`() = assertMove(State.LISTEN, Event.CANCEL, State.IDLE)
    @Test fun `UNDERSTAND to CONFIRM`() = assertMove(State.UNDERSTAND, Event.NEEDS_CONFIRM, State.CONFIRM)
    @Test fun `UNDERSTAND to OPEN when no confirm is needed`() = assertMove(State.UNDERSTAND, Event.STARTED, State.OPEN)
    @Test fun `UNDERSTAND clarify back to LISTEN`() = assertMove(State.UNDERSTAND, Event.CLARIFY, State.LISTEN)
    @Test fun `CONFIRM yes to OPEN`() = assertMove(State.CONFIRM, Event.CONFIRMED, State.OPEN)
    @Test fun `CONFIRM change to LISTEN`() = assertMove(State.CONFIRM, Event.CHANGE_REQUEST, State.LISTEN)
    @Test fun `OPEN to ANALYSE`() = assertMove(State.OPEN, Event.SCREEN_SETTLED, State.ANALYSE)
    @Test fun `ANALYSE to GUIDE`() = assertMove(State.ANALYSE, Event.TARGET_RESOLVED, State.GUIDE)
    @Test fun `ANALYSE target missing to HELP`() = assertMove(State.ANALYSE, Event.TARGET_MISSING, State.HELP)
    @Test fun `GUIDE to WAIT`() = assertMove(State.GUIDE, Event.INSTRUCTION_SHOWN, State.WAIT)
    @Test fun `WAIT relevant event to REANALYSE`() = assertMove(State.WAIT, Event.RELEVANT_EVENT, State.REANALYSE)
    @Test fun `WAIT I did it only triggers REANALYSE`() = assertMove(State.WAIT, Event.USER_SAYS_DONE, State.REANALYSE)
    @Test fun `REANALYSE verified to CONTINUE`() = assertMove(State.REANALYSE, Event.STEP_VERIFIED, State.CONTINUE)
    @Test fun `REANALYSE nothing changed stays on GUIDE`() = assertMove(State.REANALYSE, Event.NOTHING_CHANGED, State.GUIDE)
    @Test fun `REANALYSE unexpected screen to HELP`() = assertMove(State.REANALYSE, Event.UNEXPECTED_SCREEN, State.HELP)
    @Test fun `REANALYSE goal verified to COMPLETE`() = assertMove(State.REANALYSE, Event.GOAL_VERIFIED, State.COMPLETE)
    @Test fun `CONTINUE next step to ANALYSE`() = assertMove(State.CONTINUE, Event.NEXT_STEP, State.ANALYSE)
    @Test fun `CONTINUE goal verified to COMPLETE`() = assertMove(State.CONTINUE, Event.GOAL_VERIFIED, State.COMPLETE)
    @Test fun `HELP done back to ANALYSE`() = assertMove(State.HELP, Event.HELP_DONE, State.ANALYSE)
    @Test fun `PAUSED resume re-analyses`() = assertMove(State.PAUSED, Event.RESUME, State.ANALYSE)
    @Test fun `COMPLETE dismiss to IDLE`() = assertMove(State.COMPLETE, Event.DISMISS, State.IDLE)
    @Test fun `STOPPED dismiss to IDLE`() = assertMove(State.STOPPED, Event.DISMISS, State.IDLE)

    @Test fun `Pause and I need help are allowed from every active state`() {
        for (s in listOf(State.OPEN, State.ANALYSE, State.GUIDE, State.WAIT, State.REANALYSE, State.CONTINUE)) {
            assertMove(s, Event.PAUSE, State.PAUSED)
            assertMove(s, Event.HELP_REQUESTED, State.HELP)
        }
    }

    @Test fun `Stop ends any running state`() {
        for (s in listOf(State.LISTEN, State.CONFIRM, State.WAIT, State.HELP, State.PAUSED)) assertMove(s, Event.STOP, State.STOPPED)
    }

    // ---- forbidden ----
    @Test fun `no advance from WAIT without a reanalysis`() = assertRefused(State.WAIT, Event.STEP_VERIFIED)
    @Test fun `no completion from WAIT without evidence`() = assertRefused(State.WAIT, Event.GOAL_VERIFIED)
    @Test fun `no completion straight from GUIDE`() = assertRefused(State.GUIDE, Event.GOAL_VERIFIED)
    @Test fun `no guidance before confirmation`() = assertRefused(State.CONFIRM, Event.SCREEN_SETTLED)
    @Test fun `paused ignores screen events until Resume`() = assertRefused(State.PAUSED, Event.RELEVANT_EVENT)
    @Test fun `completed guide cannot be paused`() = assertRefused(State.COMPLETE, Event.PAUSE)

    @Test fun `unverified goal ends without success`() {
        val c = cycleAt(State.REANALYSE)
        assertTrue(c.on(Event.GOAL_UNVERIFIED))
        assertEquals(State.STOPPED, c.state)
        assertTrue(c.endedUnverified)
        assertTrue(c.on(Event.LISTEN))
        assertFalse(c.endedUnverified)
    }

    // ---- idle policy ----
    @Test fun `idle offers help once after the configured time`() {
        val p = IdlePolicy(offerMs = 15_000)
        p.onActivity(0)
        assertEquals(IdlePolicy.Action.NONE, p.check(14_999))
        assertEquals(IdlePolicy.Action.OFFER_HELP, p.check(15_000))
        assertEquals(IdlePolicy.Action.NONE, p.check(60_000))
        assertEquals(IdlePolicy.Action.NONE, p.check(600_000))
        assertNull(p.nextCheckAt())
    }

    @Test fun `user activity re-arms exactly one more offer`() {
        val p = IdlePolicy(offerMs = 15_000)
        p.onActivity(0)
        p.check(15_000)
        p.onActivity(20_000)
        assertEquals(35_000L, p.nextCheckAt())
        assertEquals(IdlePolicy.Action.OFFER_HELP, p.check(35_000))
        assertEquals(IdlePolicy.Action.NONE, p.check(90_000))
    }

    @Test fun `no idle offer while paused`() {
        val p = IdlePolicy(offerMs = 15_000)
        p.onActivity(0)
        p.setPaused(true, 1_000)
        assertEquals(IdlePolicy.Action.NONE, p.check(100_000))
        p.setPaused(false, 100_000)
        assertEquals(IdlePolicy.Action.NONE, p.check(110_000))
        assertEquals(IdlePolicy.Action.OFFER_HELP, p.check(115_000))
    }

    @Test fun `idle policy has no advance or stop action`() {
        assertEquals(setOf(IdlePolicy.Action.NONE, IdlePolicy.Action.OFFER_HELP), IdlePolicy.Action.values().toSet())
    }
}
