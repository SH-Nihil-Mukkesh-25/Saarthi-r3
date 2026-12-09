package ai.saarthi.debug

import ai.saarthi.accessibility.SaarthiAccessibilityService
import ai.saarthi.perception.PerceptionDiagnostics
import ai.saarthi.perception.PerceptionStageTimings
import ai.saarthi.screen.ScreenSnapshot
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Visual intelligence Phase 5c — debug-only perception capture and stage timings (stripped from release;
 * `verifyNoTeachModeInRelease` forbids `ai.saarthi.debug` and this class name in main/release sources).
 *
 *   adb shell am broadcast -a ai.saarthi.debug.PERCEPTION_CAPTURE --es name settings_home_01
 *       Captures the current screen through the production capture path (API 34+ app window, API 30–33
 *       overlay-free) and writes to app-private files/perception_eval/:
 *         <name>.png            lossless screenshot (genuine pixels: test accounts only, see eval/perception/README.md)
 *         <name>.snapshot.json  accessibility snapshot, every text passed through Redactor
 *         <name>.item.json      draft manifest item, pre-filled from clickable accessibility nodes; must be reviewed
 *       Refuses sensitive screens and secure windows.
 *   adb shell am broadcast -a ai.saarthi.debug.PERCEPTION_TIMINGS_ON   (and _OFF)
 *       Appends per-stage timings of every guidance VISION-rung run to files/perception_eval/timings.jsonl.
 *   adb shell am broadcast -a ai.saarthi.debug.PERCEPTION_CLEAR
 *       Deletes files/perception_eval/ entirely and turns timings off.
 *
 * Pull: adb exec-out run-as ai.saarthi tar -c files/perception_eval > perception_eval.tar
 * Then move it to a private folder outside the repository and send PERCEPTION_CLEAR.
 */
class PerceptionCaptureRecorder : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        when (intent.action) {
            ACTION_CAPTURE -> capture(app, intent.getStringExtra("name"))
            ACTION_TIMINGS_ON -> timingsOn(app)
            ACTION_TIMINGS_OFF -> PerceptionDiagnostics.timingSink = null
            ACTION_CLEAR -> clear(app)
        }
    }

    private fun capture(context: Context, rawName: String?) {
        val service = SaarthiAccessibilityService.instance ?: run {
            Log.w(TAG, "Accessibility service not running")
            return
        }
        val name = safeName(rawName ?: "screen_${System.currentTimeMillis()}")
        service.capturePerceptionFrameForDebug { result, reason ->
            if (result == null) {
                Log.w(TAG, "Capture refused: $reason")
                return@capturePerceptionFrameForDebug
            }
            io.execute {
                runCatching { write(context, name, result) }
                    .onSuccess { Log.i(TAG, "Captured $name (${result.bitmap.width}x${result.bitmap.height}, ${result.captureRoute})") }
                    .onFailure { Log.w(TAG, "Write failed: ${it.javaClass.simpleName}") }
                result.bitmap.recycle()
            }
        }
    }

    private fun write(context: Context, name: String, c: SaarthiAccessibilityService.PerceptionDebugCapture) {
        val dir = outDir(context)
        File(dir, "$name.png").outputStream().use { c.bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
        File(dir, "$name.snapshot.json").writeText(
            JSONObject()
                .put("format", "saarthi.perception_capture.v1")
                .put("capture_route", c.captureRoute)
                .put("capture_ms", c.captureMs)
                .put("transparent_ms", c.transparentMs ?: JSONObject.NULL)
                .put("snapshot", c.redactedSnapshot.toJson())
                .toString(2),
        )
        File(dir, "$name.item.json").writeText(
            draftItem(context, name, c.bitmap.width, c.bitmap.height, c.redactedSnapshot).toString(2),
        )
    }

    private fun timingsOn(context: Context) {
        val file = File(outDir(context), TIMINGS_FILE)
        PerceptionDiagnostics.timingSink = { t -> io.execute { runCatching { file.appendText(timingJson(t).toString() + "\n") } } }
        Log.i(TAG, "Perception timings on: ${file.absolutePath}")
    }

    private fun clear(context: Context) {
        PerceptionDiagnostics.timingSink = null
        io.execute {
            val ok = File(context.filesDir, DIR).deleteRecursively()
            Log.i(TAG, "Cleared perception_eval: $ok")
        }
    }

    companion object {
        private const val TAG = "SaarthiPerceptionEval"
        const val ACTION_CAPTURE = "ai.saarthi.debug.PERCEPTION_CAPTURE"
        const val ACTION_TIMINGS_ON = "ai.saarthi.debug.PERCEPTION_TIMINGS_ON"
        const val ACTION_TIMINGS_OFF = "ai.saarthi.debug.PERCEPTION_TIMINGS_OFF"
        const val ACTION_CLEAR = "ai.saarthi.debug.PERCEPTION_CLEAR"
        const val DIR = "perception_eval"
        const val TIMINGS_FILE = "timings.jsonl"
        private const val PNG_QUALITY = 100 // ignored for PNG (always lossless)
        private const val MAX_NAME = 80

        private val io = Executors.newSingleThreadExecutor()

        private fun outDir(context: Context): File = File(context.filesDir, DIR).apply { mkdirs() }

        fun safeName(raw: String): String = raw.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(MAX_NAME)

        fun timingJson(t: PerceptionStageTimings): JSONObject = JSONObject()
            .put("route", t.captureRoute)
            .put("capture_ms", t.captureMs)
            .put("transparent_ms", t.transparentMs ?: JSONObject.NULL)
            .put("pixel_copy_ms", t.pixelCopyMs)
            .put("ocr_ms", t.ocrMs)
            .put("detector_ms", t.detectorMs)
            .put("fusion_ms", t.fusionMs)
            .put("resolve_ms", t.resolveMs)
            .put("total_ms", t.totalMs)
            .put("reused_frame", t.reusedFrame)
            .put("sdk", Build.VERSION.SDK_INT)

        /**
         * Draft manifest item (eval/perception/manifest.schema.json). Deliberately incomplete: no languages,
         * no target and no review, so `validate_manifest.py` rejects it until a person has labelled and
         * reviewed it. Controls come from clickable accessibility nodes only; node-less controls must be added
         * by hand. On the API 34+ window route the image is the app window, so boxes may need shifting.
         */
        fun draftItem(context: Context?, name: String, w: Int, h: Int, snap: ScreenSnapshot): JSONObject {
            val controls = JSONArray()
            snap.nodes.filter { it.clickable && it.visible && it.boundsNorm.size == 4 }.forEach { n ->
                val l = (n.boundsNorm[0] * w).coerceIn(0f, w.toFloat())
                val t = (n.boundsNorm[1] * h).coerceIn(0f, h.toFloat())
                val r = (n.boundsNorm[2] * w).coerceIn(0f, w.toFloat())
                val b = (n.boundsNorm[3] * h).coerceIn(0f, h.toFloat())
                if (r <= l || b <= t) return@forEach
                controls.put(
                    JSONObject()
                        .put("id", n.id)
                        .put("box", JSONArray(listOf(l.toDouble(), t.toDouble(), r.toDouble(), b.toDouble())))
                        .put("kind", "OTHER")
                        .put("a11y_node", true)
                        .put("label", n.text ?: n.desc ?: JSONObject.NULL),
                )
            }
            val appVersion = runCatching {
                context?.packageManager?.getPackageInfo(snap.packageName, 0)?.versionName
            }.getOrNull() ?: "unknown"
            return JSONObject()
                .put("id", name)
                .put("source", "GENUINE")
                .put("image", "$name.png")
                .put("width", w)
                .put("height", h)
                .put("device", Build.MODEL ?: "unknown")
                .put("android_version", Build.VERSION.RELEASE ?: "unknown")
                .put("app_package", snap.packageName)
                .put("app_version", appVersion)
                .put("languages", JSONArray())
                .put("categories", JSONArray())
                .put("text_lines", JSONArray())
                .put("controls", controls)
                .put("target", JSONObject.NULL)
                .put("draft", "pre-filled from accessibility; set kinds, add node-less controls, languages, target and review")
        }
    }
}
