package ai.saarthi.companion

import ai.saarthi.companion.med.MedBridge
import ai.saarthi.companion.med.MedQuestionRouter
import ai.saarthi.companion.med.MedRuntime
import ai.saarthi.companion.med.RedFlagDetector
import ai.saarthi.companion.med.RedFlagRules
import ai.saarthi.companion.memory.AliasSeeds
import ai.saarthi.companion.memory.MemoryBridge
import ai.saarthi.companion.memory.MemoryNormalizer
import ai.saarthi.companion.memory.MemoryShareRuntime
import ai.saarthi.companion.memory.MemoryStore
import ai.saarthi.companion.memory.SqliteMemoryRepository
import ai.saarthi.companion.scam.DialFollowUp
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.time.ZoneId

/**
 * F7 bridge logic for MethodChannel("saarthi/companion"). Plain maps in, plain values out, so it
 * can be tested without Flutter. Refuses unknown consent keys, sources and non-boolean values.
 */
class CompanionBridgeLogic(
    private val consent: ConsentStore,
    private val lines: TemplateLines,
    private val setFamily: (familyId: String?, name: String?, phone: String?) -> Unit,
    private val clearFamily: () -> Unit = {},
    private val memory: MemoryBridge? = null,
    private val med: MedBridge? = null,
    private val taskBanner: TaskBanner? = null,
    /** Maga port M1: something memory stores changed; the family copy re-syncs if shared. */
    private val onMemoryChanged: () -> Unit = {},
    /** Maga port M1: memory_family_share turned on or off. */
    private val onMemoryShareConsent: (Boolean) -> Unit = {},
) {
    fun handle(method: String, args: Map<String, Any?>): Any? = when (method) {
        "getConsents" -> ConsentKey.values().associate { it.wire to consent.isOn(it) }
        "setConsent" -> setConsent(args)
        "getDisclosure" -> ConsentKey.fromWire(args["key"] as? String ?: "")
            ?.let { lines.text("consent.${it.wire}.disclosure", args["lang"] as? String ?: "en") }
            ?.takeIf { it.isNotEmpty() }
        "getLine" -> lines.text(
            args["key"] as? String ?: "",
            args["lang"] as? String ?: "en",
            (args["vars"] as? Map<*, *>).orEmpty().entries
                .mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }.toMap(),
        ).takeIf { it.isNotEmpty() }
        "clearFamilyLink" -> {
            clearFamily()
            true
        }
        "setFamilyLink" -> {
            setFamily(args["familyId"] as? String, args["name"] as? String, args["phone"] as? String)
            true
        }
        "family.showTaskBanner" -> taskBanner?.let { showBanner(it, args) } ?: NOT_IMPLEMENTED
        "family.hideTaskBanner" -> taskBanner?.let { it.hide(); true } ?: NOT_IMPLEMENTED
        else -> if (method.startsWith("med.")) medCall(method, args) else memoryCall(method, args)
    }

    private fun showBanner(banner: TaskBanner, args: Map<String, Any?>): Boolean {
        val line = (args["line"] as? String)?.trim().orEmpty()
        if (line.isEmpty()) return false
        return banner.show(
            TaskBanner.Text(
                title = args["title"] as? String ?: "Saarthi",
                line = line,
                open = args["open"] as? String ?: "Open",
                later = args["later"] as? String ?: "Later",
            ),
        )
    }

    private fun medCall(method: String, args: Map<String, Any?>): Any? {
        val value = med?.handle(method, args) ?: return NOT_IMPLEMENTED
        return if (value === MedBridge.UNKNOWN) NOT_IMPLEMENTED else value
    }

    private fun memoryCall(method: String, args: Map<String, Any?>): Any? {
        if (memory == null || !method.startsWith("memory.")) return NOT_IMPLEMENTED
        val value = memory.handle(method, args)
        if (value === MemoryBridge.UNKNOWN) return NOT_IMPLEMENTED
        if (method in MEMORY_WRITES) onMemoryChanged()
        return value
    }

    private fun setConsent(args: Map<String, Any?>): Boolean {
        val key = ConsentKey.fromWire(args["key"] as? String ?: "") ?: return false
        val on = args["on"] as? Boolean ?: return false
        val source = ConsentSource.fromWire(args["source"] as? String ?: "") ?: return false
        consent.set(key, on, source)
        // Revoking memory deletes everything memory stored, at once.
        if (key == ConsentKey.MEMORY_SAVE && !on) {
            memory?.wipe()
            onMemoryChanged() // an empty snapshot: the family copy goes too
        }
        if (key == ConsentKey.MEMORY_FAMILY_SHARE) onMemoryShareConsent(on)
        return true
    }

    companion object {
        /** Sentinel: the method is not part of this channel. */
        val NOT_IMPLEMENTED = Any()
        private val MEMORY_WRITES = setOf("memory.savePerson", "memory.saveFamilyNumber", "memory.saveItem", "memory.forget")
    }
}

object CompanionBridge {
    const val CHANNEL = "saarthi/companion"

    fun register(engine: FlutterEngine, context: Context) {
        val app = context.applicationContext
        val link = PrefsFamilyLink.get(app)
        val consent = ConsentStore.get(app)
        val memoryStore = MemoryStore(
            repo = SqliteMemoryRepository(app),
            consentOn = { consent.isOn(ConsentKey.MEMORY_SAVE) },
            aliasesFor = AliasSeeds::aliasesFor,
            normalize = MemoryNormalizer::normalize,
        )
        // C05: people saved before search existed get their facts indexed once (cheap: a few rows).
        runCatching { memoryStore.reindex() }
        val share = MemoryShareRuntime.build(memoryStore, consent, link)
        val logic = CompanionBridgeLogic(
            consent,
            TemplateLines.get(app),
            // A null field keeps what the phone already has; clearFamilyLink forgets everything.
            setFamily = { id, name, phone ->
                link.set(id ?: link.familyId(), name ?: link.familyName(), phone ?: link.familyPhone())
            },
            clearFamily = { link.clear() },
            memory = MemoryBridge(
                memoryStore,
                dial = { phone -> openDialer(app, phone) },
                familyName = { link.familyName() },
            ),
            med = medBridge(app, link, consent),
            taskBanner = OverlayTaskBanner(app),
            onMemoryChanged = { MemoryShareRuntime.sync(share) },
            onMemoryShareConsent = { on -> MemoryShareRuntime.consent(share, on) },
        )
        MemoryShareRuntime.sync(share) // catch up on anything a failed send left behind
        // App start: the outbox binds its consent revoke hooks, reminders catch up and re-arm.
        CompanionOutbox.get(app)
        MedRuntime.resume(app)
        MethodChannel(engine.dartExecutor.binaryMessenger, CHANNEL).setMethodCallHandler { call, result ->
            @Suppress("UNCHECKED_CAST")
            val args = (call.arguments as? Map<String, Any?>) ?: emptyMap()
            val value = runCatching { logic.handle(call.method, args) }
            when {
                value.isFailure -> result.error("companion_error", call.method, null)
                value.getOrNull() === CompanionBridgeLogic.NOT_IMPLEMENTED -> result.notImplemented()
                else -> result.success(value.getOrNull())
            }
        }
    }

    private fun medBridge(app: Context, link: PrefsFamilyLink, consent: ConsentStore): MedBridge {
        val controller = MedRuntime.get(app)
        val lines = TemplateLines.get(app)
        return MedBridge(
            controller = controller,
            router = {
                MedQuestionRouter(
                    redFlags = RedFlagDetector(RedFlagRules.get(app)),
                    lines = lines,
                    reminders = controller::reminders,
                    doses = controller::doses,
                    familyName = { link.familyName()?.takeIf { link.familyPhone() != null } },
                    clock = System::currentTimeMillis,
                    zone = ZoneId::systemDefault,
                )
            },
            lines = lines,
            dial = { number -> DialFollowUp.open(app, number) },
            familyPhone = { link.familyPhone() },
            emergencySharingOn = { consent.isOn(ConsentKey.EMERGENCY_SHARING) },
            emit = { CompanionOutbox.enqueue(app, it) },
            flush = { CompanionOutbox.kick(app) },
            status = { mapOf("wakeMechanism" to MedRuntime.lastWakeMechanism()?.name?.lowercase()) },
            exactAlarms = { exactAlarmsAllowed(app) },
            askExactAlarms = { openExactAlarmSettings(app) },
        )
    }

    /** Android 12+: without "Alarms & reminders" a medicine reminder may ring up to an hour late. */
    private fun exactAlarmsAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** Opens this app's "Alarms & reminders" switch. The senior or family turns it on. */
    private fun openExactAlarmSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    /** Opens the dialer with the number filled in. The senior presses call; we never do. */
    private fun openDialer(context: Context, phone: String): Boolean {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent) }.isSuccess
    }
}
