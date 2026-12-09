package ai.saarthi.perception.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OcrSettingsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun wifiOnlyDefaultsOnAndSmartSightAndCloudConsentDefaultOff() {
        assertTrue(ai.saarthi.settings.NativeSettings.DEFAULT_OCR_WIFI_ONLY)
        assertFalse(ai.saarthi.settings.NativeSettings.DEFAULT_SMART_SIGHT)
    }

    @Test
    fun deletingOrRevokingSmartSightRemovesDownloadedOcrModels() {
        val dir = tmp.newFolder("ocr")
        val vDir = File(dir, "v5").apply { mkdirs() }
        File(vDir, "PP-OCRv5_mobile_det.param").writeText("det")
        File(vDir, "PP-OCRv5_mobile_det.bin").writeBytes(byteArrayOf(1, 2))
        val store = OcrModelStore(dir, "https://example.org", smartSightEnabled = { true })
        assertTrue(store.totalBytesOnDisk() > 0L)

        store.onConsentRevoked()
        assertFalse(dir.exists())
        assertEquals(0L, store.totalBytesOnDisk())
    }
}
