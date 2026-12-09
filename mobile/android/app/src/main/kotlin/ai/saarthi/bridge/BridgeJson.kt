package ai.saarthi.bridge

import org.json.JSONArray
import org.json.JSONObject

/**
 * Converts method-channel arguments (Dart maps and lists) to org.json values.
 *
 * Nested maps and lists must be converted too: Android's JSONObject stores a raw Map as-is and
 * prints it with Map.toString() ("{role=switch, ...}"), which silently turned plan steps' pre /
 * target_spec / post and the goal_post into strings on the phone (device run J1_en_fix2).
 */
object BridgeJson {
    fun toJson(map: Map<*, *>): JSONObject {
        val obj = JSONObject()
        for ((k, v) in map) obj.put(k.toString(), toJsonValue(v))
        return obj
    }

    fun toJsonArray(items: Iterable<*>): JSONArray {
        val arr = JSONArray()
        for (v in items) arr.put(toJsonValue(v))
        return arr
    }

    private fun toJsonValue(v: Any?): Any = when (v) {
        null -> JSONObject.NULL
        is Map<*, *> -> toJson(v)
        is Iterable<*> -> toJsonArray(v)
        is Array<*> -> toJsonArray(v.asList())
        else -> v
    }
}
