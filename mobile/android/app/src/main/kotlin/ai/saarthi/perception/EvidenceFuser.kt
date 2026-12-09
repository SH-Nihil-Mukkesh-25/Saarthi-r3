package ai.saarthi.perception

import ai.saarthi.overlay.CardPlacement

/**
 * Visual intelligence Phase 2A — merges accessibility, OCR and visual-region evidence into one
 * candidate list for one observation, keeping every piece of provenance.
 *
 * Rules (geometry always device-owned):
 * 1. Accessibility candidates are the base.
 * 2. An OCR line mostly inside an accessibility candidate is attached to it (LOCAL_OCR evidence).
 *    Otherwise, if it sits inside a visual region, it labels that region. Otherwise it becomes a
 *    node-less text candidate.
 * 3. A visual region overlapping an accessibility candidate: IoU ≥ [ATTACH_IOU] → attached as
 *    LOCAL_VISION evidence; IoU in (DROP_IOU, ATTACH_IOU) → dropped (unclear which control it is);
 *    IoU ≤ [DROP_IOU] → node-less visual candidate (UFO2-style dedup against the structured source).
 * 4. Visual regions are de-duplicated among themselves (keep the higher score at IoU > [NMS_IOU]).
 * 5. Invalid or off-screen boxes are discarded and counted.
 */
object EvidenceFuser {
    const val OCR_INSIDE = 0.6f
    const val ATTACH_IOU = 0.5f
    const val DROP_IOU = 0.1f
    const val NMS_IOU = 0.5f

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
    ): Fused {
        val w = observation.displayWidthPx
        val h = observation.displayHeightPx
        var invalid = 0

        val base = a11y.filter { it.observation == observation }.toMutableList()

        // Clean inputs.
        val lines = ocr.mapNotNull { line ->
            BoxMath.clipToScreen(line.boxPx, w, h)?.let { line.copy(boxPx = it) } ?: run { invalid++; null }
        }
        val regionsIn = visual.mapNotNull { r ->
            BoxMath.clipToScreen(r.boxPx, w, h)?.let { r.copy(boxPx = it) } ?: run { invalid++; null }
        }

        // 4. NMS among visual regions.
        val regions = ArrayList<VisualRegion>()
        var dupes = 0
        for (r in regionsIn.sortedByDescending { it.score }) {
            if (regions.any { BoxMath.iou(it.boxPx, r.boxPx) > NMS_IOU }) dupes++ else regions += r
        }

        // 3. Visual vs accessibility.
        var vAttached = 0
        var vDropped = 0
        val freeRegions = ArrayList<VisualRegion>()
        for (r in regions) {
            val (idx, best) = bestOverlap(base, r.boxPx)
            when {
                idx >= 0 && best >= ATTACH_IOU -> {
                    base[idx] = base[idx].withEvidence(Evidence(EvidenceSource.LOCAL_VISION, r.score, boxPx = r.boxPx))
                    vAttached++
                }
                idx >= 0 && best > DROP_IOU -> vDropped++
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
                .filter { base[it].boundsPx != null && BoxMath.containment(line.boxPx, base[it].boundsPx!!) >= OCR_INSIDE }
                .minByOrNull { BoxMath.area(base[it].boundsPx!!) } // innermost
            if (host != null) {
                base[host] = base[host].withOcr(line)
                oA11y++
                continue
            }
            val region = freeRegions.indices
                .filter { BoxMath.containment(line.boxPx, freeRegions[it].boxPx) >= OCR_INSIDE }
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
                add(Evidence(EvidenceSource.LOCAL_VISION, r.score, boxPx = r.boxPx))
                text?.forEach { add(Evidence(EvidenceSource.LOCAL_OCR, it.confidence.coerceIn(0f, 1f), text = it.text, boxPx = it.boxPx)) }
            }
            out += PerceptionCandidate(
                id = "c${observation.frameSeq}-v$i",
                label = label,
                sources = if (text.isNullOrEmpty()) setOf(EvidenceSource.LOCAL_VISION) else setOf(EvidenceSource.LOCAL_VISION, EvidenceSource.LOCAL_OCR),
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
                provenance = listOf(Evidence(EvidenceSource.LOCAL_OCR, line.confidence.coerceIn(0f, 1f), text = line.text, boxPx = line.boxPx)),
            )
        }
        return Fused(
            observation,
            out,
            Stats(oA11y, oVisual, ocrOnly.size, vAttached, vDropped, dupes, freeRegions.size, invalid),
        )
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

    private fun PerceptionCandidate.withOcr(line: OcrLine): PerceptionCandidate = copy(
        sources = sources + EvidenceSource.LOCAL_OCR,
        ocrText = listOfNotNull(ocrText, line.text).joinToString(" "),
        // An accessibility node without text gets its label from OCR (device-side).
        label = label ?: line.text.trim().ifEmpty { null },
        provenance = provenance + Evidence(EvidenceSource.LOCAL_OCR, line.confidence.coerceIn(0f, 1f), text = line.text, boxPx = line.boxPx),
    )
}
