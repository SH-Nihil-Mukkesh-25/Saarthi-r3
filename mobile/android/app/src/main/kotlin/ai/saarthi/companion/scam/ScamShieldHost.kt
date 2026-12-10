package ai.saarthi.companion.scam

import ai.saarthi.companion.CompanionEventPoster
import ai.saarthi.companion.ConsentKey
import ai.saarthi.companion.ConsentStore
import ai.saarthi.companion.PrefsFamilyLink
import ai.saarthi.companion.TemplateLines
import ai.saarthi.net.BackendConfig
import ai.saarthi.safety.SafetyConfigCache
import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Always-on Scam Shield wiring for the accessibility service. The service only calls [onEvent]
 * (before its own session check) and [shutdown]. Text is read only for allowlisted notification
 * events with scam_read_messages ON, handed to a background thread as a String, and never logged.
 */
class ScamShieldHost(
    private val service: AccessibilityService,
    private val speak: (text: String) -> Unit,
    private val language: () -> String,
) {
    private val main = Handler(Looper.getMainLooper())
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val consent = ConsentStore.get(service)
    private val family = PrefsFamilyLink.get(service)
    private val remote = RemoteAccessTracker(packages = { SafetyConfigCache.remoteAccessPackages })
    private val banner = ScamBannerOverlay(service)
    private val allowlist: Set<String> by lazy { NotificationIntake.defaultAllowlist(service) }
    private val intake = NotificationIntake(allowlist = { allowlist }, consentOn = { consent.isOn(ConsentKey.SCAM_READ_MESSAGES) })
    private val poster = CompanionEventPoster(
        baseUrl = { BackendConfig.baseUrl },
        jwt = { BackendConfig.deviceJwt },
        family = family,
        shareWithFamilyOn = { consent.isOn(ConsentKey.SHARE_WITH_FAMILY) },
    )
    val shield = ScamShield(
        consent = consent,
        callActive = { CallSignal.forContext(service).isCallActive() },
        remote = remote,
        tier2 = ScamCheckClient(baseUrl = { BackendConfig.baseUrl }, jwt = { BackendConfig.deviceJwt }),
        familyCallable = { family.familyPhone() != null },
    )

    init {
        consent.onRevoke(ConsentKey.SCAM_READ_MESSAGES) { main.post { banner.hide() } }
    }

    fun onEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString() ?: return
        when (event.eventType) {
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> {
                val text = intake.accept(pkg) { event.text.toList() } ?: return
                val source = NotificationIntake.sourceFor(pkg)
                val lang = language()
                submit { shield.onMessageText(text, source, lang) }
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                if (pkg == service.packageName) return
                remote.onForegroundPackage(pkg)
                submit { shield.onContextChanged() }
            }
        }
    }

    fun shutdown() {
        main.post { banner.hide() }
        worker.shutdownNow()
    }

    private fun submit(check: () -> ScamWarning?) {
        if (worker.isShutdown) return
        worker.execute {
            val warning = runCatching(check).getOrNull() ?: return@execute
            main.post { present(warning) }
            runCatching { poster.post(warning.event) }
        }
    }

    private fun present(w: ScamWarning) {
        val lines = TemplateLines.get(service)
        val lang = language()
        val name = family.familyName() ?: ""
        val phone = family.familyPhone()
        val followUpKey = if (FollowUp.CALL_FAMILY in w.followUps && name.isNotEmpty()) {
            "scam.followup.call_family"
        } else {
            "scam.followup.helpline"
        }
        val line = lines.text(w.lineKey, lang)
        speak("$line ${lines.text(followUpKey, lang, mapOf("family" to name))}")
        val actions = buildList {
            if (FollowUp.CALL_FAMILY in w.followUps && phone != null) {
                val label = if (name.isNotEmpty()) lines.text("scam.button.call_family", lang, mapOf("family" to name)) else phone
                add(ScamBannerOverlay.Action(label) { banner.hide(); DialFollowUp.open(service, phone) })
            }
            add(ScamBannerOverlay.Action(lines.text("scam.button.helpline", lang)) {
                banner.hide()
                DialFollowUp.open(service, ScamShield.HELPLINE)
            })
            add(ScamBannerOverlay.Action(lines.text("scam.button.dismiss", lang)) { banner.hide() })
        }
        banner.show(lines.text("scam.banner.title", lang), line, w.severity == ShieldSeverity.HIGH, actions)
    }
}
