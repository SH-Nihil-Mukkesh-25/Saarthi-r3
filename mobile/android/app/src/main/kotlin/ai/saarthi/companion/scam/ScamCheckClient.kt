package ai.saarthi.companion.scam

import ai.saarthi.companion.TemplateLines
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Tier 2 (S8 client): POST /v1/scam/check with redacted text only. Accepts [CompanionRedactedText],
 * so raw text cannot be sent by mistake. Returns null when there is no backend, on any HTTP error,
 * on bad JSON or on timeout; the caller then uses the softer line. Never logs the text.
 */
class ScamCheckClient(
    private val baseUrl: () -> String?,
    private val jwt: () -> String?,
    private val http: OkHttpClient = DEFAULT_HTTP,
) : Tier2Checker {

    override fun check(text: CompanionRedactedText, source: MessageSource, tier1Score: Double, lang: String): Tier2Result? {
        val base = baseUrl()?.trimEnd('/')?.takeIf { it.isNotBlank() } ?: return null
        val body = JSONObject()
            .put("redacted_text", text.value.take(MAX_TEXT))
            .put("source", source.wire)
            .put("tier1_score", tier1Score.coerceIn(0.0, 1.0))
            .put("lang", TemplateLines.normalize(lang))
            .toString()
            .toRequestBody(JSON)
        val request = Request.Builder().url("$base/v1/scam/check").post(body).apply {
            jwt()?.let { header("Authorization", "Bearer $it") }
        }.build()
        return runCatching {
            http.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                parse(resp.body?.string() ?: return null)
            }
        }.getOrNull()
    }

    private fun parse(json: String): Tier2Result? {
        val o = JSONObject(json)
        val fallback = if (o.isNull("fallback")) null else o.getString("fallback")
        val type = if (o.isNull("scam_type")) null else ScamType.fromWire(o.getString("scam_type")) ?: return null
        return Tier2Result(type, o.optDouble("confidence", 0.0), fallback)
    }

    companion object {
        private const val MAX_TEXT = 1000
        private const val CALL_TIMEOUT_SECONDS = 3L
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val DEFAULT_HTTP: OkHttpClient by lazy {
            OkHttpClient.Builder().callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
        }
    }
}
