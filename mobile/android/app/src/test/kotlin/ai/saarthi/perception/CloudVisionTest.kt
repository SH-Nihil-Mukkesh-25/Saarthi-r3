package ai.saarthi.perception

import ai.saarthi.net.model.TargetSpecDto
import ai.saarthi.perception.PerceptionFixtures.el
import ai.saarthi.perception.PerceptionFixtures.obs
import ai.saarthi.perception.SyntheticFrames.box
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** SYNTHETIC fixtures; MockOcrEngine stands in for a real engine; no network. */
class CloudVisionTest {
    private val o = obs(w = 540, h = 1200)
    private val now = 1_500L

    /** Clean screen: wide button (with a text-like striped label) and a bottom icon. Nothing else. */
    private fun canvas() = SyntheticFrames.Canvas(540, 1200)
        .rect(120, 700, 420, 760, SyntheticFrames.GREY)
        .rect(150, 720, 160, 740).rect(170, 720, 180, 740).rect(190, 720, 200, 740) // "text" strokes
        .rect(420, 1100, 480, 1160)

    private val textLine = OcrLine("Book ride", box(140, 712, 210, 748), 0.95f)

    private fun fused(observation: ObservationId = o): EvidenceFuser.Fused = EvidenceFuser.fuse(
        observation,
        emptyList(),
        emptyList(),
        listOf(
            VisualRegion(box(120, 700, 420, 760), VisualRegion.Kind.BUTTON, 0.35f),
            VisualRegion(box(420, 1100, 480, 1160), VisualRegion.Kind.ICON, 0.45f),
        ),
    )

    private fun okOcr(obsId: ObservationId = o) = OcrResult.Success(listOf(textLine), "mock-ocr", obsId)

    private fun inputs(
        consent: Boolean = true,
        server: Boolean = true,
        sdk: Int = 34,
        sensitive: Boolean = false,
        secure: Boolean = false,
        online: Boolean = true,
        used: Int = 0,
    ) = CloudVisionGate.Inputs(consent, if (consent) "2026-12-09" else null, server, sdk, sensitive, secure, online, used)

    // ---- redactor -------------------------------------------------------------------------------

    @Test
    fun redactorFailsClosedWithoutAVerifiedOcrResult() {
        val f = canvas().frame(o)
        val c = fused().candidates
        fun reason(r: ScreenshotRedactor.Result) = (r as ScreenshotRedactor.Result.Blocked).reason
        assertEquals(ScreenshotRedactor.BlockReason.NO_OCR_ENGINE, reason(ScreenshotRedactor.redact(f, null, okOcr(), c)))
        assertEquals(
            ScreenshotRedactor.BlockReason.OCR_ENGINE_NOT_VERIFIED,
            reason(ScreenshotRedactor.redact(f, MockOcrEngine(listOf(textLine)), okOcr(), c)),
        )
        val verified = MockOcrEngine(listOf(textLine), verified = true)
        assertEquals(
            ScreenshotRedactor.BlockReason.OCR_FAILED,
            reason(ScreenshotRedactor.redact(f, verified, OcrResult.Failure(OcrFailure.INFERENCE_FAILED, "mock-ocr"), c)),
        )
        assertEquals(ScreenshotRedactor.BlockReason.OCR_FAILED, reason(ScreenshotRedactor.redact(f, verified, null, c)))
        assertEquals(ScreenshotRedactor.BlockReason.NO_CANDIDATES, reason(ScreenshotRedactor.redact(f, verified, okOcr(), emptyList())))
        val dirty = canvas().frame(o.copy(overlayInFrame = true))
        assertEquals(ScreenshotRedactor.BlockReason.OVERLAY_IN_FRAME, reason(ScreenshotRedactor.redact(dirty, verified, okOcr(), c)))
        assertEquals(
            ScreenshotRedactor.BlockReason.INVALID_FRAME,
            reason(ScreenshotRedactor.redact(PixelFrame(5, 5, IntArray(2), o), verified, okOcr(), c)),
        )
    }

    @Test
    fun textMissedByOcrBlocksTheUpload() {
        // Same screen, but OCR found nothing: the striped label inside the button is uncovered text.
        val r = ScreenshotRedactor.redact(canvas().frame(o), MockOcrEngine(verified = true), OcrResult.Success(emptyList(), "mock-ocr", o), fused().candidates)
        assertEquals(ScreenshotRedactor.BlockReason.TEXT_NOT_COVERED, (r as ScreenshotRedactor.Result.Blocked).reason)
    }

    @Test
    fun allOcrTextIsPixelatedEvenInsideClickableControlsAndCropIsCapped() {
        val r = ScreenshotRedactor.redact(canvas().frame(o), MockOcrEngine(listOf(textLine), verified = true), okOcr(), fused().candidates)
        r as ScreenshotRedactor.Result.Redacted
        assertTrue(maxOf(r.width, r.height) <= ScreenshotRedactor.DEFAULT_MAX_LONG_EDGE)
        assertEquals(1, r.attestation.ocrLinesRedacted)
        assertEquals(0f, r.attestation.uncoveredTextRatio)
        assertTrue(r.attestation.verified)
        // Marks: one per candidate, numbered top-to-bottom.
        assertEquals(listOf(1, 2), r.marks.map { it.number })
        assertTrue(r.marks[0].boxInCrop.top < r.marks[1].boxInCrop.top)

        // The crop starts at (120-32, 700-32) = (88, 668); no downscale needed (crop 424×524).
        val x0 = 88
        val y0 = 668
        val strokes = (150 until 200).map { x -> r.argb[(730 - y0) * r.width + (x - x0)] }
        // Original label alternated dark strokes and grey gaps every 10 px; after 12-px block averaging
        // no block contains the original dark value next to grey anymore.
        assertFalse("dark stroke pixels must not survive", strokes.contains(SyntheticFrames.DARK))
    }

    @Test
    fun largeCropsAreDownscaledToTheLongEdgeCap() {
        val big = obs(w = 1080, h = 2400)
        val c = SyntheticFrames.Canvas(1080, 2400).rect(100, 100, 160, 160).rect(900, 2200, 960, 2260)
        val f = EvidenceFuser.fuse(
            big, emptyList(), emptyList(),
            listOf(VisualRegion(box(100, 100, 160, 160), VisualRegion.Kind.ICON, 0.45f), VisualRegion(box(900, 2200, 960, 2260), VisualRegion.Kind.ICON, 0.45f)),
        )
        val r = ScreenshotRedactor.redact(c.frame(big), MockOcrEngine(verified = true), OcrResult.Success(emptyList(), "mock-ocr", big), f.candidates)
        r as ScreenshotRedactor.Result.Redacted
        assertEquals(768, maxOf(r.width, r.height))
    }

    // ---- gate ---------------------------------------------------------------------------------

    @Test
    fun gateDeniesEachMissingCondition() {
        fun deny(i: CloudVisionGate.Inputs) = (CloudVisionGate.preCheck(i) as CloudVisionGate.Decision.Denied).reason
        assertEquals(CloudVisionGate.DenyReason.CONSENT_OFF, deny(inputs(consent = false)))
        assertEquals(CloudVisionGate.DenyReason.CLOUD_DISABLED, deny(inputs(server = false)))
        assertEquals(CloudVisionGate.DenyReason.API_TOO_OLD, deny(inputs(sdk = 29)))
        assertEquals(CloudVisionGate.DenyReason.SECURE_WINDOW, deny(inputs(secure = true)))
        assertEquals(CloudVisionGate.DenyReason.SENSITIVE_SCREEN, deny(inputs(sensitive = true)))
        assertEquals(CloudVisionGate.DenyReason.OFFLINE, deny(inputs(online = false)))
        assertEquals(CloudVisionGate.DenyReason.TASK_BUDGET, deny(inputs(used = 3)))
        assertEquals(CloudVisionGate.Decision.Allowed, CloudVisionGate.preCheck(inputs()))

        val blocked = ScreenshotRedactor.Result.Blocked(ScreenshotRedactor.BlockReason.OCR_ENGINE_NOT_VERIFIED)
        assertEquals(CloudVisionGate.Decision.Denied(CloudVisionGate.DenyReason.REDACTION_BLOCKED), CloudVisionGate.finalCheck(inputs(), blocked) { true })
        val ok = ScreenshotRedactor.redact(canvas().frame(o), MockOcrEngine(listOf(textLine), verified = true), okOcr(), fused().candidates)
        assertEquals(CloudVisionGate.Decision.Denied(CloudVisionGate.DenyReason.CONSENT_REVOKED), CloudVisionGate.finalCheck(inputs(), ok) { false })
        assertEquals(CloudVisionGate.Decision.Allowed, CloudVisionGate.finalCheck(inputs(), ok) { true })
        assertFalse("Circle has no redaction result yet", CloudVisionGate.circleImageAllowed(inputs(), null))
    }

    // ---- selector -----------------------------------------------------------------------------

    private class FakeTransport(private val reply: (VisionSelectPayload) -> VisionSelectReply?) : VisionSelectTransport {
        var calls = 0
        var last: VisionSelectPayload? = null
        override fun select(payload: VisionSelectPayload): VisionSelectReply? {
            calls++
            last = payload
            return reply(payload)
        }
    }

    private fun selector(
        transport: VisionSelectTransport,
        engine: OcrEngine? = MockOcrEngine(listOf(textLine), verified = true),
        gate: CloudVisionGate.Inputs = inputs(),
        consentNow: Boolean = true,
        outcomes: MutableList<String> = mutableListOf(),
    ) = CloudVisionSelector(
        fused = fused(), frame = canvas().frame(o), ocrEngine = engine, ocrResult = okOcr(), protectedBoxesPx = emptyList(),
        gateInputs = { gate }, consentStillGranted = { consentNow }, transport = transport, taskKey = "t1", language = "ta",
        onOutcome = { outcomes += it },
    )

    private val notFound = PerceptionResolution(PerceptionResolution.Status.NOT_FOUND, null, level = PerceptionResolution.Level.LOCAL_VISUAL)
    private val spec = TargetSpecDto(labels = listOf("Settings"))

    @Test
    fun cloudPicksOnlyASubmittedCandidateAndGeometryStaysDeviceOwned() {
        val t = FakeTransport { p -> VisionSelectReply("selected", p.candidates.last().id, 0.8f, "selected") }
        val r = selector(t).select(spec, notFound, o)!!
        assertEquals(1, t.calls)
        assertEquals(PerceptionResolution.Level.CLOUD_VISION, r.level)
        val target = r.target!!
        val original = fused().candidates.single { it.id == target.id }
        assertEquals(original.boundsPx, target.boundsPx)
        assertTrue(EvidenceSource.CLOUD_VISION in target.sources)
        assertEquals(0.8f, target.modelSelectionConfidence)
        assertTrue(CandidateValidator.validate(target, o, now) is CandidateValidator.Result.Validated)
        assertTrue(CandidateValidator.validate(target, o.copy(scrollKey = "x"), now) is CandidateValidator.Result.Rejected)
        // OCR text never travels as a label; visual candidates have no label.
        assertTrue(t.last!!.candidates.all { it.label == null })
    }

    @Test
    fun unknownIdsAbstentionsAndTransportFailuresDefer() {
        val replies = listOf<(VisionSelectPayload) -> VisionSelectReply?>(
            { VisionSelectReply("selected", "made-up", 0.9f, "selected") },
            { VisionSelectReply("abstain", null, null, "model_abstained") },
            { VisionSelectReply("refused", null, null, "budget_exhausted_install") },
            { null },
            { throw IllegalStateException("socket") },
        )
        for (reply in replies) {
            assertNull(selector(FakeTransport(reply)).select(spec, notFound, o))
        }
    }

    @Test
    fun nothingIsSentWhenConsentOffRedactionBlockedOrConsentRevoked() {
        val out = mutableListOf<String>()
        val t = FakeTransport { error("must not be called") }
        assertNull(selector(t, gate = inputs(consent = false), outcomes = out).select(spec, notFound, o))
        assertNull(selector(t, engine = MockOcrEngine(listOf(textLine)), outcomes = out).select(spec, notFound, o)) // production default: unverified
        assertNull(selector(t, consentNow = false, outcomes = out).select(spec, notFound, o))
        assertEquals(0, t.calls)
        assertEquals(listOf("gate_consent_off", "redaction_ocr_engine_not_verified", "gate_consent_revoked"), out)
    }

    // ---- protocol -----------------------------------------------------------------------------

    @Test
    fun requestJsonMatchesBackendSchemaAndCarriesNoGeometry() {
        val t = FakeTransport { null }
        selector(t).select(spec, notFound, o)
        val json = VisionSelectProtocol.requestJson(t.last!!, "AAAA")
        assertEquals(
            setOf(
                "observation_id", "task_key", "goal", "language", "candidates", "image_jpeg_base64",
                "image_width", "image_height", "redaction", "sensitive_screen", "secure_window",
            ),
            json.keys().asSequence().toSet(),
        )
        val cand = json.getJSONArray("candidates").getJSONObject(0)
        assertEquals(setOf("id", "mark", "kind", "label"), cand.keys().asSequence().toSet())
        assertEquals(
            setOf("engine_id", "verified", "ocr_lines_redacted", "uncovered_text_ratio", "redactor_version"),
            json.getJSONObject("redaction").keys().asSequence().toSet(),
        )
        assertEquals("ta", json.getString("language"))
    }

    @Test
    fun replyParsingIsStrict() {
        assertNull(VisionSelectProtocol.parseReply(JSONObject("{\"status\":\"maybe\"}")))
        val r = VisionSelectProtocol.parseReply(JSONObject("{\"status\":\"selected\",\"candidate_id\":\"c1-v0\",\"selection_confidence\":3,\"reason\":\"selected\"}"))!!
        assertEquals(1f, r.confidence)
        assertEquals("c1-v0", VisionSelectProtocol.acceptedCandidate(r, setOf("c1-v0")))
        assertNull(VisionSelectProtocol.acceptedCandidate(r, setOf("other")))
        assertNull(VisionSelectProtocol.acceptedCandidate(r.copy(status = "abstain"), setOf("c1-v0")))
    }

    @Test
    fun accessibilityLabelsTravelOnlyAfterRedactor() {
        val a11y = AccessibilityCandidates.fromElement(el("e0", text = "[phone]", bounds = listOf(0.2f, 0.6f, 0.8f, 0.63f)), o)
        val f = EvidenceFuser.fuse(o, listOf(a11y), emptyList(), emptyList())
        val t = FakeTransport { null }
        CloudVisionSelector(
            f, SyntheticFrames.Canvas(540, 1200).frame(o), MockOcrEngine(verified = true), OcrResult.Success(emptyList(), "mock-ocr", o),
            emptyList(), { inputs() }, { true }, t, "t1", "en",
        ).select(spec, notFound, o)
        assertEquals("[phone]", t.last!!.candidates.single().label)
        assertEquals("accessibility", t.last!!.candidates.single().kind)
    }
}
