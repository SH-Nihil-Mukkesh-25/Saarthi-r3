package ai.saarthi.overlay

import ai.saarthi.R
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * U8 — window C: a small row of guidance controls (icon + short label, >= 56dp each). This is the only
 * touchable guidance window; buttons come from [GuidanceControls.buttons].
 */
class GuidanceControlsView(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    // U21b (B-10): follows the phone's light/dark mode.
    private val palette = SaarthiTokens.palette(OverlayColors.isDark(context))
    private var boundKey: String? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        val pad = (6 * density).toInt()
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            setColor(palette.surface)
            cornerRadius = 20f * density
            setStroke((1 * density).toInt().coerceAtLeast(1), palette.divider)
        }
        elevation = 6f * density
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun bind(lang: String, buttons: List<GuidanceControls.Button>, onClick: (GuidanceControls.Id) -> Unit) {
        val key = lang + buttons.joinToString { it.id.name }
        if (key == boundKey) {
            // Same buttons: only refresh the click target so callbacks stay current.
            for (i in 0 until childCount) {
                val b = buttons.getOrNull(i) ?: continue
                getChildAt(i).setOnClickListener { onClick(b.id) }
            }
            return
        }
        boundKey = key
        removeAllViews()
        buttons.forEach { addView(makeButton(it) { onClick(it.id) }) }
    }

    private fun makeButton(spec: GuidanceControls.Button, onClick: () -> Unit): View {
        val isStop = spec.id == GuidanceControls.Id.STOP
        val tint = if (isStop) palette.danger else palette.primary
        val minSize = (SaarthiTokens.PRIMARY_BUTTON_DP * density).toInt()
        return LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            minimumWidth = (64 * density).toInt()
            minimumHeight = minSize
            val p = (4 * density).toInt()
            setPadding(p, p, p, p)
            isClickable = true
            isFocusable = true
            contentDescription = spec.contentDescription
            background = GradientDrawable().apply {
                setColor(palette.card)
                cornerRadius = 14f * density
            }
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                val m = (3 * density).toInt()
                setMargins(m, 0, m, 0)
            }
            addView(ImageView(context).apply {
                setImageResource(iconFor(spec.id))
                imageTintList = ColorStateList.valueOf(tint)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                val s = (24 * density).toInt()
                layoutParams = LayoutParams(s, s)
            })
            addView(TextView(context).apply {
                text = spec.label
                setTextColor(palette.ink)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                SaarthiFonts.apply(this, bold = true)
            })
            setOnClickListener { onClick() }
        }
    }

    private fun iconFor(id: GuidanceControls.Id): Int = when (id) {
        GuidanceControls.Id.PAUSE -> R.drawable.ic_ctrl_pause
        GuidanceControls.Id.RESUME -> R.drawable.ic_ctrl_resume
        GuidanceControls.Id.REPEAT -> R.drawable.ic_ctrl_repeat
        GuidanceControls.Id.SLOWER -> R.drawable.ic_ctrl_slower
        GuidanceControls.Id.HELP -> R.drawable.ic_ctrl_help
        GuidanceControls.Id.STOP -> R.drawable.ic_ctrl_stop
    }
}
