package ai.saarthi.bridge

import ai.saarthi.accessibility.SaarthiAccessibilityService
import ai.saarthi.device.DeviceContextProvider
import ai.saarthi.memory.LocalTaskMatcher
import ai.saarthi.memory.MemoryPackStore
import ai.saarthi.net.BackendClient
import ai.saarthi.net.BackendConfig
import ai.saarthi.overlay.AssistantUiState
import ai.saarthi.overlay.FloatingOverlayService
import ai.saarthi.resolve.AppLaunchHelper
import ai.saarthi.resolve.SafeIntentShortcuts
import ai.saarthi.safety.SafetyGuard
import ai.saarthi.session.SessionCoordinator
import ai.saarthi.voice.OfflinePromptPlayer
import ai.saarthi.voice.TtsSpeaker
import ai.saarthi.voice.StreamingTranscriber
import ai.saarthi.voice.VoiceClipRecorder
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * SaarthiHostApiImpl — bridges Flutter UI to Android Accessibility,
 * FloatingOverlayService, and system settings screens.
 */
class SaarthiHostApiImpl(
    private val context: Context,
    private val coordinator: SessionCoordinator,
) {
    companion object {
        const val CHANNEL = "ai.saarthi/host"
    }

    private val ttsSpeaker: TtsSpeaker by lazy { TtsSpeaker(context).also { it.init() } }
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    @Volatile
    private var activeRecorder: VoiceClipRecorder? = null

    private var channel: MethodChannel? = null
    private var lastLevelSentAt = 0L

    /** Forwards the recorder's mic level to Flutter (Listening waveform), at most ~20 Hz. */
    private fun sendVoiceLevel(level: Float) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastLevelSentAt < 50L) return
        lastLevelSentAt = now
        mainHandler.post { channel?.invokeMethod("onVoiceLevel", level.toDouble()) }
    }

    fun register(engine: FlutterEngine) {
        val ch = MethodChannel(engine.dartExecutor.binaryMessenger, CHANNEL)
        channel = ch
        ch.setMethodCallHandler { call, result ->
            when (call.method) {
                "startGuidance" -> {
                    val rawSteps = call.argument<List<Map<String, Any?>>>("steps") ?: emptyList()
                    val stepsJson = JSONArray(rawSteps.map { mapToJson(it) }).toString()
                    val language = call.argument<String>("language") ?: "en"
                    val completionText = call.argument<String>("completionText") ?: ""
                    val targetPkg = call.argument<String>("package")
                    val settingsAction = call.argument<String>("settingsAction")
                    val launchOnStart = call.argument<Boolean>("launchTargetOnStart") ?: false
                    val liveAgentMode = call.argument<Boolean>("liveAgentMode") ?: false
                    val backendUrl = call.argument<String>("backendUrl")
                    val sessionId = call.argument<String>("sessionId")
                    val deviceJwt = call.argument<String>("deviceJwt")
                    val eventSeq = call.argument<Int>("eventSeq") ?: 0
                    val goalPostJson = call.argument<Map<String, Any?>>("goalPost")?.let { mapToJson(it).toString() }
                    val appVersionRangeJson = call.argument<Map<String, Any?>>("appVersionRange")?.let { mapToJson(it).toString() }

                    val resolvedIntent = when {
                        !settingsAction.isNullOrBlank() -> resolveSettingsIntent(settingsAction)
                        !targetPkg.isNullOrBlank() -> resolveLaunchIntent(targetPkg)
                        else -> null
                    }
                    val effectivePkg = targetPkg ?: if (!settingsAction.isNullOrBlank()) "com.android.settings" else null
                    val launched = resolvedIntent != null

                    // U15: remember what is being guided (short label only) for History / Learn.
                    ai.saarthi.history.TaskOutcomeLog.beginSession(
                        context,
                        label = call.argument<String>("taskLabel"),
                        taskId = call.argument<String>("taskId"),
                        packageName = effectivePkg,
                    )

                    val a11y = SaarthiAccessibilityService.instance
                    if (a11y != null) {
                        // Pop up the bottom guide bar synchronously BEFORE switching activities
                        // so the bar appears the exact instant a query starts.
                        a11y.startGuidance(
                            stepsJson = stepsJson,
                            language = language,
                            completionText = completionText,
                            backendUrl = backendUrl,
                            sessionId = sessionId,
                            deviceJwt = deviceJwt,
                            eventSeq = eventSeq,
                            targetPackage = effectivePkg,
                            launchTargetOnStart = launched,
                            liveAgentMode = liveAgentMode,
                            goalPostJson = goalPostJson,
                            appVersionRangeJson = appVersionRangeJson,
                        )
                        FloatingOverlayService.syncGuidanceNotification(context)
                    } else {
                        FloatingOverlayService.startGuidance(
                            context = context,
                            stepsJson = stepsJson,
                            language = language,
                            completionText = completionText,
                            backendUrl = backendUrl,
                            sessionId = sessionId,
                            deviceJwt = deviceJwt,
                            eventSeq = eventSeq,
                            targetPackage = effectivePkg,
                            launchTargetOnStart = launched,
                            liveAgentMode = liveAgentMode,
                            goalPostJson = goalPostJson,
                            appVersionRangeJson = appVersionRangeJson,
                        )
                    }

                    if (!effectivePkg.isNullOrBlank()) {
                        if (resolvedIntent != null) {
                            context.startActivity(resolvedIntent)
                        } else if (launchOnStart) {
                            // Offer Play Store listing if the requested app is not installed
                            runCatching {
                                context.startActivity(AppLaunchHelper.buildPlayStoreIntent(effectivePkg))
                            }
                        }
                    } else {
                        // Go to Home Launcher only when no target app package is known
                        val home = Intent(Intent.ACTION_MAIN).apply {
                            addCategory(Intent.CATEGORY_HOME)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        context.startActivity(home)
                    }
                    result.success(true)
                }
                "getInstalledApps" -> {
                    val deviceCtx = DeviceContextProvider.snapshot(context)
                    val list = deviceCtx.apps
                        .filter { it.launchable && it.enabled }
                        .map {
                            mapOf(
                                "label" to it.label,
                                "packageName" to it.packageName,
                                "versionCode" to it.versionCode,
                            )
                        }
                    result.success(list)
                }
                "getDeviceProfile" -> {
                    val oem = DeviceContextProvider.detectOemFamily()
                    val osBuild = android.os.Build.DISPLAY ?: ""
                    result.success(
                        mapOf(
                            "oemFamily" to oem,
                            "osSkin" to DeviceContextProvider.detectOsSkin(oem, osBuild),
                            "uiLocale" to DeviceContextProvider.currentUiLocale(),
                            "osBuild" to osBuild,
                            "deviceModel" to (android.os.Build.MODEL ?: ""),
                            "androidSdk" to android.os.Build.VERSION.SDK_INT,
                        )
                    )
                }
                "getAppVersionCode" -> {
                    val pkg = call.argument<String>("package").orEmpty()
                    val verCode = if (pkg.isBlank()) {
                        0L
                    } else {
                        DeviceContextProvider.getAppVersionCode(context.packageManager, pkg)
                    }
                    result.success(verCode)
                }
                "resolveInstalledApp" -> {
                    val query = call.argument<String>("query").orEmpty()
                    val deviceCtx = DeviceContextProvider.snapshot(context)
                    val matchedApp = deviceCtx.findAppInUtterance(query)
                    if (matchedApp != null) {
                        result.success(
                            mapOf(
                                "packageName" to matchedApp.packageName,
                                "label" to matchedApp.label,
                            )
                        )
                    } else {
                        val settingsAct = DeviceContextProvider.resolveSettingsAction(query, context.packageManager)
                        if (settingsAct != null) {
                            result.success(
                                mapOf(
                                    "packageName" to "com.android.settings",
                                    "label" to "Settings",
                                    "settingsAction" to settingsAct,
                                )
                            )
                        } else {
                            result.success(null)
                        }
                    }
                }
                "showPreparingGuide" -> {
                    val caption = call.argument<String>("caption") ?: "Preparing guide..."
                    val language = call.argument<String>("language") ?: "en"
                    val svc = SaarthiAccessibilityService.instance
                    if (svc != null) {
                        svc.showPreparingBanner(caption = caption, lang = language)
                        result.success(true)
                    } else {
                        result.success(false)
                    }
                }
                "hidePreparingGuide" -> {
                    SaarthiAccessibilityService.instance?.hidePreparingBanner()
                    result.success(true)
                }
                "stopGuidance" -> {
                    // B-04: end the guide explicitly; stopping the service alone no longer does.
                    SaarthiAccessibilityService.instance?.stopGuidance()
                    FloatingOverlayService.stop(context)
                    result.success(true)
                }
                "stopActiveGuidance" -> {
                    // A new request replaces a guide that is still running, so its controls bar
                    // no longer covers the chat box. Returns false when nothing was running.
                    val wasActive = FloatingOverlayService.isGuidanceActive
                    if (wasActive) SaarthiAccessibilityService.instance?.stopGuidance()
                    result.success(wasActive)
                }
                "showFloatingBubble" -> {
                    if (SaarthiAccessibilityService.instance != null || Settings.canDrawOverlays(context)) {
                        FloatingOverlayService.startBubble(context)
                        result.success(true)
                    } else {
                        result.success(false)
                    }
                }
                "hideFloatingBubble" -> {
                    // U17: Saarthi is in front. Hide the orb but keep any running guide (B-04).
                    SaarthiAccessibilityService.instance?.refreshOrb(saarthiInFront = true)
                    if (!FloatingOverlayService.isGuidanceActive &&
                        SaarthiAccessibilityService.instance?.isSessionActive != true
                    ) {
                        FloatingOverlayService.stop(context)
                    }
                    result.success(true)
                }
                "getPermissionsStatus" -> {
                    val a11yEnabled = SaarthiAccessibilityService.instance != null
                    val overlayEnabled = Settings.canDrawOverlays(context)
                    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                    val batteryExempt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        pm.isIgnoringBatteryOptimizations(context.packageName)
                    } else true
                    result.success(
                        mapOf(
                            "accessibility" to a11yEnabled,
                            "overlay" to overlayEnabled,
                            "batteryOptimization" to batteryExempt,
                        )
                    )
                }
                "openAccessibilitySettings" -> {
                    context.startActivity(
                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                    )
                    result.success(null)
                }
                "openOverlaySettings" -> {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}"),
                    ).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
                    context.startActivity(intent)
                    result.success(null)
                }
                "openBatteryOptimizationSettings" -> {
                    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(intent)
                    result.success(null)
                }
                "launchPackage" -> {
                    val pkg = call.argument<String>("package")
                    val userRequest = call.argument<String>("userRequest")
                    result.success(if (!pkg.isNullOrBlank()) launchPackage(pkg, userRequest) else false)
                }
                "applySettings" -> {
                    val smartSight = call.argument<Boolean>("smartSight") ?: false
                    val rate = (call.argument<Double>("speechRate") ?: 0.85).toFloat()
                    ai.saarthi.settings.NativeSettings.save(context, smartSight, rate)
                    ai.saarthi.settings.NativeSettings.saveOrbAlwaysAvailable(
                        context,
                        call.argument<Boolean>("orbAlwaysAvailable") ?: false,
                    )
                    ai.saarthi.settings.NativeSettings.saveNaturalVoice(
                        context,
                        call.argument<Boolean>("naturalVoice")
                            ?: ai.saarthi.settings.NativeSettings.DEFAULT_NATURAL_VOICE,
                    )
                    ai.saarthi.settings.NativeSettings.saveVoice(
                        context,
                        call.argument<String>("voice") ?: ai.saarthi.voice.NeuralVoicePlayer.DEFAULT_VOICE,
                    )
                    ai.saarthi.settings.NativeSettings.saveStopWhenISpeak(
                        context,
                        call.argument<Boolean>("stopWhenISpeak")
                            ?: ai.saarthi.settings.NativeSettings.DEFAULT_STOP_WHEN_I_SPEAK,
                    )
                    SaarthiAccessibilityService.instance?.applyUserSettings(smartSight, rate)
                    if (!smartSight) {
                        val store = ai.saarthi.perception.ocr.OcrModelStore.create(
                            context,
                            ai.saarthi.BuildConfig.OCR_MODEL_BASE_URL,
                        )
                        ai.saarthi.perception.ocr.OcrModelDownloadScheduler.cancelAndClear(context, store)
                    }
                    ttsSpeaker.setRate(rate)
                    result.success(true)
                }
                "applyCloudVisionConsent" -> {
                    // Visual intelligence Phase 3: separate from Smart sight; nothing else changes here.
                    ai.saarthi.settings.NativeSettings.saveCloudVisionConsent(
                        context,
                        granted = call.argument<Boolean>("granted") ?: false,
                        disclosureVersion = call.argument<String>("disclosureVersion"),
                        serverEnabled = call.argument<Boolean>("serverEnabled") ?: false,
                    )
                    result.success(true)
                }
                "getOcrModelStatus" -> {
                    val lang = call.argument<String>("language") ?: "en"
                    val scripts = ai.saarthi.perception.ocr.OcrScriptRouter.scriptsForLanguage(lang)
                    val store = ai.saarthi.perception.ocr.OcrModelStore.create(
                        context,
                        ai.saarthi.BuildConfig.OCR_MODEL_BASE_URL,
                    )
                    val snap = store.status(scripts)
                    result.success(
                        mapOf(
                            "state" to snap.state.name,
                            "downloadedBytes" to snap.downloadedBytes,
                            "installedScripts" to snap.installedScripts.map { it.name },
                            "baseUrlConfigured" to snap.baseUrlConfigured,
                            "wifiOnly" to ai.saarthi.settings.NativeSettings.ocrWifiOnly(context),
                        ),
                    )
                }
                "downloadOcrModels" -> {
                    val lang = call.argument<String>("language") ?: "en"
                    val scripts = ai.saarthi.perception.ocr.OcrScriptRouter.scriptsForLanguage(lang)
                    val wifiOnly = ai.saarthi.settings.NativeSettings.ocrWifiOnly(context)
                    val baseUrl = ai.saarthi.BuildConfig.OCR_MODEL_BASE_URL
                    val store = ai.saarthi.perception.ocr.OcrModelStore.create(context, baseUrl)
                    if (ai.saarthi.settings.NativeSettings.smartSight(context) && store.isConfigured()) {
                        ai.saarthi.perception.ocr.OcrModelDownloadScheduler.enqueue(
                            context = context,
                            baseUrl = baseUrl,
                            scripts = scripts,
                            wifiOnly = wifiOnly,
                            includeLearnedDetector = false,
                        )
                    }
                    val snap = store.status(scripts)
                    result.success(
                        mapOf(
                            "state" to if (ai.saarthi.settings.NativeSettings.smartSight(context) && store.isConfigured()) {
                                ai.saarthi.perception.ocr.OcrModelStore.State.DOWNLOADING.name
                            } else {
                                snap.state.name
                            },
                            "downloadedBytes" to snap.downloadedBytes,
                            "installedScripts" to snap.installedScripts.map { it.name },
                            "baseUrlConfigured" to snap.baseUrlConfigured,
                            "wifiOnly" to wifiOnly,
                        ),
                    )
                }
                "deleteOcrModels" -> {
                    SaarthiAccessibilityService.instance?.releaseOcrEngine()
                    val store = ai.saarthi.perception.ocr.OcrModelStore.create(
                        context,
                        ai.saarthi.BuildConfig.OCR_MODEL_BASE_URL,
                    )
                    ai.saarthi.perception.ocr.OcrModelDownloadScheduler.cancelAndClear(context, store)
                    result.success(true)
                }
                "setOcrWifiOnly" -> {
                    val wifiOnly = call.argument<Boolean>("wifiOnly") ?: true
                    ai.saarthi.settings.NativeSettings.saveOcrWifiOnly(context, wifiOnly)
                    result.success(true)
                }
                "getTaskOutcomes" -> {
                    val list = ai.saarthi.history.TaskOutcomeLog.read(context).map { e ->
                        mapOf(
                            "at" to e.atMs,
                            "label" to e.label,
                            "taskId" to e.taskId,
                            "package" to e.packageName,
                            "outcome" to e.outcome.name,
                        )
                    }
                    result.success(list)
                }
                "clearTaskOutcomes" -> {
                    ai.saarthi.history.TaskOutcomeLog.clear(context)
                    result.success(true)
                }
                "isOnline" -> {
                    result.success(OfflinePromptPlayer.isOnline(context))
                }
                "setDeviceJwt" -> {
                    BackendConfig.setDeviceJwt(call.argument<String>("deviceJwt"))
                    result.success(null)
                }
                "setBackendBaseUrl" -> {
                    val baseUrl = call.argument<String>("baseUrl")
                    BackendConfig.set(baseUrl)
                    SaarthiAccessibilityService.instance?.updateBackendBaseUrl(baseUrl)
                    result.success(null)
                }
                "isEmulator" -> {
                    result.success(isEmulatorDevice())
                }
                "syncMemoryPack" -> {
                    val pkg = call.argument<String>("packageName")
                    if (pkg.isNullOrBlank()) {
                        result.success(false)
                    } else {
                        val packsDir = java.io.File(context.filesDir, "memory_packs")
                        Thread {
                            val ok = runCatching {
                                BackendClient().syncMemoryPackBlocking(packsDir, pkg)
                            }.getOrDefault(false)
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                result.success(ok)
                            }
                        }.start()
                    }
                }
                "matchOfflineTask" -> {
                    val query = call.argument<String>("query") ?: ""
                    val appPkg = call.argument<String>("appPackage")
                    val lang = call.argument<String>("language") ?: "en"
                    val store = MemoryPackStore(java.io.File(context.filesDir, "memory_packs"))
                    val match = LocalTaskMatcher.match(
                        query = query,
                        packs = store.loadAllPacks(),
                        targetPackage = appPkg,
                        language = lang,
                    )
                    if (match == null) {
                        result.success(null)
                    } else {
                        result.success(
                            mapOf(
                                "packageName" to match.packageName,
                                "taskId" to match.taskId,
                                "goal" to match.goal,
                                "score" to match.score.toDouble(),
                                "steps" to match.steps.map { st ->
                                    mapOf(
                                        "caption" to st.caption,
                                        "speech" to st.speech,
                                        "targetLabel" to st.targetLabel,
                                    )
                                },
                            )
                        )
                    }
                }
                "playOfflineVoicePrompt" -> {
                    val lang = call.argument<String>("language") ?: "en"
                    OfflinePromptPlayer.playOfflineClip(context, lang)
                    result.success(true)
                }
                "speak" -> {
                    val text = call.argument<String>("text") ?: ""
                    val lang = call.argument<String>("language") ?: "en"
                    if (text.isNotBlank()) {
                        val loc = when (lang.lowercase()) {
                            "ta", "ta_mixed" -> Locale("ta", "IN")
                            "hi" -> Locale("hi", "IN")
                            else -> Locale("en", "IN")
                        }
                        ttsSpeaker.speak(text, loc)
                    }
                    result.success(true)
                }
                "inspectApp" -> {
                    val pkg = call.argument<String>("package") ?: ""
                    val label = call.argument<String>("appLabel") ?: pkg
                    val lang = call.argument<String>("language") ?: "en"
                    val onHome = call.argument<Boolean>("onHomeScreen") ?: false
                    if (pkg.isBlank()) {
                        result.success(null)
                    } else {
                        val plan = AppLaunchHelper.inspectApp(
                            packageManager = context.packageManager,
                            packageName = pkg,
                            appLabel = label,
                            language = lang,
                            onHomeScreen = onHome,
                        )
                        result.success(
                            mapOf(
                                "status" to plan.status.name,
                                "packageName" to plan.packageName,
                                "hasLaunchIntent" to plan.hasLaunchIntent,
                                "playStoreUri" to plan.playStoreUri,
                                "instruction" to plan.instruction,
                                "actionButtonLabel" to plan.actionButtonLabel,
                            )
                        )
                    }
                }
                "startVoiceInput" -> {
                    val lang = call.argument<String>("language") ?: "en"
                    if (!OfflinePromptPlayer.isOnline(context)) {
                        OfflinePromptPlayer.playOfflineClip(context, lang)
                        result.success(mapOf("online" to false, "error" to "OFFLINE"))
                    } else {
                        SaarthiAccessibilityService.instance?.setVoiceUiState(AssistantUiState.LISTENING)
                        result.success(mapOf("online" to true))
                    }
                }
                "handleVoiceCommand" -> {
                    // Short spoken control commands during an active guide ("show me again", "repeat", "back", "stop").
                    val text = call.argument<String>("text").orEmpty()
                    val handled = SaarthiAccessibilityService.instance?.handleVoiceControlCommand(text) == true
                    result.success(mapOf("handled" to handled))
                }
                "showVolumePanel" -> {
                    // A10: only shows the system slider; the senior sets the volume.
                    val audio = context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                    audio.adjustStreamVolume(
                        android.media.AudioManager.STREAM_MUSIC,
                        android.media.AudioManager.ADJUST_SAME,
                        android.media.AudioManager.FLAG_SHOW_UI,
                    )
                    result.success(true)
                }
                "isMediaPlaying" -> {
                    // A06: the answer window never opens the mic over media or music.
                    val audio = context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                    result.success(audio.isMusicActive)
                }
                "stopVoiceInput" -> {
                    activeRecorder?.requestStop()
                    SaarthiAccessibilityService.instance?.setVoiceUiState(AssistantUiState.COLLAPSED)
                    result.success(true)
                }
                "recordVoiceClip" -> {
                    // Records one utterance (auto-stops on silence) and returns WAV bytes or null.
                    ttsSpeaker.stop()
                    activeRecorder?.requestStop()
                    val recorder = VoiceClipRecorder(onLevel = ::sendVoiceLevel)
                    activeRecorder = recorder
                    SaarthiAccessibilityService.instance?.setVoiceUiState(AssistantUiState.LISTENING)
                    Thread {
                        val wav = runCatching { recorder.recordUtterance() }.getOrNull()
                        mainHandler.post {
                            if (activeRecorder === recorder) activeRecorder = null
                            channel?.invokeMethod("onVoiceLevel", 0.0)
                            SaarthiAccessibilityService.instance?.setVoiceUiState(AssistantUiState.COLLAPSED)
                            result.success(wav)
                        }
                    }.apply { name = "saarthi-voice-clip" }.start()
                }
                "listenAndTranscribe" -> {
                    // One utterance streamed to the backend for live captions (onVoicePartial).
                    // Returns {text, language}; {wav} when streaming failed (Flutter uploads it); null if silent.
                    val lang = call.argument<String>("language") ?: "en"
                    ttsSpeaker.stop()
                    activeRecorder?.requestStop()
                    val streamer = StreamingTranscriber.open(lang, onPartial = { text ->
                        mainHandler.post { channel?.invokeMethod("onVoicePartial", text) }
                    })
                    val recorder = VoiceClipRecorder(onLevel = ::sendVoiceLevel, onPcm = { streamer?.send(it) })
                    activeRecorder = recorder
                    SaarthiAccessibilityService.instance?.setVoiceUiState(AssistantUiState.LISTENING)
                    Thread {
                        val wav = runCatching { recorder.recordUtterance() }.getOrNull()
                        val out: Map<String, Any?>? = if (wav == null) {
                            streamer?.cancel()
                            null
                        } else {
                            val final = streamer?.finish()
                            if (final != null) mapOf("text" to final.text, "language" to final.language)
                            else mapOf("wav" to wav)
                        }
                        mainHandler.post {
                            if (activeRecorder === recorder) activeRecorder = null
                            channel?.invokeMethod("onVoiceLevel", 0.0)
                            channel?.invokeMethod("onVoicePartial", "")
                            SaarthiAccessibilityService.instance?.setVoiceUiState(AssistantUiState.COLLAPSED)
                            result.success(out)
                        }
                    }.apply { name = "saarthi-voice-listen" }.start()
                }
                "speakAndWait" -> {
                    // Speaks the reply and completes once playback ends (for turn-taking).
                    val text = call.argument<String>("text") ?: ""
                    val lang = call.argument<String>("language") ?: "en"
                    if (text.isBlank()) {
                        result.success(true)
                    } else {
                        val loc = when (lang.lowercase()) {
                            "ta", "ta_mixed" -> Locale("ta", "IN")
                            "hi" -> Locale("hi", "IN")
                            else -> Locale("en", "IN")
                        }
                        ttsSpeaker.speak(text, loc)
                        val startedAt = android.os.SystemClock.uptimeMillis()
                        val poll = object : Runnable {
                            override fun run() {
                                val waited = android.os.SystemClock.uptimeMillis() - startedAt
                                if ((waited > 400 && !ttsSpeaker.isSpeaking()) || waited > 45_000) {
                                    result.success(true)
                                } else {
                                    mainHandler.postDelayed(this, 150)
                                }
                            }
                        }
                        mainHandler.postDelayed(poll, 400)
                    }
                }
                "startCircleToAsk" -> {
                    val lang = call.argument<String>("language") ?: "en"
                    val backendUrl = call.argument<String>("backendUrl")
                    val sessionId = call.argument<String>("sessionId")
                    val deviceJwt = call.argument<String>("deviceJwt")
                    val svc = SaarthiAccessibilityService.instance
                    if (svc != null) {
                        svc.startCircleToAsk(lang, backendUrl, sessionId, deviceJwt)
                        result.success(true)
                    } else {
                        result.success(false)
                    }
                }
                "setVoiceUiState" -> {
                    val stateName = call.argument<String>("state") ?: "COLLAPSED"
                    val parsed = runCatching { AssistantUiState.valueOf(stateName) }.getOrDefault(AssistantUiState.COLLAPSED)
                    SaarthiAccessibilityService.instance?.setVoiceUiState(parsed)
                    result.success(true)
                }
                "pushVoiceRms" -> {
                    val rms = (call.argument<Double>("rms") ?: 0.0).toFloat()
                    SaarthiAccessibilityService.instance?.pushVoiceRms(rms)
                    result.success(true)
                }
                "openSimpleLauncher" -> {
                    val intent = Intent(context, ai.saarthi.launcher.LauncherActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    result.success(true)
                }
                "openDefaultHomeSettings" -> {
                    val intent = Intent(Settings.ACTION_HOME_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    result.success(true)
                }
                else -> result.notImplemented()
            }
        }
    }

    private fun mapToJson(map: Map<String, Any?>): JSONObject = BridgeJson.toJson(map)

    private fun resolveSettingsIntent(action: String): Intent? {
        SafeIntentShortcuts.resolve(action)?.let { shortcut ->
            if (context.packageManager.resolveActivity(shortcut, 0) != null) return shortcut
        }
        val low = action.trim().lowercase()
        if (low.startsWith("upi:") || low.contains("action.call") || low.startsWith("prefill_dialer:")) {
            return null
        }
        val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        if (context.packageManager.resolveActivity(intent, 0) != null) return intent
        // Settings' main screen, not the sub-page it was left on.
        return Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(ai.saarthi.resolve.AppLaunchHelper.startFlags("com.android.settings"))
        }
    }

    private fun resolveLaunchIntent(pkgOrName: String, userRequest: String? = null): Intent? {
        if (!userRequest.isNullOrBlank()) {
            val deviceCtx = DeviceContextProvider.snapshot(context)
            val resolution = deviceCtx.resolveApp(pkgOrName)
            if (SafetyGuard.validateLaunchAuthorization(userRequest, resolution, userSelectedPackage = pkgOrName) is SafetyGuard.Verdict.Block) {
                return null
            }
        }
        val pm = context.packageManager
        val direct = pm.getLaunchIntentForPackage(pkgOrName)
            ?: if (pkgOrName == "com.whatsapp") pm.getLaunchIntentForPackage("com.whatsapp.w4b") else null
        if (direct != null) {
            direct.addFlags(ai.saarthi.resolve.AppLaunchHelper.startFlags(direct.`package` ?: pkgOrName))
            return direct
        }
        // Fallback: search installed launcher apps by package substring or app label
        val mainIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val query = pkgOrName.trim().lowercase()
        val match = pm.queryIntentActivities(mainIntent, 0).firstOrNull { info ->
            val p = info.activityInfo.packageName.lowercase()
            val lbl = info.loadLabel(pm).toString().trim().lowercase()
            p == query || lbl == query || lbl.contains(query) || query.contains(lbl)
        } ?: return null
        return pm.getLaunchIntentForPackage(match.activityInfo.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun launchPackage(pkgOrName: String, userRequest: String? = null): Boolean {
        val intent = resolveLaunchIntent(pkgOrName, userRequest) ?: return false
        context.startActivity(intent)
        return true
    }

    private fun isEmulatorDevice(): Boolean {
        val fp = Build.FINGERPRINT.lowercase(Locale.US)
        val model = Build.MODEL.lowercase(Locale.US)
        val product = Build.PRODUCT.lowercase(Locale.US)
        val hardware = Build.HARDWARE.lowercase(Locale.US)
        return fp.contains("generic") ||
            fp.startsWith("unknown") ||
            model.contains("google_sdk") ||
            model.contains("emulator") ||
            model.contains("android sdk built for") ||
            hardware.contains("goldfish") ||
            hardware.contains("ranchu") ||
            product.contains("sdk_gphone") ||
            product.contains("emulator") ||
            product.contains("simulator")
    }
}
