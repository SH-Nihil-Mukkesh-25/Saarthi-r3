package ai.saarthi.overlay

/**
 * U8 — window C: the only touchable guidance window. Small controls; the full-screen spotlight (A)
 * and the callout (B) never take touches. See docs/OVERLAY_ARCHITECTURE.md.
 */
object GuidanceControls {
    enum class Id { PAUSE, RESUME, REPEAT, SLOWER, HELP, STOP, MORE, MOVE }

    /**
     * Phase 1b A3: compact controls. [main] is always shown (Help, Stop, More); [extras] (Pause,
     * Repeat, Slower, Move) appear only after the user taps More. Voice commands reach every control
     * either way (ControlGrammar). Move (A6) puts the card on the other side of the screen.
     */
    data class Layout(val main: List<Button>, val extras: List<Button>)

    fun layout(lang: String, paused: Boolean, available: Available, expanded: Boolean): Layout {
        val full = buttons(lang, paused, available)
        if (paused) return Layout(full, emptyList())
        val tucked = setOf(Id.PAUSE, Id.REPEAT, Id.SLOWER)
        val more = Button(
            Id.MORE,
            t(lang, "More", "மேலும்", "और"),
            if (expanded) {
                t(lang, "Hide more controls", "கூடுதல் பொத்தான்களை மறை", "और बटन छिपाएँ")
            } else {
                t(lang, "Show more controls: pause, repeat, slower, move", "கூடுதல் பொத்தான்கள்: இடைநிறுத்து, மீண்டும், மெதுவாக, நகர்த்து", "और बटन: रुकें, दोहराएँ, धीरे, खिसकाएँ")
            },
        )
        val move = Button(
            Id.MOVE,
            t(lang, "Move", "நகர்த்து", "खिसकाएँ"),
            t(lang, "Move the guide to the other side of the screen", "வழிகாட்டியைத் திரையின் மறுபக்கத்துக்கு நகர்த்து", "गाइड को स्क्रीन के दूसरी तरफ़ ले जाएँ"),
        )
        val main = full.filter { it.id !in tucked } + more
        val extras = if (expanded) full.filter { it.id in tucked } + move else emptyList()
        return Layout(main, extras)
    }

    data class Button(val id: Id, val label: String, val contentDescription: String)

    /** Which optional handlers the guidance session provides. Repeat and Stop are always available. */
    data class Available(val pause: Boolean = false, val slower: Boolean = false, val help: Boolean = false)

    private fun t(lang: String, en: String, ta: String, hi: String) = when (GuidedStrings.normalizeLang(lang)) {
        "ta" -> ta
        "hi" -> hi
        else -> en
    }

    fun buttons(lang: String, paused: Boolean, available: Available): List<Button> = buildList {
        if (paused) {
            // Paused: only Resume and Stop (docs/GUIDANCE_CYCLE.md).
            add(Button(Id.RESUME, t(lang, "Resume", "தொடர்", "जारी"), t(lang, "Resume guidance", "வழிகாட்டலைத் தொடர்", "गाइड जारी रखें")))
            add(Button(Id.STOP, t(lang, "Stop", "முடி", "बंद"), t(lang, "Stop guidance", "வழிகாட்டலை முடி", "गाइड बंद करें")))
            return@buildList
        }
        if (available.pause) {
            add(
                if (paused) {
                    Button(Id.RESUME, t(lang, "Resume", "தொடர்", "जारी"), t(lang, "Resume guidance", "வழிகாட்டலைத் தொடர்", "गाइड जारी रखें"))
                } else {
                    Button(Id.PAUSE, t(lang, "Pause", "இடைநிறுத்து", "रुकें"), t(lang, "Pause guidance", "வழிகாட்டலை இடைநிறுத்து", "गाइड रोकें"))
                },
            )
        }
        add(Button(Id.REPEAT, t(lang, "Repeat", "மீண்டும்", "दोहराएँ"), t(lang, "Repeat the instruction", "வழிமுறையை மீண்டும் சொல்", "निर्देश दोहराएँ")))
        if (available.slower) {
            add(Button(Id.SLOWER, t(lang, "Slower", "மெதுவாக", "धीरे"), t(lang, "Speak slower", "மெதுவாகப் பேசு", "धीरे बोलें")))
        }
        if (available.help) {
            add(Button(Id.HELP, t(lang, "Help", "உதவி", "मदद"), t(lang, "I need help", "எனக்கு உதவி வேண்டும்", "मुझे मदद चाहिए")))
        }
        add(Button(Id.STOP, t(lang, "Stop", "முடி", "बंद"), t(lang, "Stop guidance", "வழிகாட்டலை முடி", "गाइड बंद करें")))
    }
}

/** Places window C inside the safe area, next to the callout, never over the target or the callout. */
object ControlsPlacement {
    fun place(
        screenWidth: Float,
        screenHeight: Float,
        insets: CardPlacement.Insets,
        cardRect: CardPlacement.RectF,
        target: CardPlacement.RectF?,
        controlsWidth: Float,
        controlsHeight: Float,
        keyboardTopPx: Float?,
        gapPx: Float,
    ): CardPlacement.RectF {
        val safe = CardPlacement.computeSafeBounds(
            screenWidth, screenHeight, 0f, 0f, insets,
            keyboardVisible = keyboardTopPx != null,
            keyboardTopScreenY = keyboardTopPx ?: screenHeight,
        )
        val w = controlsWidth.coerceAtMost(safe.right - safe.left)
        val left = ((screenWidth - w) / 2f).coerceIn(safe.left, (safe.right - w).coerceAtLeast(safe.left))
        val avoidTarget = target?.let {
            CardPlacement.RectF(it.left - gapPx, it.top - gapPx, it.right + gapPx, it.bottom + gapPx)
        }
        val candidates = listOf(
            cardRect.bottom + gapPx,
            cardRect.top - gapPx - controlsHeight,
            safe.top + gapPx,
            safe.bottom - gapPx - controlsHeight,
        )
        for (top in candidates) {
            val r = CardPlacement.RectF(left, top, left + w, top + controlsHeight)
            if (r.top < safe.top || r.bottom > safe.bottom) continue
            if (overlaps(r, cardRect)) continue
            if (avoidTarget != null && overlaps(r, avoidTarget)) continue
            return r
        }
        // Nothing is clear (tiny screen + keyboard): keep it reachable at the bottom of the safe area.
        val top = (safe.bottom - controlsHeight).coerceAtLeast(safe.top)
        return CardPlacement.RectF(left, top, left + w, top + controlsHeight)
    }

    private fun overlaps(a: CardPlacement.RectF, b: CardPlacement.RectF) =
        a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
}
