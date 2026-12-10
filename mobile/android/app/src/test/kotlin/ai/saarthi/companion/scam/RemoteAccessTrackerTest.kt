package ai.saarthi.companion.scam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteAccessTrackerTest {

    private val packages = setOf("com.anydesk.anydeskandroid", "com.teamviewer.quicksupport.market")

    @Test
    fun remoteAccessAppInForegroundIsSeen() {
        var now = 1_000L
        val tracker = RemoteAccessTracker(packages = { packages }, clock = { now })
        tracker.onForegroundPackage("com.anydesk.anydeskandroid")
        assertTrue(tracker.isForeground())
        assertTrue(tracker.seenWithin(RemoteAccessTracker.HIGH_WINDOW_MS))
        assertEquals("com.anydesk.anydeskandroid", tracker.lastRemotePackage())
    }

    @Test
    fun leavingTheAppKeepsItWithinTheTenMinuteWindowOnly() {
        var now = 1_000L
        val tracker = RemoteAccessTracker(packages = { packages }, clock = { now })
        tracker.onForegroundPackage("com.teamviewer.quicksupport.market")
        now += 5_000
        tracker.onForegroundPackage("com.whatsapp")
        assertFalse(tracker.isForeground())
        assertTrue(tracker.seenWithin(RemoteAccessTracker.HIGH_WINDOW_MS))
        now += RemoteAccessTracker.HIGH_WINDOW_MS + 1
        assertFalse(tracker.seenWithin(RemoteAccessTracker.HIGH_WINDOW_MS))
    }

    @Test
    fun ordinaryAppsAndBlankPackagesAreIgnored() {
        val tracker = RemoteAccessTracker(packages = { packages }, clock = { 5L })
        tracker.onForegroundPackage("com.whatsapp")
        tracker.onForegroundPackage("")
        assertFalse(tracker.isForeground())
        assertFalse(tracker.seenWithin(RemoteAccessTracker.HIGH_WINDOW_MS))
        assertNull(tracker.lastRemotePackage())
    }

    @Test
    fun clearForgetsEverything() {
        val tracker = RemoteAccessTracker(packages = { packages }, clock = { 5L })
        tracker.onForegroundPackage("com.anydesk.anydeskandroid")
        tracker.clear()
        assertFalse(tracker.seenWithin(RemoteAccessTracker.HIGH_WINDOW_MS))
    }

    @Test
    fun defaultListCoversTheStarterRemoteAccessApps() {
        val defaults = ai.saarthi.safety.SafetyConfigCache.DEFAULT_REMOTE_ACCESS_PACKAGES
        assertTrue("com.anydesk.anydeskandroid" in defaults)
        assertTrue("com.teamviewer.quicksupport.market" in defaults)
        assertTrue("com.carriez.flutter_hbb" in defaults) // RustDesk (Play Store id)
        assertTrue("com.sand.airdroid" in defaults)
    }
}
