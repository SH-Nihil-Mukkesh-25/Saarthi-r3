package ai.saarthi.perception.ocr

import ai.saarthi.perception.OcrScript
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class OcrModelStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var rootDir: File
    private var consent = true

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
        rootDir = tmp.newFolder("ocr_store")
        consent = true
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun manifestJson(
        baseUrl: String,
        detParam: ByteArray,
        detBin: ByteArray,
        enParam: ByteArray,
        enBin: ByteArray,
        enDict: ByteArray,
        version: String = "v5.0",
        detBinShaOverride: String? = null,
        detBinBytesOverride: Long? = null,
    ): String = """
        {
          "schema_version": 1,
          "runtime": "ncnn",
          "files": [
            {"id":"PP-OCRv5_mobile_det.param","script":"shared","kind":"det","version":"$version","url":"$baseUrl/det.param","sha256":"${sha256(detParam)}","bytes":${detParam.size},"licence":"Apache-2.0","source":"PaddleOCR"},
            {"id":"PP-OCRv5_mobile_det.bin","script":"shared","kind":"det","version":"$version","url":"$baseUrl/det.bin","sha256":"${detBinShaOverride ?: sha256(detBin)}","bytes":${detBinBytesOverride ?: detBin.size},"licence":"Apache-2.0","source":"PaddleOCR"},
            {"id":"en_PP-OCRv5_mobile_rec.param","script":"latin","kind":"rec","version":"$version","url":"$baseUrl/en.param","sha256":"${sha256(enParam)}","bytes":${enParam.size},"licence":"Apache-2.0","source":"PaddleOCR"},
            {"id":"en_PP-OCRv5_mobile_rec.bin","script":"latin","kind":"rec","version":"$version","url":"$baseUrl/en.bin","sha256":"${sha256(enBin)}","bytes":${enBin.size},"licence":"Apache-2.0","source":"PaddleOCR"},
            {"id":"en_PP-OCRv5_mobile_rec.dict","script":"latin","kind":"dict","version":"$version","url":"$baseUrl/en.dict.txt","sha256":"${sha256(enDict)}","bytes":${enDict.size},"licence":"Apache-2.0","source":"PaddleOCR"}
          ]
        }
    """.trimIndent()

    @Test
    fun syncDownloadsVerifiesSendsNoQueriesAndRevokeDeletes() {
        val baseUrl = "http://127.0.0.1:${server.port}/ocr"
        val dp = "detp".toByteArray()
        val db = "detb".toByteArray()
        val ep = "enp".toByteArray()
        val eb = "enb".toByteArray()
        val ed = "a\nb\n".toByteArray()

        server.enqueue(MockResponse().setBody(manifestJson(baseUrl, dp, db, ep, eb, ed)))
        for (payload in listOf(dp, db, ep, eb, ed)) {
            server.enqueue(MockResponse().setBody(Buffer().write(payload)))
        }

        val store = OcrModelStore(rootDir, baseUrl, smartSightEnabled = { consent }, allowLoopbackHttpForTest = true)
        val res = store.syncBlocking(setOf(OcrScript.LATIN))
        assertEquals(OcrModelStore.State.READY, res.state)
        assertNotNull(store.activeDetectorFiles())
        assertNotNull(store.activeRecognizerFiles(OcrScript.LATIN))
        assertNull(store.activeRecognizerFiles(OcrScript.TAMIL))

        // Verify zero query parameters and zero identifying custom headers were sent.
        repeat(6) {
            val req = server.takeRequest()
            assertNull(req.requestUrl?.query)
            assertNull(req.getHeader("X-Device-Id"))
            assertNull(req.getHeader("Authorization"))
        }

        // Revoking consent deletes all downloaded models.
        consent = false
        store.onConsentRevoked()
        assertFalse(rootDir.exists())
        assertNull(store.activeDetectorFiles())
    }

    @Test
    fun checksumMismatchDeletesTempAndFinalFiles() {
        val baseUrl = "http://127.0.0.1:${server.port}/ocr"
        val dp = "detp".toByteArray()
        val db = "detb".toByteArray()
        val ep = "enp".toByteArray()
        val eb = "enb".toByteArray()
        val ed = "a\nb\n".toByteArray()

        server.enqueue(MockResponse().setBody(manifestJson(baseUrl, dp, db, ep, eb, ed, detBinShaOverride = "0".repeat(64))))
        server.enqueue(MockResponse().setBody(Buffer().write(dp)))
        server.enqueue(MockResponse().setBody(Buffer().write(db)))

        val store = OcrModelStore(rootDir, baseUrl, smartSightEnabled = { consent }, allowLoopbackHttpForTest = true)
        val res = store.syncBlocking(setOf(OcrScript.LATIN))
        assertEquals(OcrModelStore.State.FAILED, res.state)
        assertTrue(res.error!!.startsWith("download_or_checksum_failed"))
        assertNull(store.activeDetectorFiles())
        assertFalse(File(rootDir, "v5.0/PP-OCRv5_mobile_det.bin").exists())
        assertFalse(File(rootDir, "v5.0/PP-OCRv5_mobile_det.bin.tmp").exists())
    }

    @Test
    fun partialDownloadFailsAndLeavesNoCorruptTarget() {
        val baseUrl = "http://127.0.0.1:${server.port}/ocr"
        val dp = "detp".toByteArray()
        val db = "detb-longer".toByteArray()
        val ep = "enp".toByteArray()
        val eb = "enb".toByteArray()
        val ed = "a\nb\n".toByteArray()

        server.enqueue(MockResponse().setBody(manifestJson(baseUrl, dp, db, ep, eb, ed)))
        server.enqueue(MockResponse().setBody(Buffer().write(dp)))
        server.enqueue(MockResponse().setBody("det")) // truncated body

        val store = OcrModelStore(rootDir, baseUrl, smartSightEnabled = { consent }, allowLoopbackHttpForTest = true)
        val res = store.syncBlocking(setOf(OcrScript.LATIN))
        assertEquals(OcrModelStore.State.FAILED, res.state)
        assertNull(store.activeDetectorFiles())
    }

    @Test
    fun offlineAndUnconfiguredRejectCleanlyAndHttpsEnforced() {
        val unconfigured = OcrModelStore(rootDir, "", smartSightEnabled = { true })
        assertEquals(OcrModelStore.State.UNCONFIGURED, unconfigured.status(setOf(OcrScript.LATIN)).state)
        assertEquals(OcrModelStore.State.UNCONFIGURED, unconfigured.syncBlocking(setOf(OcrScript.LATIN)).state)

        // Plain HTTP non-loopback is rejected.
        assertFalse(OcrModelManifest.isSafeDownloadUrl("http://example.com/ocr"))
        assertFalse(OcrModelManifest.isSafeDownloadUrl("https://example.com/ocr?id=123"))
        assertTrue(OcrModelManifest.isSafeDownloadUrl("https://github.com/org/repo/releases/download/v1"))

        // Offline / unreachable server fails cleanly.
        val closedUrl = "http://127.0.0.1:${server.port}/ocr"
        server.shutdown()
        val offline = OcrModelStore(rootDir, closedUrl, smartSightEnabled = { true }, allowLoopbackHttpForTest = true)
        val res = offline.syncBlocking(setOf(OcrScript.LATIN))
        assertEquals(OcrModelStore.State.FAILED, res.state)
        assertEquals("manifest_fetch_failed", res.error)
    }

    @Test
    fun oversizedBodyIsRejectedBeforeInstall() {
        val baseUrl = "http://127.0.0.1:${server.port}/ocr"
        val dp = "detp".toByteArray()
        val db = "detb".toByteArray()
        val ed = "a\nb\n".toByteArray()

        server.enqueue(MockResponse().setBody(manifestJson(baseUrl, dp, db, dp, db, ed)))
        server.enqueue(MockResponse().setBody(Buffer().write("detp-plus-unexpected-trailing-bytes".toByteArray())))

        val store = OcrModelStore(rootDir, baseUrl, smartSightEnabled = { consent }, allowLoopbackHttpForTest = true)
        val res = store.syncBlocking(setOf(OcrScript.LATIN))
        assertEquals(OcrModelStore.State.FAILED, res.state)
        assertFalse(File(rootDir, "v5.0/PP-OCRv5_mobile_det.param").exists())
    }

    @Test
    fun consentRevokedMidDownloadInstallsNothing() {
        val baseUrl = "http://127.0.0.1:${server.port}/ocr"
        val dp = "detp".toByteArray()
        val db = "detb".toByteArray()
        val ed = "a\nb\n".toByteArray()

        server.enqueue(MockResponse().setBody(manifestJson(baseUrl, dp, db, dp, db, ed)))
        server.enqueue(MockResponse().setBody(Buffer().write(dp)))

        var checks = 0
        // First check (sync start) passes; the check before the first install sees consent revoked.
        val store = OcrModelStore(rootDir, baseUrl, smartSightEnabled = { checks++ == 0 }, allowLoopbackHttpForTest = true)
        val res = store.syncBlocking(setOf(OcrScript.LATIN))
        assertEquals(OcrModelStore.State.NOT_DOWNLOADED, res.state)
        assertEquals("consent_off", res.error)
        assertFalse(rootDir.exists())
    }
}
