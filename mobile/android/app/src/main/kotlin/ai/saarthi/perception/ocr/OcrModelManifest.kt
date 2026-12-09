package ai.saarthi.perception.ocr

import ai.saarthi.perception.OcrScript
import org.json.JSONArray
import org.json.JSONObject

/**
 * Parsed `ocr_models.manifest.json` produced by `tools/ocr/convert_ppocrv5.py`.
 * Only HTTPS URLs (or loopback HTTP strictly in unit tests) with zero query parameters are accepted.
 */
data class OcrModelManifest(
    val schemaVersion: Int,
    val runtime: String,
    val files: List<Entry>,
) {
    data class Entry(
        val id: String,
        val script: OcrScript?,
        val isSharedDet: Boolean,
        val kind: Kind,
        val version: String,
        val url: String,
        val sha256: String,
        val bytes: Long,
        val licence: String,
        val source: String,
    ) {
        enum class Kind { DET, REC, DICT, DETECTOR }

        /** Safe relative filename under `noBackupFilesDir/ocr/<version>/`. */
        fun localFileName(): String {
            val raw = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
            return when (kind) {
                Kind.DICT -> if (raw.endsWith(".txt")) raw else "$raw.txt"
                Kind.DET, Kind.REC, Kind.DETECTOR -> raw
            }
        }
    }

    fun entriesFor(scripts: Set<OcrScript>, includeLearnedDetector: Boolean = false): List<Entry> {
        val wantedScripts = scripts.filter { it != OcrScript.UNKNOWN }.toSet()
        return files.filter { e ->
            when (e.kind) {
                Entry.Kind.DET -> true
                Entry.Kind.REC, Entry.Kind.DICT -> e.script != null && e.script in wantedScripts
                Entry.Kind.DETECTOR -> includeLearnedDetector
            }
        }
    }

    companion object {
        private val SHA256_RE = Regex("^[0-9a-f]{64}$")

        fun parse(rawJson: String, allowLoopbackHttpForTest: Boolean = false): OcrModelManifest? =
            runCatching {
                val root = JSONObject(rawJson)
                val schema = root.getInt("schema_version")
                val runtime = root.optString("runtime", "")
                if (schema != 1 || runtime != "ncnn") return null
                val arr: JSONArray = root.getJSONArray("files")
                val out = ArrayList<Entry>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.getString("id").trim()
                    val scriptRaw = o.getString("script").trim().lowercase()
                    val kindRaw = o.getString("kind").trim().lowercase()
                    val version = o.getString("version").trim()
                    val url = o.getString("url").trim()
                    val sha = o.getString("sha256").trim().lowercase()
                    val bytes = o.getLong("bytes")
                    val licence = o.optString("licence", "")
                    val source = o.optString("source", "")

                    if (id.isEmpty() || version.isEmpty() || bytes <= 0L) return null
                    if (!SHA256_RE.matches(sha)) return null
                    if (!isSafeDownloadUrl(url, allowLoopbackHttpForTest)) return null

                    val kind = when (kindRaw) {
                        "det" -> Entry.Kind.DET
                        "rec" -> Entry.Kind.REC
                        "dict" -> Entry.Kind.DICT
                        "detector" -> Entry.Kind.DETECTOR
                        else -> return null
                    }
                    val script = when (scriptRaw) {
                        "shared" -> null
                        "latin" -> OcrScript.LATIN
                        "tamil" -> OcrScript.TAMIL
                        "devanagari" -> OcrScript.DEVANAGARI
                        else -> return null
                    }
                    out += Entry(id, script, scriptRaw == "shared", kind, version, url, sha, bytes, licence, source)
                }
                OcrModelManifest(schema, runtime, out)
            }.getOrNull()

        /**
         * HTTPS only; rejects query parameters (`?`), fragments (`#`), and non-HTTPS hosts.
         */
        fun isSafeDownloadUrl(url: String, allowLoopbackHttpForTest: Boolean = false): Boolean {
            if (url.isBlank() || '?' in url || '#' in url) return false
            val parsed = runCatching { java.net.URI(url) }.getOrNull() ?: return false
            val host = parsed.host?.lowercase().orEmpty()
            if (host.isEmpty()) return false
            return when (parsed.scheme?.lowercase()) {
                "https" -> true
                "http" -> allowLoopbackHttpForTest && (host == "127.0.0.1" || host == "localhost" || host == "[::1]" || host == "::1")
                else -> false
            }
        }
    }
}
