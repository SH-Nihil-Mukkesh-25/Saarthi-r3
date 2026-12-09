package ai.saarthi.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** Phase 1b A7: no long diagonal line from the card to the target; a short stub at most. */
class ConnectorStubTest {

    private val maxLen = 20f * 2.75f // 20 dp at the Redmi's density

    @Test
    fun longDiagonalBecomesShortStubAtTheTarget() {
        // Card near the top-left, target far down on the right: the old tether crossed many rows.
        val s = ConnectorStub.segment(fromX = 120f, fromY = 300f, toX = 925f, toY = 1450f, maxLenPx = maxLen)
        assertNotNull(s)
        s!!
        // Stub ends at the target point...
        assertEquals(925f, s.endX, 0.01f)
        assertEquals(1450f, s.endY, 0.01f)
        // ...and is no longer than the cap.
        assertTrue(hypot(s.endX - s.startX, s.endY - s.startY) <= maxLen + 0.01f)
        // It still points back toward the card.
        assertTrue(s.startX < s.endX && s.startY < s.endY)
    }

    @Test
    fun noStubWhenCardIsAlreadyNextToTarget() {
        assertNull(ConnectorStub.segment(500f, 500f, 510f, 520f, maxLen))
    }

    @Test
    fun zeroLengthIsNull() {
        assertNull(ConnectorStub.segment(10f, 10f, 10f, 10f, maxLen))
    }
}
