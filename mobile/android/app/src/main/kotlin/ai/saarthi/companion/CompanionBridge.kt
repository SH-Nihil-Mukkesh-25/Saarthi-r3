package ai.saarthi.companion

import android.content.Context
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

/**
 * F7 bridge logic for MethodChannel("saarthi/companion"). Plain maps in, plain values out, so it
 * can be tested without Flutter. Refuses unknown consent keys, sources and non-boolean values.
 */
class CompanionBridgeLogic(
    private val consent: ConsentStore,
    private val lines: TemplateLines,
    private val setFamily: (familyId: String?, name: String?, phone: String?) -> Unit,
) {
    fun handle(method: String, args: Map<String, Any?>): Any? = when (method) {
        "getConsents" -> ConsentKey.values().associate { it.wire to consent.isOn(it) }
        "setConsent" -> setConsent(args)
        "getDisclosure" -> ConsentKey.fromWire(args["key"] as? String ?: "")
            ?.let { lines.text("consent.${it.wire}.disclosure", args["lang"] as? String ?: "en") }
            ?.takeIf { it.isNotEmpty() }
        "setFamilyLink" -> {
            setFamily(args["familyId"] as? String, args["name"] as? String, args["phone"] as? String)
            true
        }
        else -> NOT_IMPLEMENTED
    }

    private fun setConsent(args: Map<String, Any?>): Boolean {
        val key = ConsentKey.fromWire(args["key"] as? String ?: "") ?: return false
        val on = args["on"] as? Boolean ?: return false
        val source = ConsentSource.fromWire(args["source"] as? String ?: "") ?: return false
        consent.set(key, on, source)
        return true
    }

    companion object {
        /** Sentinel: the method is not part of this channel. */
        val NOT_IMPLEMENTED = Any()
    }
}

object CompanionBridge {
    const val CHANNEL = "saarthi/companion"

    fun register(engine: FlutterEngine, context: Context) {
        val app = context.applicationContext
        val logic = CompanionBridgeLogic(ConsentStore.get(app), TemplateLines.get(app)) { id, name, phone ->
            PrefsFamilyLink.get(app).set(id, name, phone)
        }
        MethodChannel(engine.dartExecutor.binaryMessenger, CHANNEL).setMethodCallHandler { call, result ->
            @Suppress("UNCHECKED_CAST")
            val args = (call.arguments as? Map<String, Any?>) ?: emptyMap()
            val value = runCatching { logic.handle(call.method, args) }
            when {
                value.isFailure -> result.error("companion_error", call.method, null)
                value.getOrNull() === CompanionBridgeLogic.NOT_IMPLEMENTED -> result.notImplemented()
                else -> result.success(value.getOrNull())
            }
        }
    }
}
