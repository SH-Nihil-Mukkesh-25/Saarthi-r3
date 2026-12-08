package ai.saarthi.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.hypot

/**
 * MicBubbleView (P9) — 60 dp draggable floating Saarthi orb that stays visible
 * on top of other apps when navigating outside Saarthi.
 * Uses ViewConfiguration.scaledTouchSlop to distinguish drags from taps cleanly across DPIs.
 */
@SuppressLint("ViewConstructor")
class MicBubbleView(
    context: Context,
    private val onTap: () -> Unit,
    private val onDragBy: (dx: Int, dy: Int) -> Unit = { _, _ -> },
    private val onDragEnd: () -> Unit = {},
    private val onLongPress: (() -> Unit)? = null,
    private val onMoveOtherSide: () -> Unit = {},
    private var language: String = "en",
    private var resume: Boolean = false,
) : FrameLayout(context) {

    enum class BubbleState { IDLE, LISTENING, THINKING, SPEAKING }

    private val density = resources.displayMetrics.density
    private val sizePx = (60 * density).toInt()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var currentState: BubbleState = BubbleState.IDLE

    private val ringDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(SaarthiOverlayTheme.TERRACOTTA)
        setStroke((3 * density).toInt(), SaarthiOverlayTheme.HIGHLIGHT_GOLD)
    }

    private val iconText = TextView(context).apply {
        text = "✦"
        setTextColor(SaarthiOverlayTheme.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        gravity = Gravity.CENTER
    }

    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var moved = false
    private var longPressed = false
    private val longPressTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong()
    private val longPressRunnable = Runnable {
        if (!moved && onLongPress != null) {
            longPressed = true
            onLongPress.invoke()
        }
    }

    init {
        layoutParams = LayoutParams(sizePx, sizePx)
        elevation = 12f * density
        background = ringDrawable
        addView(iconText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // U17b (B-13): one labelled element for TalkBack; the glyph itself is decoration.
        iconText.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        isFocusable = true
        isClickable = true
        contentDescription = OrbA11y.label(language, resume)
        // The touch listener handles finger taps; these run for TalkBack double-tap (and hold).
        setOnClickListener { onTap() }
        if (onLongPress != null) setOnLongClickListener { onLongPress.invoke(); true }
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Button"
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(ai.saarthi.R.id.orb_action_move, OrbA11y.moveAction(language)))
                if (onLongPress != null) {
                    info.addAction(
                        AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, OrbA11y.circleAction(language)),
                    )
                }
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                if (action == ai.saarthi.R.id.orb_action_move) {
                    onMoveOtherSide()
                    return true
                }
                return super.performAccessibilityAction(host, action, args)
            }
        }
        applyStateDescription()

        setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    moved = false
                    longPressed = false
                    if (onLongPress != null) {
                        removeCallbacks(longPressRunnable)
                        postDelayed(longPressRunnable, longPressTimeoutMs)
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && hypot(event.rawX - downRawX, event.rawY - downRawY) >= touchSlop) {
                        moved = true
                        removeCallbacks(longPressRunnable)
                    }
                    if (moved) {
                        val dx = (event.rawX - lastRawX).toInt()
                        val dy = (event.rawY - lastRawY).toInt()
                        if (dx != 0 || dy != 0) {
                            onDragBy(dx, dy)
                            lastRawX = event.rawX
                            lastRawY = event.rawY
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    removeCallbacks(longPressRunnable)
                    if (moved) {
                        onDragEnd()
                    } else if (!longPressed) {
                        onTap()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(longPressRunnable)
                    if (moved) onDragEnd()
                    true
                }
                else -> false
            }
        }
    }

    fun setState(state: BubbleState) {
        currentState = state
        val strokeColor = when (state) {
            BubbleState.IDLE -> SaarthiOverlayTheme.HIGHLIGHT_GOLD
            BubbleState.LISTENING -> SaarthiOverlayTheme.BUBBLE_LISTENING
            BubbleState.THINKING -> SaarthiOverlayTheme.BUBBLE_THINKING
            BubbleState.SPEAKING -> SaarthiOverlayTheme.STATUS_SUCCESS
        }
        iconText.text = when (state) {
            BubbleState.LISTENING -> "🎤"
            else -> "✦"
        }
        ringDrawable.setStroke((3 * density).toInt(), strokeColor)
        applyStateDescription()
        if (state == BubbleState.IDLE) {
            scaleX = 1f
            scaleY = 1f
        }
        invalidate()
    }

    /** Updates the spoken name when the same orb switches between idle and "resume guide". */
    fun setLabel(language: String, resume: Boolean) {
        this.language = language
        this.resume = resume
        contentDescription = OrbA11y.label(language, resume)
        applyStateDescription()
    }

    private fun applyStateDescription() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            stateDescription = OrbA11y.stateText(language, currentState)
        }
    }

    fun setRmsLevel(level: Float) {
        if (currentState != BubbleState.LISTENING && currentState != BubbleState.SPEAKING) return
        val clamped = level.coerceIn(0f, 1f)
        val scale = 1f + clamped * 0.14f
        scaleX = scale
        scaleY = scale
    }
}
