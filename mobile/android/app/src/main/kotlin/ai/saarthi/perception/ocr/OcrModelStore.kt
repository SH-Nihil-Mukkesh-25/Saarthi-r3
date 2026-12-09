package ai.saarthi.perception.ocr

import ai.saarthi.perception.OcrScript
import ai.saarthi.settings.NativeSettings
import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * On-demand HTTPS model downloader and verified local store under `noBackupFilesDir/ocr/<version>/`.
 *
 * Privacy & safety invariants:
 * - Downloads only when Smart Sight consent is ON and [baseUrl] is configured.
 * - HTTPS only, zero query parameters, zero identifying headers (plain OkHttp GET).
 * - Downloads to `<file>.tmp`, verifies SHA-256 and exact byte length, then atomically renames.
 * - Deletes `.tmp` / corrupted files on mismatch, deletes everything on consent revocation,
 *   and removes old `<version>` directories once a newer version is verified.
 */
class OcrModelStore(
    private val rootDir: File,
    private val baseUrl: String,
    private val smartSightEnabled: () -> Boolean,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val allowLoopbackHttpForTest: Boolean = false,
) {
    enum class State { UNCONFIGURED, NOT_DOWNLOADED, DOWNLOADING, READY, FAILED }

    data class ModelFiles(
        val paramFile: File,
        val binFile: File,
        val dictFile: File? = null,
    )

    data class SyncResult(
        val state: State,
        val version: String? = null,
        val error: String? = null,
        val downloadedBytes: Long = 0L,
    )

    data class StatusSnapshot(
        val state: State,
        val downloadedBytes: Long,
        val installedScripts: Set<OcrScript>,
        val baseUrlConfigured: Boolean,
    )

    fun isConfigured(): Boolean =
        baseUrl.isNotBlank() && OcrModelManifest.isSafeDownloadUrl(baseUrl.trimEnd('/'), allowLoopbackHttpForTest)

    fun status(scripts: Set<OcrScript>): StatusSnapshot {
        if (!isConfigured()) {
            return StatusSnapshot(State.UNCONFIGURED, totalBytesOnDisk(), installedScripts(), false)
        }
        val installed = installedScripts()
        val detReady = activeDetectorFiles() != null
        val scriptsReady = scripts.all { it == OcrScript.UNKNOWN || it in installed }
        val state = if (detReady && scriptsReady && installed.isNotEmpty()) State.READY else State.NOT_DOWNLOADED
        return StatusSnapshot(state, totalBytesOnDisk(), installed, true)
    }

    fun activeVersionDir(): File? {
        if (!rootDir.isDirectory) return null
        return rootDir.listFiles()
            ?.filter { it.isDirectory && !it.name.endsWith(".tmp") }
            ?.maxByOrNull { it.lastModified() }
    }

    fun activeDetectorFiles(): ModelFiles? {
        val dir = activeVersionDir() ?: return null
        val param = File(dir, "PP-OCRv5_mobile_det.param")
        val bin = File(dir, "PP-OCRv5_mobile_det.bin")
        return if (param.isFile && bin.isFile) ModelFiles(param, bin) else null
    }

    fun activeRecognizerFiles(script: OcrScript): ModelFiles? {
        val dir = activeVersionDir() ?: return null
        val prefix = modelPrefixFor(script) ?: return null
        val param = File(dir, "$prefix.param")
        val bin = File(dir, "$prefix.bin")
        val dict = File(dir, "$prefix.dict.txt")
        return if (param.isFile && bin.isFile && dict.isFile) ModelFiles(param, bin, dict) else null
    }

    fun activeLearnedDetectorFiles(): ModelFiles? {
        val dir = activeVersionDir() ?: return null
        val param = File(dir, "ui_picodet.param")
        val bin = File(dir, "ui_picodet.bin")
        return if (param.isFile && bin.isFile) ModelFiles(param, bin) else null
    }

    fun installedScripts(): Set<OcrScript> {
        val out = LinkedHashSet<OcrScript>()
        for (s in listOf(OcrScript.LATIN, OcrScript.TAMIL, OcrScript.DEVANAGARI)) {
            if (activeRecognizerFiles(s) != null) out += s
        }
        return out
    }

    fun totalBytesOnDisk(): Long {
        if (!rootDir.exists()) return 0L
        return rootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /**
     * Fetches `<baseUrl>/ocr_models.manifest.json`, checks manifest version, downloads only
     * needed entries for [scripts], verifies SHA-256, atomically promotes, and prunes older versions.
     */
    fun syncBlocking(scripts: Set<OcrScript>, includeLearnedDetector: Boolean = false): SyncResult {
        if (!smartSightEnabled()) {
            onConsentRevoked()
            return SyncResult(State.NOT_DOWNLOADED, error = "consent_off")
        }
        val cleanBase = baseUrl.trim().trimEnd('/')
        if (!OcrModelManifest.isSafeDownloadUrl(cleanBase, allowLoopbackHttpForTest)) {
            return SyncResult(State.UNCONFIGURED, error = "base_url_unconfigured")
        }
        val manifestUrl = "$cleanBase/$MANIFEST_FILE"
        if (!OcrModelManifest.isSafeDownloadUrl(manifestUrl, allowLoopbackHttpForTest)) {
            return SyncResult(State.FAILED, error = "unsafe_manifest_url")
        }

        val manifestRaw = fetchString(manifestUrl)
            ?: return SyncResult(State.FAILED, error = "manifest_fetch_failed")
        val manifest = OcrModelManifest.parse(manifestRaw, allowLoopbackHttpForTest)
            ?: return SyncResult(State.FAILED, error = "manifest_invalid")

        val entries = manifest.entriesFor(scripts, includeLearnedDetector)
        if (entries.isEmpty()) {
            return SyncResult(State.FAILED, error = "no_matching_models")
        }
        val manifestVersion = entries.first().version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val versionDir = File(rootDir, manifestVersion)
        versionDir.mkdirs()

        var totalBytes = 0L
        for (entry in entries) {
            val target = File(versionDir, entry.localFileName())
            if (target.isFile && target.length() == entry.bytes && sha256(target) == entry.sha256) {
                totalBytes += target.length()
                continue
            }
            val tmp = File(versionDir, "${entry.localFileName()}.tmp")
            tmp.delete()
            val ok = downloadAndVerify(entry.url, tmp, entry.bytes, entry.sha256)
            if (!ok) {
                tmp.delete()
                target.delete()
                return SyncResult(State.FAILED, version = manifestVersion, error = "download_or_checksum_failed:${entry.id}")
            }
            if (!smartSightEnabled()) {
                // Consent revoked mid-download: discard everything, never install.
                tmp.delete()
                onConsentRevoked()
                return SyncResult(State.NOT_DOWNLOADED, error = "consent_off")
            }
            if (!atomicReplace(tmp, target)) {
                tmp.delete()
                return SyncResult(State.FAILED, version = manifestVersion, error = "atomic_rename_failed:${entry.id}")
            }
            totalBytes += target.length()
        }

        // Remove all older versions once the new version directory is verified complete.
        rootDir.listFiles()?.forEach { child ->
            if (child.isDirectory && child.name != manifestVersion) {
                child.deleteRecursively()
            }
        }
        return SyncResult(State.READY, version = manifestVersion, downloadedBytes = totalBytes)
    }

    /** Deletes all downloaded OCR models and temp files immediately. */
    fun deleteAllModels(): Boolean {
        if (!rootDir.exists()) return true
        return rootDir.deleteRecursively()
    }

    /** Called whenever Smart Sight consent is revoked. */
    fun onConsentRevoked() {
        deleteAllModels()
    }

    private fun fetchString(url: String): String? = runCatching {
        val req = Request.Builder().url(url).get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            resp.body?.string()
        }
    }.getOrNull()

    private fun downloadAndVerify(url: String, tmpFile: File, expectedBytes: Long, expectedSha256: String): Boolean =
        runCatching {
            val req = Request.Builder().url(url).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return false
                val body = resp.body ?: return false
                val md = MessageDigest.getInstance("SHA-256")
                var written = 0L
                tmpFile.outputStream().use { out ->
                    body.byteStream().use { inp ->
                        val buf = ByteArray(16_384)
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            written += n
                            // Never accept more bytes than the manifest declares (bounded disk use).
                            if (written > expectedBytes) return false
                            md.update(buf, 0, n)
                            out.write(buf, 0, n)
                        }
                    }
                }
                if (written != expectedBytes) return false
                val digest = md.digest().joinToString("") { "%02x".format(it) }
                digest == expectedSha256
            }
        }.getOrDefault(false)

    private fun atomicReplace(tmp: File, dest: File): Boolean {
        if (dest.exists() && !dest.delete()) return false
        return tmp.renameTo(dest)
    }

    companion object {
        const val MANIFEST_FILE = "ocr_models.manifest.json"
        const val WORK_NAME = "saarthi_ocr_model_sync"

        fun defaultDir(context: Context): File = File(context.noBackupFilesDir, "ocr")

        fun create(context: Context, baseUrl: String): OcrModelStore = OcrModelStore(
            rootDir = defaultDir(context),
            baseUrl = baseUrl,
            smartSightEnabled = { NativeSettings.smartSight(context) },
        )

        fun modelPrefixFor(script: OcrScript): String? = when (script) {
            OcrScript.LATIN -> "en_PP-OCRv5_mobile_rec"
            OcrScript.TAMIL -> "ta_PP-OCRv5_mobile_rec"
            OcrScript.DEVANAGARI -> "devanagari_PP-OCRv5_mobile_rec"
            OcrScript.UNKNOWN -> null
        }

        fun sha256(file: File): String? = runCatching {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { inp ->
                val buf = ByteArray(16_384)
                while (true) {
                    val n = inp.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}

/**
 * WorkManager background task for downloading language-specific PP-OCRv5 models over HTTPS.
 */
class OcrModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!NativeSettings.smartSight(applicationContext)) {
            OcrModelStore.create(applicationContext, "").onConsentRevoked()
            return Result.success()
        }
        val baseUrl = inputData.getString(KEY_BASE_URL).orEmpty()
        val rawScripts = inputData.getStringArray(KEY_SCRIPTS).orEmpty()
        val scripts = rawScripts.mapNotNull { runCatching { OcrScript.valueOf(it) }.getOrNull() }.toSet()
        val includeDetector = inputData.getBoolean(KEY_INCLUDE_DETECTOR, false)

        val store = OcrModelStore.create(applicationContext, baseUrl)
        val sync = store.syncBlocking(scripts.ifEmpty { setOf(OcrScript.LATIN) }, includeLearnedDetector = includeDetector)
        return when (sync.state) {
            OcrModelStore.State.READY, OcrModelStore.State.UNCONFIGURED -> Result.success()
            OcrModelStore.State.FAILED -> Result.retry()
            OcrModelStore.State.NOT_DOWNLOADED, OcrModelStore.State.DOWNLOADING -> Result.failure()
        }
    }

    companion object {
        const val KEY_BASE_URL = "base_url"
        const val KEY_SCRIPTS = "scripts"
        const val KEY_INCLUDE_DETECTOR = "include_detector"
    }
}

object OcrModelDownloadScheduler {
    fun enqueue(
        context: Context,
        baseUrl: String,
        scripts: Set<OcrScript>,
        wifiOnly: Boolean = true,
        includeLearnedDetector: Boolean = false,
    ) {
        if (!NativeSettings.smartSight(context)) return
        if (!OcrModelManifest.isSafeDownloadUrl(baseUrl.trim().trimEnd('/'))) return

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val data = workDataOf(
            OcrModelDownloadWorker.KEY_BASE_URL to baseUrl.trim().trimEnd('/'),
            OcrModelDownloadWorker.KEY_SCRIPTS to scripts.map { it.name }.toTypedArray(),
            OcrModelDownloadWorker.KEY_INCLUDE_DETECTOR to includeLearnedDetector,
        )

        val request = OneTimeWorkRequestBuilder<OcrModelDownloadWorker>()
            .setConstraints(constraints)
            .setInputData(data)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            OcrModelStore.WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancelAndClear(context: Context, store: OcrModelStore) {
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(OcrModelStore.WORK_NAME) }
        store.onConsentRevoked()
    }
}
