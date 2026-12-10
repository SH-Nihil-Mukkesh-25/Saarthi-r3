package ai.saarthi.companion.scam

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * S9 banner: a large card at the top of the screen with the vetted line and follow-up buttons.
 * Shown from the accessibility service as TYPE_ACCESSIBILITY_OVERLAY. It never touches other apps;
 * the buttons only open the dialer or close the banner. Must be called on the main thread.
 */
class ScamBannerOverlay(private val service: AccessibilityService) {

    data class Action(val label: String, val onTap: () -> Unit)

    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: View? = null

    fun show(title: String, line: String, high: Boolean, actions: List<Action>) {
        hide()
        val dp = service.resources.displayMetrics.density
        val pad = (PAD_DP * dp).toInt()
        val card = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                cornerRadius = CORNER_DP * dp
                setColor(if (high) COLOR_HIGH else COLOR_WARN)
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        card.addView(text(title, TITLE_SP, bold = true))
        card.addView(text(line, BODY_SP, bold = false))
        actions.forEach { action ->
            card.addView(Button(service).apply {
                text = action.label
                textSize = BUTTON_SP
                isAllCaps = false
                minHeight = (BUTTON_MIN_DP * dp).toInt()
                setOnClickListener { action.onTap() }
            })
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP
            y = (TOP_OFFSET_DP * dp).toInt()
        }
        runCatching { windowManager.addView(card, params) }.onSuccess { view = card }
        card.announceForAccessibility("$title. $line")
    }

    fun hide() {
        view?.let { v -> runCatching { windowManager.removeView(v) } }
        view = null
    }

    private fun text(value: String, sizeSp: Float, bold: Boolean) = TextView(service).apply {
        text = value
        textSize = sizeSp
        setTextColor(Color.WHITE)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, 0, 0, (TEXT_GAP_DP * service.resources.displayMetrics.density).toInt())
    }

    private companion object {
        const val PAD_DP = 20
        const val CORNER_DP = 16f
        const val TITLE_SP = 24f
        const val BODY_SP = 20f
        const val BUTTON_SP = 20f
        const val BUTTON_MIN_DP = 56
        const val TOP_OFFSET_DP = 48
        const val TEXT_GAP_DP = 8
        val COLOR_WARN = Color.rgb(0xB4, 0x53, 0x09)
        val COLOR_HIGH = Color.rgb(0xB9, 0x1C, 0x1C)
    }
}
