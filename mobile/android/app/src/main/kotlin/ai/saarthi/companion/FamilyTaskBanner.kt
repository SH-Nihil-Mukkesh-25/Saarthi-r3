package ai.saarthi.companion

import ai.saarthi.MainActivity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** A38: the "a family lesson is waiting" banner over other apps. */
interface TaskBanner {
    data class Text(val title: String, val line: String, val open: String, val later: String)

    /** False when it cannot show (no overlay permission). */
    fun show(text: Text): Boolean

    fun hide()
}

/**
 * The banner as an app overlay (the overlay permission Saarthi already holds for its bubble).
 * Open brings Saarthi to the front, where the usual invite asks yes or no; Later only closes the
 * banner. It never touches other apps and closes by itself after [EXPIRY_MS].
 */
class OverlayTaskBanner(private val app: Context) : TaskBanner {
    private val main = Handler(Looper.getMainLooper())
    private val windowManager = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: View? = null
    private val expire = Runnable { hide() }

    override fun show(text: TaskBanner.Text): Boolean {
        if (!Settings.canDrawOverlays(app)) return false
        main.post {
            removeView()
            view = card(text).also { windowManager.addView(it, params()) }
            main.removeCallbacks(expire)
            main.postDelayed(expire, EXPIRY_MS)
        }
        return true
    }

    override fun hide() {
        main.post {
            main.removeCallbacks(expire)
            removeView()
        }
    }

    private fun removeView() {
        view?.let { runCatching { windowManager.removeView(it) } }
        view = null
    }

    private fun openSaarthi() {
        hide()
        val intent = Intent(app, MainActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
        )
        runCatching { app.startActivity(intent) }
    }

    private fun card(text: TaskBanner.Text): View {
        val dp = app.resources.displayMetrics.density
        val pad = (16 * dp).toInt()
        return LinearLayout(app).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                cornerRadius = 20 * dp
                setColor(Color.rgb(0x2B, 0x27, 0x24))
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            addView(label(text.title, 18f, bold = true))
            addView(label(text.line, 20f, bold = false))
            val row = LinearLayout(app).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(button(text.later, dp) { hide() })
            row.addView(button(text.open, dp) { openSaarthi() })
            addView(row)
        }
    }

    private fun label(value: String, sp: Float, bold: Boolean) = TextView(app).apply {
        text = value
        textSize = sp
        setTextColor(Color.WHITE)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun button(value: String, dp: Float, onTap: () -> Unit) = Button(app).apply {
        text = value
        textSize = 20f
        isAllCaps = false
        minHeight = (56 * dp).toInt()
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        setOnClickListener { onTap() }
    }

    private fun params() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP
        y = (48 * app.resources.displayMetrics.density).toInt()
    }

    companion object {
        const val EXPIRY_MS = 10 * 60 * 1000L
    }
}
