package ai.saarthi.companion.memory

import ai.saarthi.companion.ConsentKey
import ai.saarthi.companion.ConsentStore
import ai.saarthi.companion.FamilyLink
import ai.saarthi.net.BackendConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Production wiring for [MemoryShareSync]: OkHttp to /v1/family/phone/memory/{path} with the
 * device JWT, on one background thread so sends never block the Flutter channel and stay in order.
 * A failed send is not queued: the next change, or the next app start, sends a fresh snapshot.
 */
object MemoryShareRuntime {
    private const val CALL_TIMEOUT_SECONDS = 8L
    private val JSON = "application/json; charset=utf-8".toMediaType()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "memory-share").apply { isDaemon = true } }
    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder().callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
    }

    fun build(store: MemoryStore, consent: ConsentStore, link: FamilyLink): MemoryShareSync = MemoryShareSync(
        people = store::people,
        items = { MemoryStore.ITEM_ATTRS.keys.flatMap(store::items) },
        shareOn = { consent.isOn(ConsentKey.MEMORY_FAMILY_SHARE) },
        memoryOn = { consent.isOn(ConsentKey.MEMORY_SAVE) },
        paired = { link.familyId() != null },
        post = ::post,
    )

    fun sync(share: MemoryShareSync) {
        worker.execute { runCatching { share.sync() } }
    }

    fun consent(share: MemoryShareSync, on: Boolean) {
        worker.execute { runCatching { share.consentChanged(on) } }
    }

    private fun post(path: String, body: JSONObject): Int? {
        val base = BackendConfig.baseUrl?.trimEnd('/')?.takeIf { it.isNotBlank() } ?: return null
        val token = BackendConfig.deviceJwt?.takeIf { it.isNotBlank() } ?: return null
        val request = Request.Builder()
            .url("$base/v1/family/phone/memory/$path")
            .post(body.toString().toRequestBody(JSON))
            .header("Authorization", "Bearer $token")
            .build()
        return runCatching { http.newCall(request).execute().use { it.code } }.getOrNull()
    }
}
