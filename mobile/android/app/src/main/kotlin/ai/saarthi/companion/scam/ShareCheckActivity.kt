package ai.saarthi.companion.scam

import ai.saarthi.companion.CompanionEventPoster
import ai.saarthi.companion.ConsentKey
import ai.saarthi.companion.ConsentStore
import ai.saarthi.companion.PrefsFamilyLink
import ai.saarthi.companion.TemplateLines
import ai.saarthi.net.BackendConfig
import ai.saarthi.safety.SafetyConfigCache
import ai.saarthi.voice.TtsSpeaker
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import java.util.concurrent.Executors

/**
 * S6: "Check this message" share target (ACTION_SEND text/plain). Works with scam_read_messages
 * OFF because the senior chose to share this one message. The shared text is checked in memory,
 * never stored or logged; only redacted text can reach tier 2.
 */
class ShareCheckActivity : Activity() {

    private val worker = Executors.newSingleThreadExecutor()
    private var tts: TtsSpeaker? = null
    private lateinit var lines: TemplateLines
    private lateinit var body: TextView
    private lateinit var buttons: LinearLayout
    private val lang: String by lazy { TemplateLines.normalize(Locale.getDefault().language) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent?.takeIf { it.action == Intent.ACTION_SEND && it.type == "text/plain" }
            ?.getStringExtra(Intent.EXTRA_TEXT)?.take(MAX_CHARS)
        if (text.isNullOrBlank()) {
            finish()
            return
        }
        lines = TemplateLines.get(this)
        tts = TtsSpeaker(this).also { it.init() }
        buildUi()
        body.text = lines.text("scam.share.checking", lang)
        // Recreated after a config change the manifest does not cover: show the result again,
        // but the family was already told about this share.
        val firstRun = savedInstanceState == null
        worker.execute {
            val warning = runCatching { shareShield(applicationContext).onMessageText(text, MessageSource.SHARE, lang) }.getOrNull()
            if (firstRun) warning?.let { w -> runCatching { poster(applicationContext).post(w.event) } }
            runOnUiThread { if (!isFinishing) showResult(warning) }
        }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        tts?.shutdown()
        super.onDestroy()
    }

    private fun buildUi() {
        val pad = (PAD_DP * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        body = TextView(this).apply { textSize = BODY_SP }
        buttons = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        root.addView(buttons)
        setContentView(root)
    }

    private fun showResult(w: ScamWarning?) {
        val family = PrefsFamilyLink.get(this)
        val line = if (w == null) lines.text("scam.share.safe", lang) else lines.text(w.lineKey, lang)
        // A safe result must not be titled "Possible scam" (device run 2026-12-10).
        title = if (w == null) getString(ai.saarthi.R.string.share_check_label) else lines.text("scam.banner.title", lang)
        body.text = line
        tts?.speak(line, Locale(lang, "IN"))
        buttons.removeAllViews()
        val phone = family.familyPhone()
        if (w != null && FollowUp.CALL_FAMILY in w.followUps && phone != null) {
            val name = family.familyName()
            addButton(if (name != null) lines.text("scam.button.call_family", lang, mapOf("family" to name)) else phone) {
                DialFollowUp.open(this, phone)
                finish()
            }
        }
        if (w != null) {
            addButton(lines.text("scam.button.helpline", lang)) {
                DialFollowUp.open(this, ScamShield.HELPLINE)
                finish()
            }
        }
        addButton(lines.text("scam.button.dismiss", lang)) { finish() }
    }

    private fun addButton(label: String, onTap: () -> Unit) {
        buttons.addView(Button(this).apply {
            text = label
            textSize = BODY_SP
            isAllCaps = false
            setOnClickListener { onTap() }
        })
    }

    companion object {
        private const val MAX_CHARS = 2000
        private const val PAD_DP = 24
        private const val BODY_SP = 20f

        @Volatile private var shield: ScamShield? = null

        /** One process-wide shield for shares, so revoke hooks are not registered per share. */
        private fun shareShield(context: Context): ScamShield = shield ?: synchronized(this) {
            shield ?: run {
                val family = PrefsFamilyLink.get(context)
                ScamShield(
                    consent = ConsentStore.get(context),
                    callActive = { CallSignal.forContext(context).isCallActive() },
                    remote = RemoteAccessTracker(packages = { SafetyConfigCache.remoteAccessPackages }),
                    tier2 = ScamCheckClient(baseUrl = { BackendConfig.baseUrl }, jwt = { BackendConfig.deviceJwt }),
                    familyCallable = { family.familyPhone() != null },
                )
            }.also { shield = it }
        }

        private fun poster(context: Context): CompanionEventPoster {
            val consent = ConsentStore.get(context)
            return CompanionEventPoster(
                baseUrl = { BackendConfig.baseUrl },
                jwt = { BackendConfig.deviceJwt },
                family = PrefsFamilyLink.get(context),
                shareWithFamilyOn = { consent.isOn(ConsentKey.SHARE_WITH_FAMILY) },
            )
        }
    }
}
