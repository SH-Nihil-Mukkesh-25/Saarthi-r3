package ai.saarthi.screen

import ai.saarthi.net.model.TargetSpecDto
import ai.saarthi.net.model.WindowKind
import ai.saarthi.resolve.StepResolver
import ai.saarthi.screen.SnapshotBuilder.PxRect
import ai.saarthi.screen.SnapshotBuilder.RawTreeNode
import ai.saarthi.screen.SnapshotBuilder.RawWindow
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class P1P2ScreenUnderstandingTest {

    @Test
    fun `P1 merges visible child text into clickable and editable containers capped at 80 chars`() {
        val raw = listOf(
            ScreenNormalizer.RawNode(
                text = null,
                desc = null,
                viewId = "com.android.settings:id/row_notif",
                role = "other",
                boundsNorm = listOf(0.02, 0.20, 0.98, 0.30),
                clickable = true,
                checked = null,
                visible = true,
                nodeIndex = 0,
                parentIndex = -1,
            ),
            ScreenNormalizer.RawNode(
                text = "Notifications",
                desc = null,
                viewId = "android:id/title",
                role = "text",
                boundsNorm = listOf(0.15, 0.21, 0.85, 0.25),
                clickable = false,
                checked = null,
                visible = true,
                nodeIndex = 1,
                parentIndex = 0,
            ),
            ScreenNormalizer.RawNode(
                text = "Message, group & call tones and alert styles for this very long detailed description extra suffix",
                desc = null,
                viewId = "android:id/summary",
                role = "text",
                boundsNorm = listOf(0.15, 0.25, 0.90, 0.29),
                clickable = false,
                checked = null,
                visible = true,
                nodeIndex = 2,
                parentIndex = 0,
            ),
            ScreenNormalizer.RawNode(
                text = null,
                desc = "Search box",
                viewId = "com.android.settings:id/search_bar",
                role = "edit_text",
                boundsNorm = listOf(0.05, 0.10, 0.95, 0.17),
                clickable = false,
                checked = null,
                visible = true,
                editable = true,
                nodeIndex = 3,
                parentIndex = -1,
            ),
            ScreenNormalizer.RawNode(
                text = "Search settings",
                desc = null,
                viewId = "com.android.settings:id/search_hint",
                role = "text",
                boundsNorm = listOf(0.12, 0.11, 0.80, 0.16),
                clickable = false,
                checked = null,
                visible = true,
                nodeIndex = 4,
                parentIndex = 3,
            ),
        )

        val snap = ScreenNormalizer.normalizeAndRedact("p1_merge", "com.android.settings", null, raw)!!
        assertEquals(2, snap.elements.size)
        val notif = snap.elements[0]
        assertTrue(notif.clickable)
        assertTrue(notif.text!!.startsWith("Notifications · Message, group"))
        assertTrue("Merged text exceeds 80 chars: ${notif.text!!.length}", notif.text!!.length <= 80)

        val edit = snap.elements[1]
        assertEquals("edit_text", edit.role)
        assertEquals("Search box · Search settings", edit.text)
    }

    @Test
    fun `P1 merged chat rows still pass Redactor and default-deny chat-row masking`() {
        val raw = listOf(
            ScreenNormalizer.RawNode(
                text = null,
                desc = null,
                viewId = "com.whatsapp:id/contact_row_container",
                role = "list_item",
                boundsNorm = listOf(0.0, 0.20, 1.0, 0.30),
                clickable = true,
                checked = null,
                visible = true,
                nodeIndex = 0,
                parentIndex = -1,
            ),
            ScreenNormalizer.RawNode(
                text = "Amma +91 9876543210",
                desc = null,
                viewId = "com.whatsapp:id/conversations_row_contact_name",
                role = "text",
                boundsNorm = listOf(0.2, 0.21, 0.8, 0.25),
                clickable = false,
                checked = null,
                visible = true,
                nodeIndex = 1,
                parentIndex = 0,
            ),
            ScreenNormalizer.RawNode(
                text = "Call me back urgent",
                desc = null,
                viewId = "com.whatsapp:id/single_msg_tv",
                role = "text",
                boundsNorm = listOf(0.2, 0.25, 0.8, 0.29),
                clickable = false,
                checked = null,
                visible = true,
                nodeIndex = 2,
                parentIndex = 0,
            ),
            ScreenNormalizer.RawNode(
                text = "Settings",
                desc = "Settings",
                viewId = "com.whatsapp:id/menuitem_settings",
                role = "button",
                boundsNorm = listOf(0.8, 0.08, 0.96, 0.14),
                clickable = true,
                checked = null,
                visible = true,
                nodeIndex = 3,
                parentIndex = -1,
            ),
        )

        val snap = ScreenNormalizer.normalizeAndRedact("p1_chat", "com.whatsapp", null, raw)!!
        assertEquals(2, snap.elements.size)
        val chatEl = snap.elements[0]
        assertFalse("Must mask personal contact name", chatEl.text.orEmpty().contains("Amma"))
        assertFalse("Must mask phone number", chatEl.text.orEmpty().contains("9876543210"))
        assertEquals("[chat_row]", chatEl.text)
        assertEquals("Settings", snap.elements[1].text)
    }

    @Test
    fun `P2 filters overlay chrome keyboard and tags pip system input_method application windows`() {
        val w = 1080
        val h = 2400
        val windows = listOf(
            RawWindow(0, SnapshotBuilder.WINDOW_TYPE_APPLICATION, "com.whatsapp", 0, PxRect(0, 0, w, h)),
            RawWindow(1, SnapshotBuilder.WINDOW_TYPE_SYSTEM, "com.android.systemui", 1, PxRect(0, 0, w, 90)),
            RawWindow(2, SnapshotBuilder.WINDOW_TYPE_INPUT_METHOD, "com.google.android.inputmethod.latin", 2, PxRect(0, 1500, w, h)),
            RawWindow(3, SnapshotBuilder.WINDOW_TYPE_ACCESSIBILITY_OVERLAY, "ai.saarthi", 9, PxRect(0, 2000, w, h)),
            RawWindow(4, SnapshotBuilder.WINDOW_TYPE_APPLICATION, "com.google.android.youtube", 3, PxRect(680, 120, 1060, 420)),
        )
        val nodes = mutableListOf(
            RawTreeNode(-1, 0, "android.widget.Button", "com.whatsapp:id/send", "Send", "Send", PxRect(920, 1360, 1050, 1460), clickable = true),
            RawTreeNode(-1, 1, "android.widget.TextView", "com.android.systemui:id/clock", "10:30", null, PxRect(40, 18, 160, 72)),
            RawTreeNode(-1, 1, "android.widget.TextView", "com.android.systemui:id/battery_percentage", "85%", null, PxRect(940, 18, 1040, 72)),
            RawTreeNode(-1, 3, "android.widget.TextView", "ai.saarthi:id/caption", "Tap Send", null, PxRect(40, 2050, 1000, 2200), clickable = true),
            RawTreeNode(-1, 4, "android.widget.ImageButton", "com.google.android.youtube:id/pip_close", null, "Close PiP", PxRect(980, 130, 1050, 200), clickable = true),
        )
        for (k in listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P")) {
            nodes.add(RawTreeNode(-1, 2, "android.inputmethodservice.Keyboard", "ime:id/$k", k, k, PxRect(40, 1600, 120, 1750), clickable = true))
        }

        val snap = SnapshotBuilder.build(1L, windows, nodes, w, h)
        assertTrue(snap.imeVisible)
        assertTrue(snap.windows.any { it.isIme && it.kind == WindowKind.INPUT_METHOD })
        assertTrue(snap.windows.any { it.kind == WindowKind.PIP })

        val redacted = ScreenNormalizer.normalizeAndRedact(
            snapshotId = "p2_win",
            packageName = snap.packageName,
            windowClass = snap.activityClass,
            rawNodes = snap.toRawNodesForBackend(),
            imeVisible = snap.imeVisible,
        )!!
        assertTrue(redacted.imeVisible)
        assertFalse(redacted.elements.any { it.text == "10:30" || it.text == "85%" })
        assertFalse(redacted.elements.any { it.text in setOf("Q", "W", "E", "Tap Send") })
        assertTrue(redacted.elements.any { it.text == "Send" })
    }

    @Test
    fun `P1_P2 recorded replay experiment shrinks tree and preserves target resolution`() {
        val fixtures = listOf(
            "samsung_settings_wifi_step.json",
            "wifi_toggle_complete.json",
            "youtube_loading_layout_settles.json",
            "continuous_content_no_flicker.json",
            "recovery_arrow_clears_on_target_found.json",
        )
        var totalFlatNodes = 0
        var totalMergedNodes = 0
        var flatHits = 0
        var mergedHits = 0
        var targetsEvaluated = 0

        for (name in fixtures) {
            val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("replay/$name"))
            val fx = JSONObject(stream.bufferedReader(Charsets.UTF_8).readText())
            val snapJson = fx.getJSONArray("snapshots").getJSONObject(0)
            val screenSnap = ScreenSnapshot.fromJson(snapJson)

            val flatRaw = screenSnap.nodes.map { n ->
                ScreenNormalizer.RawNode(
                    text = n.text,
                    desc = n.desc,
                    viewId = n.resourceId,
                    role = n.role,
                    boundsNorm = n.boundsNorm.map { it.toDouble() },
                    clickable = n.clickable,
                    checked = n.checked,
                    visible = n.visible,
                    scrollable = n.scrollable,
                    clickableAncestorId = n.clickableAncestorId,
                    windowKind = n.windowKind.name.lowercase(),
                )
            }
            val flatSnap = ScreenNormalizer.normalizeAndRedactLegacy("flat_$name", screenSnap.packageName, screenSnap.activityClass, flatRaw, screenSnap.imeVisible)!!
            val mergedSnap = ScreenNormalizer.normalizeAndRedact("merged_$name", screenSnap.packageName, screenSnap.activityClass, screenSnap.toRawNodesForBackend(), screenSnap.imeVisible)!!

            totalFlatNodes += flatSnap.elements.size
            totalMergedNodes += mergedSnap.elements.size

            if (name == "samsung_settings_wifi_step.json") {
                targetsEvaluated++
                val spec = TargetSpecDto(packageName = "com.android.settings", labels = listOf("Connections"))
                if (StepResolver.resolve(spec, flatSnap).status == StepResolver.Status.RESOLVED) flatHits++
                if (StepResolver.resolve(spec, mergedSnap).status == StepResolver.Status.RESOLVED) mergedHits++
            } else if (name == "youtube_loading_layout_settles.json") {
                targetsEvaluated++
                val spec = TargetSpecDto(packageName = "com.google.android.youtube", labels = listOf("Settings"))
                if (StepResolver.resolve(spec, flatSnap).status == StepResolver.Status.RESOLVED) flatHits++
                if (StepResolver.resolve(spec, mergedSnap).status == StepResolver.Status.RESOLVED) mergedHits++
            }
        }

        println("FLAT_VS_MERGED flat_nodes=$totalFlatNodes merged_nodes=$totalMergedNodes flat_hits=$flatHits/$targetsEvaluated merged_hits=$mergedHits/$targetsEvaluated")
        assertTrue("Expected fewer noise/duplicate nodes after P1+P2", totalMergedNodes < totalFlatNodes)
        assertTrue("Expected merged hits >= flat hits", mergedHits >= flatHits)
        assertEquals(targetsEvaluated, mergedHits)
    }
}
