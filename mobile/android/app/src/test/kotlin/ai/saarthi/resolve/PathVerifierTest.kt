package ai.saarthi.resolve

import ai.saarthi.net.model.NodeMatcherDto
import ai.saarthi.net.model.ScreenSpecDto
import ai.saarthi.net.model.WindowKind
import ai.saarthi.replay.Fx
import ai.saarthi.resolve.ClickAttributor.Attribution
import ai.saarthi.resolve.GuidanceStepNavigator.StepSpec
import ai.saarthi.resolve.PathVerifier.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class PathVerifierTest {

    private val pkg = "com.whatsapp"
    private fun step(id: String, label: String, title: String, kind: WindowKind = WindowKind.APPLICATION, post: PostSpec? = null) =
        StepSpec(stepId = id, caption = id, speechText = id, labels = listOf(label),
            pre = ScreenSpecDto(pkg, windowKind = kind, titleAny = listOf(title), mustHave = listOf(NodeMatcherDto(textAny = listOf(label)))),
            post = post)

    private val steps = listOf(
        step("a", "Settings", "WhatsApp"),
        step("b", "Chats", "Settings"),
        step("c", "Font size", "Chats", post = PostSpec.Legacy(PostconditionEvaluator.Postcondition.AnyOfLabels(listOf("Small")))),
    )

    private fun screen(title: String, label: String) = Fx.screen(pkg, Fx.title(title), Fx.row("r", label))
    private fun verify(i: Int, snap: ai.saarthi.screen.ScreenSnapshot, click: Attribution = Attribution.None, goal: PostSpec? = null) =
        PathVerifier.verify(PathVerifier.Input(steps, i, snap, click, goal, setOf(pkg))).verdict

    @Test fun `still here`() = assertEquals(Verdict.StillHere(Attribution.None), verify(1, screen("Settings", "Chats")))
    @Test fun `skip ahead`() = assertEquals(Verdict.SkipAhead(2), verify(0, screen("Chats", "Font size")))
    @Test fun `reanchor`() = assertEquals(Verdict.Reanchor(0), verify(2, screen("WhatsApp", "Settings")))
    @Test fun `off app`() = assertEquals(Verdict.OffApp("com.android.chrome"), verify(1, Fx.screen("com.android.chrome", Fx.row("x", "x"))))
    @Test fun `unknown`() = assertEquals(Verdict.UnknownScreen, verify(1, screen("Battery", "Usage")))
    @Test fun `ambiguous holds`() = assertEquals(Verdict.Hold, verify(1, Fx.screen(pkg, Fx.title("Settings"), Fx.row("r", "Other"))))

    @Test
    fun `advance needs a tap on the target and a true postcondition`() {
        val after = Fx.screen(pkg, Fx.title("Font size"), Fx.row("s", "Small"))
        assertEquals(Verdict.Completed, verify(2, after, Attribution.TapTarget))
        assertEquals("no tap: postcondition alone is not proof", Verdict.Hold, verify(2, after, Attribution.None))
    }

    @Test
    fun `last step done but goal not matched reports LastStepDone, not an endless Hold`() {
        // Phone log 2026-12-11: final step tapped, its post held, goal check never matched ->
        // VERIFYING->HOLD reason=ambiguous on every tap and the guide never ended.
        val after = Fx.screen(pkg, Fx.title("Font size"), Fx.row("s", "Small"))
        val goal = PostSpec.Legacy(PostconditionEvaluator.Postcondition.AnyOfLabels(listOf("Huge")))
        assertEquals(Verdict.LastStepDone, verify(2, after, Attribution.TapTarget, goal))
        val goalMet = PostSpec.Legacy(PostconditionEvaluator.Postcondition.AnyOfLabels(listOf("Small")))
        assertEquals(Verdict.Completed, verify(2, after, Attribution.TapTarget, goalMet))
    }

    @Test
    fun `controller finishes the guide after the goal grace when the last step is done`() {
        val goal = PostSpec.Legacy(PostconditionEvaluator.Postcondition.AnyOfLabels(listOf("Huge")))
        val ctrl = ai.saarthi.session.GuidanceSessionController(steps, goalPost = goal, planPackage = pkg)
        ctrl.start(2, nowMs = 0L)
        val after = Fx.screen(pkg, Fx.title("Font size"), Fx.row("s", "Small"))
        fun tap(at: Long) = ClickAttributor.ClickRecord(Attribution.TapTarget, at, 1L)
        val first = ctrl.onSettled(after, tap(1_000L), nowMs = 1_000L)
        assertEquals(Verdict.LastStepDone, first.verdict)
        assertEquals(1_000L + GuidanceConfig.GOAL_GRACE_MS, first.recheckAtMs)
        val later = ctrl.onSettled(after, tap(1_000L + GuidanceConfig.GOAL_GRACE_MS), nowMs = 1_000L + GuidanceConfig.GOAL_GRACE_MS)
        assertEquals(Verdict.Completed, later.verdict)
        org.junit.Assert.assertTrue(later.effects.contains(ai.saarthi.session.GuidanceSessionController.Effect.Complete))
    }

    @Test
    fun `plain last step completes when its control is tapped on the same screen`() {
        // Real-user test 2026-12-11: "Turn on Bluetooth" ended on "Tap Bluetooth 2/2" forever,
        // because the toggle switches in place and the screen never changes.
        val settingsPkg = "com.android.settings"
        val plain = listOf(
            StepSpec(stepId = "h1", caption = "Tap Connections", speechText = "h1", labels = listOf("Connections")),
            StepSpec(stepId = "h2", caption = "Tap Bluetooth", speechText = "h2", labels = listOf("Bluetooth")),
        )
        val connections = Fx.screen(settingsPkg, Fx.title("Connections"), Fx.row("w", "Wi-Fi"), Fx.row("b", "Bluetooth"))
        fun at(click: Attribution) =
            PathVerifier.verify(PathVerifier.Input(plain, 1, connections, click, null, setOf(settingsPkg))).verdict
        assertEquals(Verdict.Completed, at(Attribution.TapTarget))
        assertEquals("no tap yet: keep guiding", Verdict.StillHere(Attribution.None), at(Attribution.None))
    }

    @Test
    fun `map plan last step with package post completes on target tap`() {
        val pkgPost = PostSpec.Legacy(PostconditionEvaluator.Postcondition.PackageOnly(pkg))
        val mapSteps = listOf(
            StepSpec(stepId = "o", caption = "Open", speechText = "Open", labels = listOf("WhatsApp"), post = pkgPost),
            StepSpec(stepId = "t", caption = "Tap Calls", speechText = "t", labels = listOf("Calls"),
                post = PostSpec.Legacy(PostconditionEvaluator.Postcondition.AnyOfLabels(listOf("Call"), pkg))),
            StepSpec(stepId = "c", caption = "Tap Call", speechText = "c", labels = listOf("Call"), post = pkgPost),
        )
        val picker = Fx.screen(pkg, Fx.title("Select contact"), Fx.row("r", "New group"))
        val v = PathVerifier.verify(PathVerifier.Input(mapSteps, 2, picker, Attribution.TapTarget, null, setOf(pkg))).verdict
        assertEquals(Verdict.Completed, v)

        // The new screen contains a look-alike word ("New call link"): still a new screen -> done.
        val callsTab = Fx.screen(pkg, Fx.title("Calls"), Fx.row("c", "Call"), Fx.row("k", "Keypad"))
        val lookAlike = Fx.screen(pkg, Fx.title("New call"), Fx.row("l", "New call link"), Fx.row("n", "New contact"))
        val v2 = PathVerifier.verify(
            PathVerifier.Input(mapSteps, 2, lookAlike, Attribution.TapTarget, null, setOf(pkg),
                prevScreenFingerprint = callsTab.interactiveFingerprint(), prevPackage = pkg),
        ).verdict
        assertEquals(Verdict.Completed, v2)
    }

    @Test
    fun `look-alike of a visited step does not pull the guide back`() {
        fun btn(id: String, text: String, y: Float) =
            Fx.node(id, text = text, clickable = true, b = listOf(0f, y, 1f, y + 0.06f), rid = "com.whatsapp:id/$id")
        val visitedSettings = Fx.screen(pkg, Fx.title("Settings"), Fx.row("c", "Chats"),
            btn("account", "Account", 0.4f), btn("privacy", "Privacy", 0.5f), btn("storage", "Storage", 0.6f))
        // Matches step b's pre (title Settings + Chats), but its controls are a different screen.
        val lookAlike = Fx.screen(pkg, Fx.title("Settings"), Fx.row("c", "Chats"),
            btn("font", "Font size", 0.4f), btn("theme", "Theme", 0.5f), btn("wall", "Wallpaper", 0.6f))
        val memory = mapOf(1 to visitedSettings.interactiveFingerprint(), 2 to lookAlike.interactiveFingerprint())
        val v = PathVerifier.verify(PathVerifier.Input(steps, 2, lookAlike, allowedPackages = setOf(pkg), stepScreens = memory)).verdict
        assertEquals(Verdict.StillHere(Attribution.None), v)

        // Real Back press: the screen equals the remembered one -> re-anchor.
        val back = PathVerifier.verify(PathVerifier.Input(steps, 2, visitedSettings, allowedPackages = setOf(pkg), stepScreens = memory)).verdict
        assertEquals(Verdict.Reanchor(1), back)
    }

    @Test
    fun `goal post completes from any position`() {
        val goal = PostSpec.Legacy(PostconditionEvaluator.Postcondition.AnyOfLabels(listOf("Large"), pkg))
        assertEquals(Verdict.Completed, verify(0, Fx.screen(pkg, Fx.row("l", "Large")), goal = goal))
    }

    @Test
    fun `unexpected dialog vs dialog that is part of the path`() {
        val rate = Fx.screen(pkg, Fx.row("n", "Not now").copy(windowKind = WindowKind.DIALOG), top = WindowKind.DIALOG)
        assertEquals(Verdict.UnexpectedDialog, verify(1, rate))
        val legacy = steps.map { it.copy(pre = ScreenSpecDto(pkg)) }
        val popup = Fx.screen(pkg, Fx.row("s", "Chats").copy(windowKind = WindowKind.POPUP_MENU), top = WindowKind.POPUP_MENU)
        val v = PathVerifier.verify(PathVerifier.Input(legacy, 1, popup, allowedPackages = setOf(pkg))).verdict
        assertEquals("legacy step whose target is in the popup is on the path", Verdict.StillHere(Attribution.None), v)
    }
}
