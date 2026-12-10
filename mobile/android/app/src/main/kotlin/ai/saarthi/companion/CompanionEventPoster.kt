package ai.saarthi.companion

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Sends a [CompanionEvent] to POST /v1/family/{family_id}/events. Sends nothing unless the
 * event's consent is ON ([consentFor]: red_flag needs emergency_sharing, every other kind needs
 * share_with_family), a family is linked and the event passes [CompanionEvent.validate].
 * Blocking; call off the main thread.
 */
class CompanionEventPoster(
    private val baseUrl: () -> String?,
    private val jwt: () -> String?,
    private val family: FamilyLink,
    private val shareWithFamilyOn: () -> Boolean,
    private val http: OkHttpClient = DEFAULT_HTTP,
    private val emergencySharingOn: () -> Boolean = { false },
) {
    /** What a caller with a queue should do with the event next. */
    enum class SendResult {
        /** The server answered 2xx (202 = household consent off there; nothing to retry). */
        DELIVERED,

        /** Worth trying again later: no network, no backend config yet, 401/408/429/5xx. */
        RETRY,

        /** Never send this one: consent off, no family, invalid, or rejected by the server. */
        DROP,
    }

    /** true only when the server answered 2xx. */
    fun post(event: CompanionEvent): Boolean = send(event) == SendResult.DELIVERED

    fun send(event: CompanionEvent): SendResult {
        val consentOn = when (consentFor(event.kind)) {
            ConsentKey.EMERGENCY_SHARING -> emergencySharingOn()
            else -> shareWithFamilyOn()
        }
        if (!consentOn) return SendResult.DROP
        val familyId = family.familyId() ?: return SendResult.DROP
        if (event.validate().isNotEmpty()) return SendResult.DROP
        val base = baseUrl()?.trimEnd('/')?.takeIf { it.isNotBlank() } ?: return SendResult.RETRY
        val token = jwt()?.takeIf { it.isNotBlank() } ?: return SendResult.RETRY
        val request = Request.Builder()
            .url("$base/v1/family/$familyId/events")
            .post(event.toJson().toString().toRequestBody(JSON))
            .header("Authorization", "Bearer $token")
            .build()
        val code = runCatching { http.newCall(request).execute().use { it.code } }.getOrNull()
            ?: return SendResult.RETRY
        return when {
            code in 200..299 -> SendResult.DELIVERED
            code == 401 || code == 408 || code == 429 || code >= 500 -> SendResult.RETRY
            else -> SendResult.DROP
        }
    }

    companion object {
        private const val CALL_TIMEOUT_SECONDS = 5L
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val DEFAULT_HTTP: OkHttpClient by lazy {
            OkHttpClient.Builder().callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
        }

        /** The consent that must be ON for an event of [kind] to leave the phone. */
        fun consentFor(kind: String): ConsentKey =
            if (kind == "red_flag") ConsentKey.EMERGENCY_SHARING else ConsentKey.SHARE_WITH_FAMILY
    }
}
