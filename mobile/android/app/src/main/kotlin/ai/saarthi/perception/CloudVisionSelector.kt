package ai.saarthi.perception

import ai.saarthi.net.model.TargetSpecDto
import ai.saarthi.overlay.CardPlacement
import org.json.JSONArray
import org.json.JSONObject

/**
 * Visual intelligence Phase 3 — Level 3 of perception: ask a cloud vision model to choose among
 * candidates the phone already found. Implements [PerceptionCoordinator.CloudSelectionStage].
 *
 * The model can only name one submitted candidate id. The returned candidate keeps its device
 * geometry ([PerceptionCandidate.withCloudSelection]) and must still pass [CandidateValidator] against a
 * fresh observation before anything is highlighted (Phase 4). Every failure returns null (defer / abstain).
 * Blocking (network): call from a worker thread.
 */
class CloudVisionSelector(
    private val fused: EvidenceFuser.Fused,
    private val frame: PixelFrame?,
    private val ocrEngine: OcrEngine?,
    private val ocrResult: OcrResult?,
    private val protectedBoxesPx: List<CardPlacement.RectF>,
    private val gateInputs: () -> CloudVisionGate.Inputs,
    private val consentStillGranted: () -> Boolean,
    private val transport: VisionSelectTransport,
    private val taskKey: String,
    private val language: String,
    private val maxCandidates: Int = 20,
    private val onOutcome: (String) -> Unit = {},
) : PerceptionCoordinator.CloudSelectionStage {

    override fun select(spec: TargetSpecDto, local: PerceptionResolution, observation: ObservationId): PerceptionResolution? {
        val goal = (spec.labels + spec.textAny + spec.descAny).firstOrNull { it.isNotBlank() }?.trim()?.take(200)
            ?: return outcome("no_goal_text")
        val pool = candidatesToSubmit(local)
        if (pool.isEmpty()) return outcome("no_candidates")

        val inputs = gateInputs()
        val pre = CloudVisionGate.preCheck(inputs)
        if (pre is CloudVisionGate.Decision.Denied) return outcome("gate_${pre.reason.name.lowercase()}")
        val f = frame ?: return outcome("no_frame")

        val redaction = ScreenshotRedactor.redact(f, ocrEngine, ocrResult, pool, protectedBoxesPx)
        val final = CloudVisionGate.finalCheck(inputs, redaction, consentStillGranted)
        if (final is CloudVisionGate.Decision.Denied) {
            val why = if (redaction is ScreenshotRedactor.Result.Blocked) "redaction_${redaction.reason.name.lowercase()}" else "gate_${final.reason.name.lowercase()}"
            return outcome(why)
        }
        redaction as ScreenshotRedactor.Result.Redacted

        val byId = pool.associateBy { it.id }
        val payload = VisionSelectPayload(
            observationId = observationKey(observation),
            taskKey = taskKey,
            goal = goal,
            language = language,
            candidates = redaction.marks.map { m ->
                val c = byId.getValue(m.candidateId)
                VisionSelectPayload.Candidate(m.candidateId, m.number, kindOf(c), labelFor(c))
            },
            crop = redaction,
        )
        val reply = try {
            transport.select(payload)
        } catch (e: Exception) {
            null
        } ?: return outcome("transport_failed")

        val picked = VisionSelectProtocol.acceptedCandidate(reply, byId.keys) ?: return outcome("cloud_${reply.reason}")
        onOutcome("cloud_selected")
        return PerceptionResolution(
            status = PerceptionResolution.Status.RESOLVED,
            target = byId.getValue(picked).withCloudSelection(reply.confidence ?: 0f),
            level = PerceptionResolution.Level.CLOUD_VISION,
            reason = "cloud_selected",
        )
    }

    private fun outcome(reason: String): PerceptionResolution? {
        onOutcome(reason)
        return null
    }

    private fun candidatesToSubmit(local: PerceptionResolution): List<PerceptionCandidate> {
        val src = if (local.status == PerceptionResolution.Status.AMBIGUOUS && local.alternatives.isNotEmpty()) {
            local.alternatives.map { alt -> fused.candidates.firstOrNull { it.id == alt.id } ?: alt }
        } else {
            fused.candidates.filter {
                it.interactivity == Interactivity.VISUAL_CONTROL ||
                    it.interactivity == Interactivity.A11Y_CLICKABLE ||
                    it.interactivity == Interactivity.A11Y_ANCESTOR
            }
        }
        return src.filter { it.visible && it.isHighlightable && BoxMath.isValid(it.boundsPx) && it.observation == fused.observation }
            .sortedByDescending { it.localConfidence }
            .take(maxCandidates)
    }

    private fun kindOf(c: PerceptionCandidate): String = when {
        EvidenceSource.ACCESSIBILITY in c.sources -> "accessibility"
        EvidenceSource.LOCAL_VISION in c.sources || EvidenceSource.LOCAL_LEARNED_DETECTOR in c.sources -> "visual"
        else -> "ocr"
    }

    /** Only accessibility labels travel as text: they already went through Redactor. OCR text never does. */
    private fun labelFor(c: PerceptionCandidate): String? =
        if (EvidenceSource.ACCESSIBILITY in c.sources) {
            c.provenance.firstOrNull { it.source == EvidenceSource.ACCESSIBILITY }?.text?.take(80)
        } else {
            null
        }

    companion object {
        fun observationKey(o: ObservationId): String = "${o.frameSeq}-${o.screenSignature.take(24)}".take(128)
    }
}

/** What the phone sends to POST /v1/sessions/{id}/vision/select (image encoded by the transport). */
data class VisionSelectPayload(
    val observationId: String,
    val taskKey: String,
    val goal: String,
    val language: String,
    val candidates: List<Candidate>,
    val crop: ScreenshotRedactor.Result.Redacted,
    val sensitiveScreen: Boolean = false,
    val secureWindow: Boolean = false,
) {
    data class Candidate(val id: String, val mark: Int, val kind: String, val label: String?)
}

data class VisionSelectReply(val status: String, val candidateId: String?, val confidence: Float?, val reason: String)

fun interface VisionSelectTransport {
    /** Blocking. Null on any transport failure. */
    fun select(payload: VisionSelectPayload): VisionSelectReply?
}

/** JSON shapes shared with backend `app/vision/schemas.py`. Pure (org.json), unit-tested. */
object VisionSelectProtocol {
    private val ID = Regex("^[A-Za-z0-9_\\-]{1,64}$")

    fun requestJson(p: VisionSelectPayload, jpegBase64: String): JSONObject = JSONObject().apply {
        put("observation_id", p.observationId)
        put("task_key", p.taskKey)
        put("goal", p.goal)
        put("language", if (p.language in setOf("en", "ta", "hi")) p.language else "en")
        put("candidates", JSONArray().apply {
            p.candidates.forEach { c ->
                put(JSONObject().apply {
                    put("id", c.id)
                    put("mark", c.mark)
                    put("kind", c.kind)
                    put("label", c.label ?: JSONObject.NULL)
                })
            }
        })
        put("image_jpeg_base64", jpegBase64)
        put("image_width", p.crop.width)
        put("image_height", p.crop.height)
        put("redaction", JSONObject().apply {
            put("engine_id", p.crop.attestation.engineId)
            put("verified", p.crop.attestation.verified)
            put("ocr_lines_redacted", p.crop.attestation.ocrLinesRedacted)
            put("uncovered_text_ratio", p.crop.attestation.uncoveredTextRatio.toDouble())
            put("redactor_version", p.crop.attestation.redactorVersion)
        })
        put("sensitive_screen", p.sensitiveScreen)
        put("secure_window", p.secureWindow)
    }

    fun parseReply(body: JSONObject): VisionSelectReply? {
        val status = body.optString("status", "")
        if (status !in setOf("selected", "abstain", "refused")) return null
        val cid = if (body.isNull("candidate_id")) null else body.optString("candidate_id", "").ifBlank { null }
        val conf = if (body.isNull("selection_confidence") || !body.has("selection_confidence")) null else body.optDouble("selection_confidence").toFloat()
        return VisionSelectReply(status, cid, conf?.takeIf { !it.isNaN() }?.coerceIn(0f, 1f), body.optString("reason", "unknown"))
    }

    /** The selected id only if the server said "selected" and the id is one we submitted. */
    fun acceptedCandidate(reply: VisionSelectReply, submitted: Set<String>): String? {
        if (reply.status != "selected") return null
        val id = reply.candidateId ?: return null
        return id.takeIf { it in submitted && ID.matches(it) }
    }
}
