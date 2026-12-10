package ai.saarthi.companion.scam

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallSignalTest {

    @Test
    fun simCallModeCountsAsCall() {
        assertTrue(CallSignal.isInCallMode(CallSignal.MODE_IN_CALL))
    }

    @Test
    fun voipModeCountsAsCallSoWhatsAppCallsAreCovered() {
        assertTrue(CallSignal.isInCallMode(CallSignal.MODE_IN_COMMUNICATION))
    }

    @Test
    fun callScreeningCountsAsCall() {
        assertTrue(CallSignal.isInCallMode(CallSignal.MODE_CALL_SCREENING))
    }

    @Test
    fun normalAndRingtoneAreNotACall() {
        assertFalse(CallSignal.isInCallMode(CallSignal.MODE_NORMAL))
        assertFalse(CallSignal.isInCallMode(CallSignal.MODE_RINGTONE))
        assertFalse(CallSignal.isInCallMode(-2))
    }

    @Test
    fun audioModeIsUsedWithoutAnyPermission() {
        val signal = CallSignal(audioMode = { CallSignal.MODE_IN_COMMUNICATION }, telephonyOffHook = { null })
        assertTrue(signal.isCallActive())
    }

    @Test
    fun telephonyIsOnlyAFallbackWhenAudioSaysNoCall() {
        val viaTelephony = CallSignal(audioMode = { CallSignal.MODE_NORMAL }, telephonyOffHook = { true })
        assertTrue(viaTelephony.isCallActive())
        val noPermission = CallSignal(audioMode = { CallSignal.MODE_NORMAL }, telephonyOffHook = { null })
        assertFalse(noPermission.isCallActive())
    }

    @Test
    fun audioServiceFailureFallsBackToNoCall() {
        val broken = CallSignal(audioMode = { throw IllegalStateException("no audio service") }, telephonyOffHook = { null })
        assertFalse(broken.isCallActive())
    }
}
