package ai.saarthi.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.random.Random

/**
 * Phase 1b B2: confetti for the celebration. Lives in a full-screen NOT_TOUCHABLE window, so the
 * app underneath keeps every touch. Particles fall once (no flashing); with reduced motion they
 * are drawn once, still.
 */
class ConfettiView(context: Context, private val animate: Boolean) : View(context) {
    private data class P(val x: Float, val y0: Float, val speed: Float, val size: Float, val spin: Float, val color: Int)

    private val colors = intArrayOf(
        SaarthiOverlayTheme.HIGHLIGHT_GOLD, 0xFF4CAF50.toInt(), 0xFF2196F3.toInt(),
        0xFFE91E63.toInt(), 0xFFFF9800.toInt(), 0xFF9C27B0.toInt(),
    )
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var particles: List<P> = emptyList()
    private var t = 0f
    private var animator: ValueAnimator? = null
    private val rect = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val rnd = Random(w * 31 + h)
        val d = resources.displayMetrics.density
        particles = List(PARTICLES) {
            P(
                x = rnd.nextFloat() * w,
                y0 = if (animate) -rnd.nextFloat() * h * 0.6f else rnd.nextFloat() * h * 0.45f,
                speed = h * (0.55f + rnd.nextFloat() * 0.6f),
                size = (5f + rnd.nextFloat() * 6f) * d,
                spin = rnd.nextFloat() * 360f,
                color = colors[rnd.nextInt(colors.size)],
            )
        }
        if (animate && animator == null) {
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = FALL_MS
                interpolator = LinearInterpolator()
                addUpdateListener { t = it.animatedValue as Float; invalidate() }
                start()
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val fade = if (animate) (1f - ((t - 0.75f) / 0.25f).coerceIn(0f, 1f)) else 0.9f
        for (p in particles) {
            val y = p.y0 + p.speed * t
            if (y < -p.size || y > height + p.size) continue
            paint.color = p.color
            paint.alpha = (255 * fade).toInt()
            canvas.save()
            canvas.rotate(p.spin + 360f * t, p.x, y)
            rect.set(p.x - p.size / 2f, y - p.size / 4f, p.x + p.size / 2f, y + p.size / 4f)
            canvas.drawRect(rect, paint)
            canvas.restore()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    companion object {
        /** Within the 60–100 particle range of the brief. */
        const val PARTICLES = 80
        const val FALL_MS = 2600L
    }
}

/** A simple smiling face, drawn with vectors on a canvas. */
private class SmileView(context: Context) : View(context) {
    private val face = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SaarthiOverlayTheme.HIGHLIGHT_GOLD }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = SaarthiOverlayTheme.INK_DARK
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val eye = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SaarthiOverlayTheme.INK_DARK }
    private val arc = RectF()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        val r = minOf(width, height) / 2f
        val cx = width / 2f
        val cy = height / 2f
        canvas.drawCircle(cx, cy, r, face)
        canvas.drawCircle(cx - r * 0.35f, cy - r * 0.2f, r * 0.1f, eye)
        canvas.drawCircle(cx + r * 0.35f, cy - r * 0.2f, r * 0.1f, eye)
        ink.strokeWidth = r * 0.1f
        arc.set(cx - r * 0.5f, cy - r * 0.35f, cx + r * 0.5f, cy + r * 0.5f)
        canvas.drawArc(arc, 20f, 140f, false, ink)
    }
}

/**
 * The touchable part of the celebration: smile, message and two buttons. Small and centred; it
 * is the only celebration surface that takes touches.
 */
class CelebrationPanel(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val palette = OverlayColors.of(context)
    private val message = TextView(context)
    private val doneButton = Button(context)
    private val againButton = Button(context)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val pad = (20 * density).toInt()
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            cornerRadius = 24 * density
            setColor(palette.cardBg)
            setStroke((1 * density).toInt().coerceAtLeast(1), palette.cardBorder)
        }
        elevation = 8 * density

        val size = (72 * density).toInt()
        addView(SmileView(context), LayoutParams(size, size))
        message.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setTextColor(palette.ink)
            gravity = Gravity.CENTER
            setPadding(0, (12 * density).toInt(), 0, (16 * density).toInt())
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_NONE
        }
        addView(message, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        for (b in listOf(againButton, doneButton)) {
            val primary = b === doneButton
            b.isAllCaps = false
            b.setTextColor(if (primary) palette.primaryFg else palette.tonalFg)
            b.background = GradientDrawable().apply {
                cornerRadius = 24 * density
                setColor(if (primary) palette.primaryBg else palette.tonalBg)
            }
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            b.minHeight = (48 * density).toInt()
            b.minimumHeight = (48 * density).toInt()
            row.addView(b, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (4 * density).toInt()
                marginEnd = (4 * density).toInt()
            })
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun bind(text: String, lang: String, onDone: () -> Unit, onShowAgain: () -> Unit) {
        message.text = text
        doneButton.text = CelebrationText.doneLabel(lang)
        againButton.text = CelebrationText.showAgainLabel(lang)
        doneButton.setOnClickListener { onDone() }
        againButton.setOnClickListener { onShowAgain() }
        message.setOnClickListener { onDone() }
    }

    /** TalkBack hears the message once, when the panel appears. */
    fun announceOnce(text: String) {
        announceForAccessibility(text)
    }
}
