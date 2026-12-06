package ai.saarthi.resolve

import ai.saarthi.net.model.WindowKind
import ai.saarthi.screen.RedactedElement
import ai.saarthi.screen.RedactedSnapshot
import ai.saarthi.screen.ScreenSnapshot

/**
 * Pure P-5 blocker classifier for rating sheets, update prompts, floating PiP windows,
 * top heads-up notifications, open notification shades, and Android permission dialogs.
 * Guide-only: identifies the dismiss/close control for user spotlighting without tapping it.
 */
object BlockerDetector {

    enum class Kind {
        RATING_SHEET,
        UPDATE_SHEET,
        PIP_WINDOW,
        HEADS_UP_BANNER,
        NOTIFICATION_SHADE,
        PERMISSION_DIALOG,
        GENERIC_DIALOG,
    }

    data class Detection(
        val kind: Kind,
        val dismissElementId: String? = null,
        val dismissLabel: String? = null,
    )

    private val RATING_HINTS = listOf("how was your", "rate your", "rate app", "enjoying", "★", "review app")
    private val UPDATE_HINTS = listOf("update available", "new version", "update app", "what's new")
    private val PERM_PACKAGES = setOf(
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
    )

    fun detect(
        snap: ScreenSnapshot,
        activeStepLabels: List<String> = emptyList(),
    ): Detection? {
        val pipWindow = snap.windows.firstOrNull { it.kind == WindowKind.PIP }
        if (pipWindow != null) {
            val closeNode = snap.nodes.firstOrNull { node ->
                val lbl = "${node.text.orEmpty()} ${node.desc.orEmpty()} ${node.resourceId.orEmpty()}".lowercase()
                node.visible && node.clickable &&
                    (node.windowKind == WindowKind.PIP || "pip" in lbl) &&
                    ("close" in lbl || "dismiss" in lbl || "pip_close" in lbl)
            }
            return Detection(Kind.PIP_WINDOW, closeNode?.id, closeNode?.text ?: closeNode?.desc ?: "Close")
        }
        return detect(snap.toRedactedFallback(), activeStepLabels)
    }

    fun detect(
        snapshot: RedactedSnapshot,
        activeStepLabels: List<String> = emptyList(),
    ): Detection? {
        val pkgLow = snapshot.packageName.lowercase()
        val combinedText = snapshot.elements.joinToString(" ") {
            "${it.text.orEmpty()} ${it.contentDesc.orEmpty()} ${it.viewId.orEmpty()}".lowercase()
        }

        if (pkgLow in PERM_PACKAGES ||
            "while using the app" in combinedText ||
            ("don't allow" in combinedText && "allow" in combinedText) ||
            ("allow" in combinedText && "to access" in combinedText)
        ) {
            val choice = snapshot.elements.firstOrNull { el ->
                if (!el.visible || !(el.clickable || el.clickableAncestorId != null)) return@firstOrNull false
                val lbl = (el.text ?: el.contentDesc).orEmpty().lowercase()
                "while using" in lbl || "only this time" in lbl || lbl == "allow" || "don't allow" in lbl
            }
            val label = choice?.text ?: choice?.contentDesc ?: "While using the app"
            return Detection(Kind.PERMISSION_DIALOG, choice?.id, label)
        }

        val pipNode = snapshot.elements.firstOrNull { el ->
            val vid = el.viewId.orEmpty().lowercase()
            val lbl = (el.text ?: el.contentDesc).orEmpty().lowercase()
            "pip_close" in vid || "picture_in_picture" in vid || "pip window" in lbl
        }
        if (pipNode != null) {
            val lbl = pipNode.text ?: pipNode.contentDesc ?: "Close"
            val elId = pipNode.id.takeIf { pipNode.clickable || pipNode.clickableAncestorId != null }
            return Detection(Kind.PIP_WINDOW, elId, lbl)
        }

        val headsUp = snapshot.elements.firstOrNull { el ->
            val vid = el.viewId.orEmpty().lowercase()
            val topBand = el.boundsNorm.size >= 4 && el.boundsNorm[3] <= 0.28f
            el.visible && ("heads_up" in vid || ("notification" in vid && topBand))
        }
        if (headsUp != null) {
            return Detection(Kind.HEADS_UP_BANNER, null, "Dismiss notification")
        }

        if (pkgLow == "com.android.systemui" || "clear all" in combinedText) {
            val clearEl = snapshot.elements.firstOrNull { el ->
                el.visible && (el.clickable || el.clickableAncestorId != null) &&
                    (el.text ?: el.contentDesc).orEmpty().trim().lowercase() in setOf("clear all", "dismiss")
            }
            return Detection(Kind.NOTIFICATION_SHADE, clearEl?.id, clearEl?.text ?: "Clear all")
        }

        val dismiss = StepResolver.resolveDialogDismissTarget(snapshot, activeStepLabels)
        if (RATING_HINTS.any { it in combinedText } && dismiss != null) {
            return Detection(Kind.RATING_SHEET, dismiss.first, dismiss.second)
        }
        if (UPDATE_HINTS.any { it in combinedText } && dismiss != null) {
            return Detection(Kind.UPDATE_SHEET, dismiss.first, dismiss.second)
        }
        if (dismiss != null) {
            return Detection(Kind.GENERIC_DIALOG, dismiss.first, dismiss.second)
        }
        return null
    }

    private fun ScreenSnapshot.toRedactedFallback(): RedactedSnapshot {
        val els = appNodes().take(60).mapIndexed { idx, n ->
            RedactedElement(
                id = "e$idx",
                text = n.text,
                contentDesc = n.desc,
                viewId = n.resourceId,
                role = n.role,
                boundsNorm = n.boundsNorm,
                region = "middle_center",
                clickable = n.clickable,
                visible = n.visible,
                scrollable = n.scrollable,
                clickableAncestorId = n.clickableAncestorId,
                checked = n.checked,
            )
        }
        return RedactedSnapshot(
            snapshotId = "blk_$snapshotId",
            packageName = packageName,
            windowClass = activityClass,
            elements = els,
            truncated = false,
            imeVisible = imeVisible,
            uiLocaleGuess = null,
            signature = "blk_$snapshotId",
            isSensitive = false,
        )
    }
}
