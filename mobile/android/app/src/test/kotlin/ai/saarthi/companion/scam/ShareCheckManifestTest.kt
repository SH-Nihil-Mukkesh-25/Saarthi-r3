package ai.saarthi.companion.scam

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Device run 2026-12-10: one share posted three family alerts because rotating the phone
 * recreated ShareCheckActivity and re-ran the check. The activity must ride out rotation.
 */
class ShareCheckManifestTest {
    private fun manifest(): String {
        val candidates = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml")
        return candidates.map(::File).first { it.exists() }.readText()
    }

    @Test
    fun shareCheckSurvivesRotationWithoutRestarting() {
        val block = manifest().substringAfter("android:name=\".companion.scam.ShareCheckActivity\"")
            .substringBefore(">")
        val changes = Regex("android:configChanges=\"([^\"]*)\"").find(block)?.groupValues?.get(1).orEmpty()
        for (needed in listOf("orientation", "screenSize", "screenLayout", "smallestScreenSize")) {
            assertTrue("configChanges lacks $needed", needed in changes.split('|'))
        }
    }
}
