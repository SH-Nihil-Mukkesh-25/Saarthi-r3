package ai.saarthi.screen

import ai.saarthi.safety.SensitiveScreenDetector

/**
 * ScreenNormalizer (P7, C9, C15, I1-I5):
 * - Caps elements at 60 (sets truncated=true when exceeded)
 * - Truncates text/desc to 80 chars
 * - Assigns snapshot-scoped IDs e0..e59 and 3x3 region
 * - Applies Redactor (fails closed: returns null if Redactor throws)
 * - Detects sensitive screens (deny-listed packages, password fields, OTPs)
 */
object ScreenNormalizer {
    const val MAX_ELEMENTS = 60
    const val MAX_TEXT_LEN = 80

    data class RawNode(
        val text: String?,
        val desc: String?,
        val viewId: String?,
        val role: String,
        val boundsNorm: List<Double>,
        val clickable: Boolean,
        val checked: Boolean?,
        val visible: Boolean,
        val isPassword: Boolean = false,
        val inputType: Int = 0,
        val scrollable: Boolean = false,
        val clickableAncestorId: String? = null,
        val nodeIndex: Int = -1,
        val parentIndex: Int = -1,
        val editable: Boolean = false,
        val windowKind: String = "application",
        val windowPackage: String? = null,
        val fromChatContainer: Boolean = false,
    )

    private val IME_PACKAGE_HINTS = listOf("inputmethod", "gboard", "swiftkey", "honeyboard")
    private val CHROME_VIEW_HINTS = listOf(
        "status_bar", "clock", "battery", "wifi", "mobile_signal",
        "network_speed", "notification_icon", "trigger_container", "edge",
    )

    fun isOwnOverlay(node: RawNode): Boolean {
        val pkg = node.windowPackage.orEmpty().lowercase()
        val vid = node.viewId.orEmpty().lowercase()
        return pkg == "ai.saarthi" || vid.startsWith("ai.saarthi:")
    }

    fun isKeyboardNode(node: RawNode): Boolean {
        if (node.windowKind.equals("input_method", ignoreCase = true)) return true
        val pkg = node.windowPackage.orEmpty().lowercase()
        return IME_PACKAGE_HINTS.any { it in pkg }
    }

    fun isStatusBarChrome(node: RawNode): Boolean {
        val pkg = node.windowPackage.orEmpty().lowercase()
        val vid = node.viewId.orEmpty().lowercase()
        val isSysWin = node.windowKind.equals("system", ignoreCase = true) ||
            pkg == "com.android.systemui" ||
            vid.startsWith("com.android.systemui:")
        if (!isSysWin) return false
        val bottom = node.boundsNorm.getOrNull(3) ?: 1.0
        val top = node.boundsNorm.getOrNull(1) ?: 0.0
        if (bottom <= 0.065 && top >= 0.0) return true
        return CHROME_VIEW_HINTS.any { it in vid } || pkg == "com.sec.android.app.launcher"
    }

    /** Legacy unmerged/unfiltered normalizer kept strictly for before-vs-after eval baselines. */
    fun normalizeAndRedactLegacy(
        snapshotId: String,
        packageName: String,
        windowClass: String?,
        rawNodes: List<RawNode>,
        imeVisible: Boolean = false,
    ): RedactedSnapshot? = buildSnapshot(
        snapshotId = snapshotId,
        packageName = packageName,
        windowClass = windowClass,
        rawNodes = rawNodes,
        imeVisible = imeVisible,
        redactAndHash = true,
        mergeAndFilter = false,
    )

    /**
     * Full redacted snapshot for wire transmission / logging (Invariant G3).
     * Runs Redactor regexes and computes ScreenSignature SHA-256 hash.
     */
    fun normalizeAndRedact(
        snapshotId: String,
        packageName: String,
        windowClass: String?,
        rawNodes: List<RawNode>,
        imeVisible: Boolean = false,
    ): RedactedSnapshot? = buildSnapshot(
        snapshotId = snapshotId,
        packageName = packageName,
        windowClass = windowClass,
        rawNodes = rawNodes,
        imeVisible = imeVisible,
        redactAndHash = true,
        mergeAndFilter = true,
    )

    /**
     * On-device fast snapshot used solely for local StepResolver & PostconditionEvaluator matching.
     * Skips heavy PII regexes and SHA-256 hashing so highlight boxes draw in < 5 ms.
     * Never pass this output over the network (Invariant G3).
     */
    fun buildLocalFastSnapshot(
        snapshotId: String,
        packageName: String,
        windowClass: String?,
        rawNodes: List<RawNode>,
        imeVisible: Boolean = false,
    ): RedactedSnapshot? = buildSnapshot(
        snapshotId = snapshotId,
        packageName = packageName,
        windowClass = windowClass,
        rawNodes = rawNodes,
        imeVisible = imeVisible,
        redactAndHash = false,
        mergeAndFilter = false,
    )

    fun mergeClickableContainers(rawNodes: List<RawNode>): List<RawNode> {
        if (rawNodes.isEmpty()) return emptyList()
        val idxToPos = HashMap<Int, Int>(rawNodes.size * 2)
        rawNodes.forEachIndexed { pos, n ->
            val key = if (n.nodeIndex >= 0) n.nodeIndex else pos
            idxToPos[key] = pos
        }
        val children = HashMap<Int, MutableList<Int>>()
        rawNodes.forEachIndexed { pos, n ->
            val pPos = if (n.parentIndex >= 0) idxToPos[n.parentIndex] else null
            if (pPos != null && pPos != pos) {
                children.getOrPut(pPos) { mutableListOf() }.add(pos)
            }
        }
        val absorbed = BooleanArray(rawNodes.size)
        val mergedByPos = HashMap<Int, RawNode>()

        fun hasInteractiveDescendant(rootPos: Int): Boolean {
            val stack = ArrayDeque<Int>()
            children[rootPos]?.let { stack.addAll(it) }
            while (stack.isNotEmpty()) {
                val cur = stack.removeFirst()
                val cn = rawNodes[cur]
                if (cn.visible && (cn.clickable || cn.editable)) return true
                children[cur]?.let { stack.addAll(it) }
            }
            return false
        }

        for (pos in rawNodes.indices) {
            val container = rawNodes[pos]
            if (!container.visible || !(container.clickable || container.editable)) continue
            val area = boundsArea(container.boundsNorm)
            if (area > 0.60 && hasInteractiveDescendant(pos)) continue

            val descIndices = mutableListOf<Int>()
            val queue = ArrayDeque<Int>()
            children[pos]?.let { queue.addAll(it) }
            while (queue.isNotEmpty()) {
                val cPos = queue.removeFirst()
                val child = rawNodes[cPos]
                if (!child.visible) continue
                if (child.clickable || child.editable) continue
                descIndices.add(cPos)
                children[cPos]?.let { queue.addAll(it) }
            }
            if (descIndices.isEmpty()) continue

            val parts = mutableListOf<String>()
            val seenLower = HashSet<String>()
            fun pushLabel(s: String?) {
                val clean = s?.trim()?.takeIf { it.isNotEmpty() } ?: return
                if (seenLower.add(clean.lowercase())) parts.add(clean)
            }
            pushLabel(container.text)
            pushLabel(container.desc)
            var chatHint = isChatRowHint(container.viewId)
            for (dPos in descIndices) {
                val dn = rawNodes[dPos]
                pushLabel(dn.text)
                pushLabel(dn.desc)
                if (isChatRowHint(dn.viewId)) chatHint = true
                absorbed[dPos] = true
            }
            val joined = parts.joinToString(" · ").take(MAX_TEXT_LEN).ifEmpty { container.text }
            mergedByPos[pos] = container.copy(
                text = joined,
                desc = container.desc ?: joined,
                fromChatContainer = container.fromChatContainer || chatHint,
            )
        }
        return rawNodes.indices.filter { !absorbed[it] }.map { mergedByPos[it] ?: rawNodes[it] }
    }

    private fun isChatRowHint(viewId: String?): Boolean {
        val low = viewId.orEmpty().lowercase()
        return "conversations_row" in low || "contact_row" in low || "chat_row" in low ||
            "single_msg" in low || "message_text" in low || "chat_preview" in low
    }

    private fun boundsArea(b: List<Double>): Double {
        if (b.size < 4) return 0.0
        return (b[2] - b[0]).coerceAtLeast(0.0) * (b[3] - b[1]).coerceAtLeast(0.0)
    }

    private fun buildSnapshot(
        snapshotId: String,
        packageName: String,
        windowClass: String?,
        rawNodes: List<RawNode>,
        imeVisible: Boolean,
        redactAndHash: Boolean,
        mergeAndFilter: Boolean,
    ): RedactedSnapshot? {
        return try {
            var effectiveIme = imeVisible
            val preFiltered = if (mergeAndFilter) {
                rawNodes.filter { n ->
                    if (!n.visible) return@filter false
                    if (isOwnOverlay(n)) return@filter false
                    if (isKeyboardNode(n)) {
                        effectiveIme = true
                        return@filter false
                    }
                    if (isStatusBarChrome(n)) return@filter false
                    true
                }
            } else {
                rawNodes.filter { it.visible }
            }
            val visibleNodes = if (mergeAndFilter) mergeClickableContainers(preFiltered) else preFiltered
            val localDetection = SensitiveScreenDetector.evaluate(packageName, visibleNodes)
            var sensitive = localDetection.isSensitive
            val truncated = visibleNodes.size > MAX_ELEMENTS
            val capped = visibleNodes.take(MAX_ELEMENTS)

            val elements = capped.mapIndexed { idx, node ->
                val isPwd = node.isPassword || SensitiveScreenDetector.isPasswordInputType(node.role, node.inputType)
                if (isPwd) {
                    sensitive = true
                }
                val rawText = if (isPwd) null else node.text?.take(MAX_TEXT_LEN)
                val rawDesc = if (isPwd) null else node.desc?.take(MAX_TEXT_LEN)

                val outText = rawText?.let {
                    if (Redactor.isSensitiveOtpContext(it)) sensitive = true
                    if (redactAndHash) {
                        Redactor.redactForNode(
                            it,
                            node.viewId,
                            if (isPwd) "password_field" else node.role,
                            packageName,
                            fromChatContainer = node.fromChatContainer,
                        )
                    } else {
                        it
                    }
                }
                val outDesc = rawDesc?.let {
                    if (Redactor.isSensitiveOtpContext(it)) sensitive = true
                    if (redactAndHash) {
                        Redactor.redactForNode(
                            it,
                            node.viewId,
                            if (isPwd) "password_field" else node.role,
                            packageName,
                            fromChatContainer = node.fromChatContainer,
                        )
                    } else {
                        it
                    }
                }

                RedactedElement(
                    id = "e$idx",
                    text = outText,
                    contentDesc = outDesc,
                    viewId = node.viewId,
                    role = if (node.isPassword) "password_field" else node.role,
                    boundsNorm = node.boundsNorm.map { it.toFloat() },
                    region = computeRegion(node.boundsNorm),
                    clickable = node.clickable,
                    visible = node.visible,
                    scrollable = node.scrollable,
                    clickableAncestorId = node.clickableAncestorId,
                    checked = node.checked,
                )
            }

            val signature = if (redactAndHash) {
                ScreenSignature.compute(packageName, windowClass, elements)
            } else {
                ""
            }
            RedactedSnapshot(
                snapshotId = snapshotId,
                packageName = packageName,
                windowClass = windowClass,
                elements = elements,
                truncated = truncated,
                imeVisible = effectiveIme,
                uiLocaleGuess = null,
                signature = signature,
                isSensitive = sensitive,
            )
        } catch (_: Throwable) {
            // Fail closed (G3): never send unredacted data on exception
            null
        }
    }

    private fun computeRegion(bounds: List<Double>): String {
        if (bounds.size < 4) return "middle_center"
        val cx = (bounds[0] + bounds[2]) / 2.0
        val cy = (bounds[1] + bounds[3]) / 2.0
        val col = when {
            cx < 0.33 -> "left"
            cx < 0.67 -> "center"
            else -> "right"
        }
        val row = when {
            cy < 0.33 -> "top"
            cy < 0.67 -> "middle"
            else -> "bottom"
        }
        return "${row}_${col}"
    }
}
