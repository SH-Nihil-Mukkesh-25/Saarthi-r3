package ai.saarthi.companion.med

import ai.saarthi.companion.TemplateLines
import ai.saarthi.voice.TtsSpeaker
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The reminder card: the family's label, the dose time, and two large buttons, Taken and Later.
 * Opens over the lock screen from the full-screen intent. Speaks only with the existing
 * [TtsSpeaker] and only when the reminder was not quiet. All words come from [TemplateLines].
 */
class MedReminderActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var doseId: String? = null
    /** Set while this card handles Taken/Later itself, so its own Dismiss does not cut the reply short. */
    @Volatile private var answering = false
    private var speaker: TtsSpeaker? = null
    private lateinit var lines: TemplateLines
    private lateinit var lang: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockScreen()
        lines = TemplateLines.get(this)
        lang = MedRuntime.language(this)
        current = WeakReference(this)
        bind(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        bind(intent)
    }

    override fun onDestroy() {
        if (current?.get() === this) current = null
        speaker?.shutdown()
        speaker = null
        super.onDestroy()
    }

    private fun bind(intent: Intent) {
        val id = intent.getStringExtra(EXTRA_DOSE_ID)
        val controller = MedRuntime.get(this)
        val dose = controller.doses().firstOrNull { it.id == id && it.state.isOpen }
        val reminder = dose?.let { d -> controller.reminders().firstOrNull { it.id == d.reminderId } }
        if (dose == null || reminder == null) {
            finish()
            return
        }
        doseId = dose.id
        setContentView(layout(reminder.label, dose.time))
        val quietNow = MedRuntime.policy(this).context().quiet
        if (intent.getBooleanExtra(EXTRA_SPEAK, false) && !quietNow) {
            say(lines.text("med.say.due", lang, mapOf("label" to reminder.label)))
        }
    }

    private fun answer(taken: Boolean) {
        val id = doseId ?: return
        answering = true
        io.execute {
            val runtime = MedRuntime.get(this)
            val result = if (taken) runtime.taken(id) else runtime.later(id)
            val line = when (result.feedback) {
                Feedback.TAKEN -> lines.text("med.say.taken", lang)
                Feedback.SNOOZED -> lines.text("med.say.snoozed", lang, mapOf("minutes" to MedRuntime.snoozeMinutes().toString()))
                Feedback.SNOOZE_LIMIT -> lines.text("med.say.snooze_limit", lang)
                Feedback.NOT_OPEN, null -> null
            }
            main.post {
                line?.let(::say)
                main.postDelayed({ finish() }, if (line == null) 0L else CLOSE_AFTER_SPEECH_MS)
            }
        }
    }

    /** One speaker per card; a line asked for before the engine is ready is queued by TtsSpeaker. */
    private fun say(text: String) {
        val tts = speaker ?: TtsSpeaker(this).also { speaker = it; it.init() }
        tts.speak(text, locale())
    }

    private fun locale(): Locale = when (TemplateLines.normalize(lang)) {
        "ta" -> Locale("ta", "IN")
        "hi" -> Locale("hi", "IN")
        else -> Locale("en", "IN")
    }

    private fun layout(label: String, time: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(Color.WHITE)
        val pad = dp(24)
        setPadding(pad, pad, pad, pad)
        addView(text(lines.text("med.card.title", lang), 26f, Color.DKGRAY, bold = false))
        addView(text(label, 40f, Color.BLACK, bold = true))
        addView(text(lines.text("med.card.time", lang, mapOf("time" to time)), 24f, Color.DKGRAY, bold = false))
        addView(button(lines.text("med.card.taken", lang), Color.rgb(0x1B, 0x5E, 0x20)) { answer(taken = true) })
        addView(button(lines.text("med.card.later", lang), Color.rgb(0x42, 0x42, 0x42)) { answer(taken = false) })
    }

    private fun text(value: String, sp: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = value
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.DEFAULT_BOLD
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(16) }
    }

    private fun button(value: String, color: Int, onTap: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        setTextColor(Color.WHITE)
        setBackgroundColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
        minHeight = dp(96)
        setOnClickListener {
            isEnabled = false
            onTap()
        }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(20) }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    @Suppress("DEPRECATION")
    private fun showOverLockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    companion object {
        const val EXTRA_DOSE_ID = "dose_id"
        const val EXTRA_SPEAK = "speak"
        private const val CLOSE_AFTER_SPEECH_MS = 2_500L
        private val io = Executors.newSingleThreadExecutor()

        @Volatile private var current: WeakReference<MedReminderActivity>? = null

        /** Closes the card when its dose was answered elsewhere (notification action, next dose). */
        fun closeIfShowing(doseId: String) {
            val activity = current?.get() ?: return
            activity.main.post { if (activity.doseId == doseId && !activity.answering) activity.finish() }
        }
    }
}
