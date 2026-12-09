package ai.saarthi.bridge

import ai.saarthi.resolve.PostSpec
import ai.saarthi.resolve.PostconditionEvaluator
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device run J1_en_fix2 (2026-12-10): the method channel hands nested Dart maps to Kotlin as
 * Map objects. Putting them into a JSONObject without wrapping made Android serialise them as
 * "{role=switch, ...}" strings, so the Wi-Fi goal_post became "package is Settings" and every
 * step lost its pre / target_spec / post.
 */
class BridgeJsonTest {

    private val goal: Map<String, Any?> = mapOf(
        "element_state" to mapOf("label_any" to listOf("Use Wi-Fi", "Wi-Fi", "WLAN"), "role" to "switch", "checked" to true),
        "package" to "com.android.settings",
    )

    @Test
    fun `nested maps and lists become JSON objects and arrays`() {
        val step: Map<String, Any?> = mapOf(
            "stepId" to "w4",
            "pre" to mapOf("package" to "com.android.settings", "must_have" to listOf(mapOf("text_any" to listOf("WLAN"), "role" to "switch"))),
            "expectedAfter" to goal,
            "regionHint" to null,
        )
        val obj = BridgeJson.toJson(step)
        assertTrue(obj.get("pre") is JSONObject)
        val mustHave = obj.getJSONObject("pre").get("must_have")
        assertTrue(mustHave is JSONArray)
        assertTrue((mustHave as JSONArray).get(0) is JSONObject)
        assertTrue(obj.get("expectedAfter") is JSONObject)
        assertEquals(JSONObject.NULL, obj.get("regionHint"))
        // Survives a string round trip the way the service stores it.
        val again = JSONObject(obj.toString())
        assertEquals("switch", again.getJSONObject("pre").getJSONArray("must_have").getJSONObject(0).getString("role"))
    }

    @Test
    fun `wifi goal_post parses as a checked-switch condition not a package-only one`() {
        val post = PostSpec.fromJsonString(BridgeJson.toJson(goal).toString())
        assertTrue(post is PostSpec.Legacy)
        val cond = (post as PostSpec.Legacy).condition
        assertTrue("got $cond", cond is PostconditionEvaluator.Postcondition.ElementState)
        assertEquals(true, (cond as PostconditionEvaluator.Postcondition.ElementState).checked)
    }
}
