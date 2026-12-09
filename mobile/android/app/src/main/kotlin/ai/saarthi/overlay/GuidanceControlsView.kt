package ai.saarthi.overlay

import ai.saarthi.R
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * U8 — window C: the only touchable guidance window. Phase 1b A3: compact. One row with the step
 * indicator ("2 / 4"), Help, Stop and More; Pause / Repeat / Slower appear in a row above it only
 * after More is tapped. Every control is at least 48 dp and keeps its text label. Labels wrap
 * instead of being cut off (Tamil, DEVICE_CHECKS D-01).
 */
class GuidanceControlsView(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    // U21b (B-10): follows the phone's light/dark mode.
    private val palette = SaarthiTokens.palette(OverlayColors.isDark(context))
    private var boundKey: String? = null

    private val extrasRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        visibility = View.GONE
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (4 * density).toInt()
        }
    }
    private val mainRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    }
    private val stepLabel = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTextColor(palette.ink)
        gravity = Gravity.CENTER
        minimumHeight = (SaarthiTokens.PRIMARY_BUTTON_DP * density).toInt()
        val p = (8 * density).toInt()
        setPadding(p, 0, p, 0)
        SaarthiFonts.apply(this, bold = true)
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val pad = (4 * density).toInt()
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            setColor(palette.surface)
            cornerRadius = 20f * density
            setStroke((1 * density).toInt().coerceAtLeast(1), palette.divider)
        }
        elevation = 6f * density
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        addView(extrasRow)
        addView(mainRow)
    }

    /**
     * [stepText] is the short indicator ("2 / 4"), [stepDescription] what TalkBack reads for it;
     * pass null for neither (paused).
     */
    fun bind(
        lang: String,
        layout: GuidanceControls.Layout,
        stepText: String?,
        stepDescription: String?,
        onClick: (GuidanceControls.Id) -> Unit,
    ) {
        val key = lang + layout.main.joinToString { it.id.name + it.contentDescription } + "|" +
            layout.extras.joinToString { it.id.name } + "|" + stepText
        if (key != boundKey) {
            boundKey = key
            mainRow.removeAllViews()
            extrasRow.removeAllViews()
            if (stepText != null) {
                stepLabel.text = stepText
                stepLabel.contentDescription = stepDescription ?: stepText
                mainRow.addView(stepLabel)
            }
            layout.main.forEach { mainRow.addView(makeChip(it)) }
            layout.extras.forEach { extrasRow.addView(makeStackedChip(it)) }
            extrasRow.visibility = if (layout.extras.isEmpty()) View.GONE else View.VISIBLE
        }
        // Refresh click targets so callbacks stay current.
        bindClicks(mainRow, layout.main, onClick)
        bindClicks(extrasRow, layout.extras, onClick)
    }

    private fun bindClicks(row: LinearLayout, buttons: List<GuidanceControls.Button>, onClick: (GuidanceControls.Id) -> Unit) {
        var i = 0
        for (c in 0 until row.childCount) {
            val v = row.getChildAt(c)
            if (v === stepLabel) continue
            val b = buttons.getOrNull(i++) ?: continue
            v.setOnClickListener { onClick(b.id) }
        }
    }

    private fun chipBase(spec: GuidanceControls.Button, vertical: Boolean): LinearLayout = LinearLayout(context).apply {
        orientation = if (vertical) VERTICAL else HORIZONTAL
        gravity = Gravity.CENTER
        minimumHeight = (SaarthiTokens.PRIMARY_BUTTON_DP * density).toInt()
        minimumWidth = (SaarthiTokens.PRIMARY_BUTTON_DP * density).toInt()
        val h = (10 * density).toInt()
        val v = (4 * density).toInt()
        setPadding(h, v, h, v)
        isClickable = true
        isFocusable = true
        contentDescription = spec.contentDescription
        background = GradientDrawable().apply {
            setColor(palette.card)
            cornerRadius = 14f * density
        }
    }

    private fun icon(spec: GuidanceControls.Button, sizeDp: Int) = ImageView(context).apply {
        setImageResource(iconFor(spec.id))
        val tint = if (spec.id == GuidanceControls.Id.STOP) palette.danger else palette.primary
        imageTintList = ColorStateList.valueOf(tint)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val s = (sizeDp * density).toInt()
        layoutParams = LayoutParams(s, s)
    }

    private fun label(spec: GuidanceControls.Button, maxLines: Int) = TextView(context).apply {
        text = spec.label
        setTextColor(palette.ink)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        this.maxLines = maxLines
        gravity = Gravity.CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        SaarthiFonts.apply(this, bold = true)
    }

    /** Main row: icon beside label, one 48 dp line. */
    private fun makeChip(spec: GuidanceControls.Button): View = chipBase(spec, vertical = false).apply {
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            val m = (3 * density).toInt()
            setMargins(m, 0, m, 0)
        }
        addView(icon(spec, 20))
        addView(label(spec, maxLines = 1).apply { setPadding((6 * density).toInt(), 0, 0, 0) })
    }

    /** Extras row: icon above label, equal widths, label may wrap to two lines. */
    private fun makeStackedChip(spec: GuidanceControls.Button): View = chipBase(spec, vertical = true).apply {
        layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            val m = (3 * density).toInt()
            setMargins(m, 0, m, 0)
        }
        addView(icon(spec, 22))
        addView(label(spec, maxLines = 2))
    }

    private fun iconFor(id: GuidanceControls.Id): Int = when (id) {
        GuidanceControls.Id.PAUSE -> R.drawable.ic_ctrl_pause
        GuidanceControls.Id.RESUME -> R.drawable.ic_ctrl_resume
        GuidanceControls.Id.REPEAT -> R.drawable.ic_ctrl_repeat
        GuidanceControls.Id.SLOWER -> R.drawable.ic_ctrl_slower
        GuidanceControls.Id.HELP -> R.drawable.ic_ctrl_help
        GuidanceControls.Id.STOP -> R.drawable.ic_ctrl_stop
        GuidanceControls.Id.MORE -> R.drawable.ic_ctrl_more
        GuidanceControls.Id.MOVE -> R.drawable.ic_ctrl_move
    }
}
