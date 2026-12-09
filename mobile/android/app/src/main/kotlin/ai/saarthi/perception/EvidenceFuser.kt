package ai.saarthi.perception

import ai.saarthi.overlay.CardPlacement

/**
 * Visual intelligence Phase 2A — merges accessibility, OCR and visual-region evidence into one
 * candidate list for one observation, keeping every piece of provenance.
 *
 * Rules (geometry always device-owned):
 * 1. Accessibility candidates are the base.
 * 2. An OCR line attaches to an accessibility candidate when IoU ≥ [PerceptionThresholds.ocrAttachIou]
 *    or the line's centre lies inside it (innermost wins) → LOCAL_OCR evidence. Otherwise, the same
 *    rule against a free visual region labels that region. Otherwise it becomes a TEXT_ONLY
 *    candidate that is never highlightable ([PerceptionCandidate.isHighlightable]): it is kept only
 *    so [ConfidenceEvaluator] can abstain when the target text is visible but on no candidate.
 * 3. A visual region overlapping an accessibility candidate: IoU ≥ [ATTACH_IOU] → attached as
 *    LOCAL_VISION evidence; IoU in (DROP_IOU, ATTACH_IOU) → dropped (unclear which control it is);
 *    IoU ≤ [DROP_IOU] → node-less visual candidate (UFO2-style dedup against the structured source).
 * 4. Visual regions are de-duplicated among themselves (keep the higher score at IoU > [NMS_IOU]).
 * 5. Invalid or off-screen boxes are discarded and counted.
 * Thresholds come from [PerceptionThresholds] (defaults equal the earlier constants).
 * Provenance per source (accessibility, heuristic visual, OCR, learned detector) is preserved.
 */
object EvidenceFuser {
    val ATTACH_IOU: Float get() = PerceptionThresholds.DEFAULT.visualAttachIou
    val DROP_IOU: Float get() = PerceptionThresholds.DEFAULT.visualDropIou
    val NMS_IOU: Float get() = PerceptionThresholds.DEFAULT.nmsIou

    data class Stats(
        val ocrAttachedToA11y: Int = 0,
        val ocrLabelledVisual: Int = 0,
        val ocrOnly: Int = 0,
        val visualAttachedToA11y: Int = 0,
        val visualDroppedOverlap: Int = 0,
        val visualDroppedDuplicate: Int = 0,
        val visualOnly: Int = 0,
        val invalidBoxes: Int = 0,
    )

    data class Fused(val observation: ObservationId, val candidates: List<PerceptionCandidate>, val stats: Stats)

    fun fuse(
        observation: ObservationId,
        a11y: List<PerceptionCandidate>,
        ocr: List<OcrLine>,
        visual: List<VisualRegion>,
        thresholds: PerceptionThresholds = PerceptionThresholds.DEFAULT,
    ): Fused {
        val w = observation.displayWidthPx
        val h = observation.displayHeightPx
        var invalid = 0

        val base = a11y.filter { it.observation == observation }.toMutableList()

        // Clean inputs (drop any OCR line belonging to a stale/different observation).
        val lines = ocr.mapNotNull { line ->
            if (line.observationId != null && line.observationId != observation) {
                invalid++
                return@mapNotNull null
            }
            BoxMath.clipToScreen(line.boxPx, w, h)?.let { line.copy(boxPx = it) } ?: run { invalid++; null }
        }
        val regionsIn = visual.mapNotNull { r ->
            BoxMath.clipToScreen(r.boxPx, w, h)?.let { r.copy(boxPx = it) } ?: run { invalid++; null }
        }

        // 4. NMS among visual regions.
        val regions = ArrayList<VisualRegion>()
        var dupes = 0
        for (r in regionsIn.sortedByDescending { it.score }) {
            if (regions.any { BoxMath.iou(it.boxPx, r.boxPx) > thresholds.nmsIou }) dupes++ else regions += r
        }

        // 3. Visual vs accessibility.
        var vAttached = 0
        var vDropped = 0
        val freeRegions = ArrayList<VisualRegion>()
        for (r in regions) {
            val (idx, best) = bestOverlap(base, r.boxPx)
            when {
                idx >= 0 && best >= thresholds.visualAttachIou -> {
                    base[idx] = base[idx].withEvidence(Evidence(r.source, r.score, boxPx = r.boxPx))
                    vAttached++
                }
                idx >= 0 && best > thresholds.visualDropIou -> vDropped++
                else -> freeRegions += r
            }
        }

        // 2. OCR lines.
        var oA11y = 0
        var oVisual = 0
        val regionText = HashMap<Int, MutableList<OcrLine>>()
        val ocrOnly = ArrayList<OcrLine>()
        for (line in lines) {
            val host = base.indices
                .filter { base[it].boundsPx != null && ocrAttaches(line.boxPx, base[it].boundsPx!!, thresholds) }
                .minByOrNull { BoxMath.area(base[it].boundsPx!!) } // innermost
            if (host != null) {
                base[host] = base[host].withOcr(line, observation)
                oA11y++
                continue
            }
            val region = freeRegions.indices
                .filter { ocrAttaches(line.boxPx, freeRegions[it].boxPx, thresholds) }
                .minByOrNull { BoxMath.area(freeRegions[it].boxPx) }
            if (region != null) {
                regionText.getOrPut(region) { mutableListOf() } += line
                oVisual++
            } else {
                ocrOnly += line
            }
        }

        val out = ArrayList<PerceptionCandidate>(base)
        freeRegions.forEachIndexed { i, r ->
            val text = regionText[i]?.sortedBy { it.boxPx.left }
            val label = text?.joinToString(" ") { it.text.trim() }?.takeIf { it.isNotBlank() }
            val prov = buildList {
                add(Evidence(r.source, r.score, boxPx = r.boxPx))
                text?.forEach {
                    add(
                        Evidence(
                            EvidenceSource.LOCAL_OCR,
                            it.confidence.coerceIn(0f, 1f),
                            text = it.text,
                            boxPx = it.boxPx,
                            observation = it.observationId ?: observation,
                        ),
                    )
                }
            }
            out += PerceptionCandidate(
                id = "c${observation.frameSeq}-v$i",
                label = label,
                sources = if (text.isNullOrEmpty()) setOf(r.source) else setOf(r.source, EvidenceSource.LOCAL_OCR),
                boundsPx = r.boxPx,
                ocrText = label,
                localConfidence = r.score.coerceIn(0f, 1f),
                interactivity = Interactivity.VISUAL_CONTROL,
                observation = observation,
                provenance = prov,
            )
        }
        ocrOnly.forEachIndexed { i, line ->
            out += PerceptionCandidate(
                id = "c${observation.frameSeq}-o$i",
                label = line.text.trim().ifEmpty { null },
                sources = setOf(EvidenceSource.LOCAL_OCR),
                boundsPx = line.boxPx,
                ocrText = line.text,
                localConfidence = line.confidence.coerceIn(0f, 1f),
                interactivity = Interactivity.TEXT_ONLY,
                observation = observation,
                provenance = listOf(
                    Evidence(
                        EvidenceSource.LOCAL_OCR,
                        line.confidence.coerceIn(0f, 1f),
                        text = line.text,
                        boxPx = line.boxPx,
                        observation = line.observationId ?: observation,
                    ),
                ),
            )
        }
        return Fused(
            observation,
            out,
            Stats(oA11y, oVisual, ocrOnly.size, vAttached, vDropped, dupes, freeRegions.size, invalid),
        )
    }

    /** OCR text belongs to a box when IoU ≥ threshold or the text centre lies inside the box. */
    fun ocrAttaches(text: CardPlacement.RectF, box: CardPlacement.RectF, thresholds: PerceptionThresholds): Boolean {
        val cx = (text.left + text.right) / 2f
        val cy = (text.top + text.bottom) / 2f
        val centreInside = cx >= box.left && cx <= box.right && cy >= box.top && cy <= box.bottom
        return centreInside || BoxMath.iou(text, box) >= thresholds.ocrAttachIou
    }

    private fun bestOverlap(cands: List<PerceptionCandidate>, box: CardPlacement.RectF): Pair<Int, Float> {
        var idx = -1
        var best = 0f
        cands.forEachIndexed { i, c ->
            val b = c.boundsPx ?: return@forEachIndexed
            val v = BoxMath.iou(b, box)
            if (v > best) {
                best = v
                idx = i
            }
        }
        return idx to best
    }

    private fun PerceptionCandidate.withEvidence(e: Evidence): PerceptionCandidate =
        copy(sources = sources + e.source, provenance = provenance + e)

    private fun PerceptionCandidate.withOcr(line: OcrLine, observation: ObservationId): PerceptionCandidate = copy(
        sources = sources + EvidenceSource.LOCAL_OCR,
        ocrText = listOfNotNull(ocrText, line.text).joinToString(" "),
        // An accessibility node without text gets its label from OCR (device-side).
        label = label ?: line.text.trim().ifEmpty { null },
        provenance = provenance + Evidence(
            EvidenceSource.LOCAL_OCR,
            line.confidence.coerceIn(0f, 1f),
            text = line.text,
            boxPx = line.boxPx,
            observation = line.observationId ?: observation,
        ),
    )
}
