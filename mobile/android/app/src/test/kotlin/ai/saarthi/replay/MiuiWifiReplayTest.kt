package ai.saarthi.replay

import ai.saarthi.screen.ScreenSnapshot
import ai.saarthi.session.GuidanceSessionController.Effect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device run J1_en_fix2 (Redmi Note 9 Pro Max, MIUI, 2026-12-10): "Turn on Wi-Fi" was marked
 * COMPLETED on the Settings home page while the WLAN row still said "Off". The goal is a checked
 * Wi-Fi switch, which that page does not have.
 */
class MiuiWifiReplayTest {

    private fun miuiSettingsHome(): ScreenSnapshot {
        var y = 0.26f
        val nodes = ArrayList<ai.saarthi.screen.SnapNode>()
        nodes.add(Fx.title("Settings", rid = "com.android.settings:id/action_bar_title"))
        nodes.add(Fx.node("search", text = "Search settings", clickable = true, b = listOf(0.06f, 0.18f, 0.94f, 0.23f)))
        val rows = listOf(
            "About phone" to null, "System apps updater" to null, "Security status" to null,
            "SIM cards & mobile networks" to null, "WLAN" to "Off", "Bluetooth" to "On",
            "Portable hotspot" to "Off", "VPN" to null, "Connection & sharing" to null,
        )
        rows.forEachIndexed { k, (title, value) ->
            val rowId = "row$k"
            nodes.add(Fx.node(rowId, cls = "android.widget.LinearLayout", clickable = true, b = listOf(0f, y, 1f, y + 0.06f)))
            nodes.add(Fx.node("t$k", text = title, rid = "android:id/title", parentId = rowId, ancestorId = rowId,
                b = listOf(0.19f, y + 0.01f, 0.6f, y + 0.05f)))
            if (value != null) {
                nodes.add(Fx.node("v$k", text = value, rid = "com.android.settings:id/value_right", parentId = rowId,
                    ancestorId = rowId, b = listOf(0.8f, y + 0.01f, 0.88f, y + 0.05f)))
            }
            y += 0.066f
        }
        return Fx.screen("com.android.settings", *nodes.toTypedArray(), activity = "com.android.settings.MainSettings")
    }

    /** MIUI's WLAN page: the switch is an unlabeled android.widget.CheckBox beside a "WLAN" title. */
    private fun miuiWlanPage(on: Boolean): ScreenSnapshot = Fx.screen(
        "com.android.settings",
        Fx.title("WLAN", rid = "com.android.settings:id/action_bar_title_expand"),
        Fx.node("row", cls = "android.widget.LinearLayout", clickable = true, b = listOf(0f, 0.19f, 1f, 0.25f)),
        Fx.node("lbl", text = "WLAN", rid = "android:id/title", parentId = "row", ancestorId = "row", b = listOf(0.07f, 0.2f, 0.21f, 0.23f)),
        Fx.node("cb", cls = "android.widget.CheckBox", rid = "android:id/checkbox", checked = on, parentId = "row",
            ancestorId = "row", b = listOf(0.79f, 0.2f, 0.93f, 0.24f)),
        Fx.node("assist", text = "WLAN assistant", rid = "android:id/title", clickable = true, b = listOf(0.07f, 0.27f, 0.42f, 0.3f)),
        activity = "com.android.settings.SubSettings",
    )

    @Test
    fun `MIUI checkbox-style WLAN switch is recognised and completes the goal`() {
        for (lang in listOf("en", "ta", "hi")) {
            // The user tapped WLAN on Settings home: now on step 3 (optional "Internet / Wi-Fi").
            val r = ReplayRunner(Recipes.load(Recipes.WIFI, lang), startIndex = 2)
            r.settleOn(miuiWlanPage(on = false))
            assertEquals("$lang: on the switch step", 3, r.index)
            assertFalse(r.effects.any { it is Effect.Complete })
            r.tapTarget().settleOn(miuiWlanPage(on = true))
            assertTrue("$lang: completes when WLAN is on: ${r.verdicts}", r.effects.any { it is Effect.Complete })
        }
    }

    @Test
    fun `wifi goal does not complete on Settings home when WLAN is Off`() {
        for (lang in listOf("en", "ta", "hi")) {
            // The service launched Settings itself and started on step 2 "Tap WLAN" (index 1).
            val r = ReplayRunner(Recipes.load(Recipes.WIFI, lang), startIndex = 1)
            r.settleOn(miuiSettingsHome())
            r.advance(1_000)
            assertFalse("$lang: completed on Settings home: ${r.verdicts}", r.effects.any { it is Effect.Complete })
        }
    }
}
