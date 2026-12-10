package ai.saarthi.companion

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Sends a [CompanionEvent] to POST /v1/family/{family_id}/events. Sends nothing unless
 * share_with_family is ON, a family is linked and the event passes [CompanionEvent.validate].
 * Blocking; call off the main thread. Returns true only when the server answered 2xx.
 */
class CompanionEventPoster(
    private val baseUrl: () -> String?,
    private val jwt: () -> String?,
    private val family: FamilyLink,
    private val shareWithFamilyOn: () -> Boolean,
    private val http: OkHttpClient = DEFAULT_HTTP,
) {
    fun post(event: CompanionEvent): Boolean {
        if (!shareWithFamilyOn()) return false
        val familyId = family.familyId() ?: return false
        if (event.validate().isNotEmpty()) return false
        val base = baseUrl()?.trimEnd('/')?.takeIf { it.isNotBlank() } ?: return false
        val request = Request.Builder()
            .url("$base/v1/family/$familyId/events")
            .post(event.toJson().toString().toRequestBody(JSON))
            .apply { jwt()?.let { header("Authorization", "Bearer $it") } }
            .build()
        return runCatching { http.newCall(request).execute().use { it.isSuccessful } }.getOrDefault(false)
    }

    companion object {
        private const val CALL_TIMEOUT_SECONDS = 5L
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val DEFAULT_HTTP: OkHttpClient by lazy {
            OkHttpClient.Builder().callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
        }
    }
}
