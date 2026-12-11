import 'dart:async';

import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../../companion/lesson_again.dart';
import '../../companion/family/sharing_control.dart';
import '../../companion/med/med_intercept.dart';
import '../../companion/med/med_live.dart';
import '../../companion/memory/memory_intercept.dart';
import '../../companion/memory/memory_live.dart';
import '../../core/app_language.dart';
import '../../core/backend_api.dart';
import '../../core/design_tokens.dart';
import '../../core/saarthi_bridge.dart';
import '../../core/settings_store.dart';
import '../confirm/confirm_policy.dart';
import '../confirm/confirm_screen.dart';
import '../listening/listening_view.dart';

/// Turns a raw step caption ("⋮ → More options", "Settings") into a friendly instruction
/// ("Tap the three dots at the top right", "Tap Settings"). Display only.
String naturalStepText(String caption, AppLanguage lang) {
  var text = caption.replaceAll(RegExp(r'[⋮⁝︙]'), '').replaceAll(RegExp(r'\s*(→|->|>)\s*'), ' ').trim();
  final lower = text.toLowerCase();
  if (lower == 'more options' || lower == 'menu' || caption.contains('⋮')) {
    return pickLang(lang,
        en: 'Tap the three dots at the top right',
        ta: 'மேலே வலதுபுறம் உள்ள மூன்று புள்ளிகளைத் தட்டவும்',
        hi: 'ऊपर दाईं ओर तीन बिंदुओं पर दबाएँ');
  }
  final hasVerb = RegExp(
    r"^(tap|open|turn|choose|select|type|scroll|press|go|pick|swipe|long press|hold)(\s|$)",
    caseSensitive: false,
  ).hasMatch(text);
  if (hasVerb || text.isEmpty) return text;
  return pickLang(lang, en: 'Tap $text', ta: '$text தட்டவும்', hi: '$text पर दबाएँ');
}

class ChatMessage {
  const ChatMessage({
    required this.isUser,
    required this.text,
    this.plan,
    this.chips = const [],
  });

  final bool isUser;
  final String text;
  final GuidancePlan? plan;
  final List<String> chips;
}

/// Message Chat + Plan & Confirm screen (Panels 2 & 3 of mockup).
/// Supports typing messages, quick suggestions, voice toggle, and "Start Guidance".
class ChatScreen extends StatefulWidget {
  const ChatScreen({
    super.key,
    this.initialPrompt,
    this.startListening = false,
    this.connectivityChecker,
    this.backendApi,
    this.confirmPolicy = const ConfirmPolicy(),
    this.curriculumTaskId,
    this.curriculumTaskTitle,
    this.memoryIntercept = true,
    this.medIntercept = true,
  });

  final String? initialPrompt;
  final bool startListening;
  final Future<bool> Function()? connectivityChecker;
  final SaarthiBackendApi? backendApi;

  /// Decides when "I understood this" is shown before guidance (U6, fixes B-21).
  final ConfirmPolicy confirmPolicy;

  /// U14/U15: set when opened from Learn, so a verified finish marks the skill practiced.
  final String? curriculumTaskId;
  final String? curriculumTaskTitle;

  /// Memory M1.4/M1.5: call and forget requests are answered on the phone first.
  final bool memoryIntercept;

  /// Medicine Phase 6: red flags, label-only answers and the medical decline are decided on the phone.
  final bool medIntercept;

  @override
  State<ChatScreen> createState() => _ChatScreenState();
}

class _ChatScreenState extends State<ChatScreen> with WidgetsBindingObserver {
  final TextEditingController _controller = TextEditingController();
  late final SaarthiBackendApi _api = widget.backendApi ?? SaarthiBackendApi.shared;
  final List<ChatMessage> _messages = [];
  bool _sending = false;

  /// Conversation mode: after Saarthi speaks a reply that needs an answer, it listens again.
  bool _voiceMode = false;
  bool _transcribing = false;
  bool _listening = false;

  /// Same limit as the native ControlGrammar: longer utterances are never control commands.
  static const _maxCommandWords = 4;
  bool _isOffline = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    unawaited(_api.prewarmSession(appLanguage.value));
    if (widget.initialPrompt != null && widget.initialPrompt!.trim().isNotEmpty) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        _sendMessage(widget.initialPrompt!);
      });
    }
    if (widget.startListening) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        _startVoiceOrOffline();
      });
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      unawaited(_api.onAppResumed(appLanguage.value));
    }
  }

  Future<void> _startVoiceOrOffline() async {
    final online =
        await (widget.connectivityChecker?.call() ?? SaarthiBridge.isOnline());
    if (!mounted) return;
    if (!online) {
      setState(() {
        _listening = false;
        _isOffline = true;
      });
      await SaarthiBridge.playOfflineVoicePrompt(appLanguage.value);
      return;
    }
    setState(() {
      _isOffline = false;
      _listening = true;
      _voiceMode = true;
    });
    await _listenOnce();
  }

  /// Records one utterance with live captions (Sarvam, ElevenLabs fallback) and sends it.
  Future<void> _listenOnce() async {
    final lang = appLanguage.value;
    final heard = await _hear(lang);
    if (!mounted) return;
    if (!_listening) return; // user cancelled
    if (heard == null) {
      setState(() {
        _listening = false;
        _voiceMode = false;
      });
      return;
    }
    setState(() => _transcribing = true);
    final text = await _textOf(heard, lang);
    if (!mounted) return;
    setState(() {
      _transcribing = false;
      _listening = false;
    });
    if (text == null) {
      _voiceMode = false;
      final msg = pickLang(
        lang,
        en: "Sorry, I couldn't hear that. Please tap the mic and try again.",
        ta: 'மன்னிக்கவும், கேட்கவில்லை. மைக்கை தட்டி மீண்டும் சொல்லுங்கள்.',
        hi: 'माफ़ कीजिए, सुनाई नहीं दिया। माइक दबाकर फिर से बोलिए।',
      );
      setState(() => _messages.add(ChatMessage(isUser: false, text: msg)));
      await SaarthiBridge.speakAndWait(msg, lang.code);
      return;
    }
    await _sendMessage(text, fromVoice: true);
  }

  Future<void> _launchPlanGuidance(GuidancePlan plan) async {
    if (plan.appPackage != null && plan.launchTargetOnStart) {
      if (plan.steps.isNotEmpty) {
        final started = await _startFloatingGuidance(plan);
        if (!started && mounted) {
          await SaarthiBridge.launchPackage(plan.appPackage!);
        }
      } else {
        await SaarthiBridge.launchPackage(plan.appPackage!);
      }
    }
  }

  void _openOfflinePlan(String prompt) {
    final lang = appLanguage.value;
    final plan = _api.offlinePlanFor(prompt, lang);
    setState(() {
      _isOffline = false;
      _messages.add(ChatMessage(isUser: true, text: prompt));
      _messages.add(
        ChatMessage(
          isUser: false,
          text: plan.replyText,
          plan: plan.steps.isNotEmpty ? plan : null,
          chips: plan.steps.isEmpty ? plan.chips : const [],
        ),
      );
    });
    unawaited(_launchPlanGuidance(plan));
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _controller.dispose();
    super.dispose();
  }

  Future<void> _sendMessage(String raw, {bool fromVoice = false}) async {
    var text = raw.trim();
    if (text.isEmpty || _sending) return;
    _controller.clear();
    final lang = appLanguage.value;

    // Medicine Phase 6: a red flag, a medicine-label question or any other medical question is
    // answered on the phone and never sent to the backend. Red flags are checked first.
    if (widget.medIntercept && MedIntercept.mightHandle(text)) {
      final med = await liveMedIntercept(context).handle(text, lang.code);
      if (!mounted) return;
      if (med.handled) {
        setState(() {
          _messages.add(ChatMessage(isUser: true, text: text));
          for (final reply in med.replies) {
            _messages.add(ChatMessage(isUser: false, text: reply));
          }
        });
        return;
      }
    }

    // During an active guide, short utterances may be control commands for the overlay
    // ("show me again", "repeat", "back", "stop"). Handled ones never reach the backend.
    if (text.split(RegExp(r'\s+')).length <= _maxCommandWords &&
        await SaarthiBridge.handleVoiceCommand(text)) {
      return;
    }

    // Family Link L6: "stop sharing with my family" is handled on the phone, never sent.
    if (SharingControl.isStopSharingRequest(text)) {
      setState(() => _messages.add(ChatMessage(isUser: true, text: text)));
      final purged = await liveSharingControl(context).stopSharing(source: 'voice');
      if (!mounted) return;
      setState(() => _messages.add(ChatMessage(
            isUser: false,
            text: purged == null
                ? pickLang(lang, en: 'Okay, sharing stays on.', ta: 'சரி, பகிர்வு தொடரும்.', hi: 'ठीक है, साझा करना चालू रहेगा।')
                : pickLang(lang, en: 'Sharing with family is off.', ta: 'குடும்பப் பகிர்வு நிறுத்தப்பட்டது.', hi: 'परिवार के साथ साझा करना बंद है।'),
          )));
      return;
    }

    // Memory M1.4/M1.5: "call my son", "forget that" are answered on the phone. Only a
    // WhatsApp call goes on, rewritten to the existing guide with the contact's name.
    if (widget.memoryIntercept && MemoryIntercept.mightHandle(text)) {
      final memoryReplies = <String>[];
      final outcome = await liveMemoryIntercept(context, show: memoryReplies.add).handle(text);
      if (!mounted) return;
      if (outcome.handled && outcome.rewrite == null) {
        setState(() {
          _messages.add(ChatMessage(isUser: true, text: text));
          for (final reply in memoryReplies) {
            _messages.add(ChatMessage(isUser: false, text: reply));
          }
        });
        return;
      }
      text = outcome.rewrite ?? text;
    }

    // Maga port C17: "that lesson again" becomes the prompt of the last lesson Saarthi verified.
    if (LessonAgain.matches(text)) {
      final task = LessonAgain.lastVerified(await SaarthiBridge.getTaskOutcomes());
      if (!mounted) return;
      if (task != null) text = task.promptFor(lang);
    }

    // A new request replaces any guide still running; its controls bar covered this chat box.
    await SaarthiBridge.stopActiveGuidance();
    if (!mounted) return;

    setState(() {
      _messages.add(ChatMessage(isUser: true, text: text));
      _sending = true;
    });

    Timer? preparingTimer;
    if (!_api.isInUnreachableCooldown) {
      preparingTimer = Timer(const Duration(milliseconds: 120), () {
        if (!mounted || !_sending) return;
        unawaited(
          SaarthiBridge.showPreparingGuide(
            caption: pickLang(
              lang,
              en: 'Preparing your step-by-step guide…',
              ta: 'உங்கள் வழிகாட்டியை தயார் செய்கிறேன்…',
              hi: 'आपकी गाइड तैयार कर रहा हूँ…',
            ),
            language: lang,
          ),
        );
      });
    }

    final GuidancePlan plan;
    try {
      plan = await _api.sendUtterance(text, lang);
    } finally {
      preparingTimer?.cancel();
    }
    if (!mounted) return;
    setState(() {
      _sending = false;
      _messages.add(
        ChatMessage(
          isUser: false,
          text: plan.replyText,
          plan: plan.steps.isNotEmpty ? plan : null,
          chips: plan.steps.isEmpty ? plan.chips : const [],
        ),
      );
    });
    if (fromVoice && plan.replyText.trim().isNotEmpty) {
      await SaarthiBridge.speakAndWait(plan.replyText, lang.code);
      if (!mounted) return;
      // Keep the conversation going when Saarthi asked something back; a guide takes over
      // the screen otherwise and the floating orb handles further voice.
      if (_voiceMode && plan.steps.isEmpty) {
        setState(() => _listening = true);
        await _listenOnce();
        return;
      }
      _voiceMode = false;
    }
    // U16c: the saved "Always check with me" setting turns the check on for every plan.
    final policy = SettingsStore.current.value.alwaysConfirm && !widget.confirmPolicy.alwaysConfirm
        ? ConfirmPolicy(minConfidence: widget.confirmPolicy.minConfidence, alwaysConfirm: true)
        : widget.confirmPolicy;
    final decision = policy.decide(plan, utterance: text);
    if (!decision.confirm) {
      if (plan.steps.isEmpty) unawaited(SaarthiBridge.hidePreparingGuide());
      await _launchPlanGuidance(plan);
      return;
    }
    // The "Preparing" banner is an overlay: it would cover the Confirm screen's Yes / No.
    await SaarthiBridge.hidePreparingGuide();
    if (!mounted) return;
    final result = await Navigator.of(context).push<ConfirmResult>(
      MaterialPageRoute(
        builder: (_) => ConfirmScreen(
          lang: lang,
          taskText: (plan.goal?.trim().isNotEmpty ?? false) ? plan.goal!.trim() : text,
          listenForAnswer: fromVoice ? _listenForYesNo : null,
        ),
      ),
    );
    if (!mounted) return;
    if (result == ConfirmResult.yes) {
      // The user confirmed explicitly, so start even when the plan would otherwise wait for a tap.
      if (plan.steps.isNotEmpty) {
        await _startFloatingGuidance(plan);
      } else if (plan.appPackage != null) {
        await SaarthiBridge.launchPackage(plan.appPackage!);
      }
    } else if (result == ConfirmResult.change && fromVoice) {
      setState(() => _listening = true);
      await _listenOnce();
    }
    // "Change request" by text (or back): the plan stays in the chat and the field is free to retype.
  }

  /// One short recording for the Confirm screen's spoken yes / no; null when nothing was heard.
  Future<String?> _listenForYesNo() async {
    final lang = appLanguage.value;
    final heard = await _hear(lang);
    return heard == null ? null : _textOf(heard, lang);
  }

  Future<VoiceHeard?> _hear(AppLanguage lang) async {
    await _api.prepareVoice(lang).timeout(const Duration(seconds: 2), onTimeout: () {});
    return SaarthiBridge.listenAndTranscribe(lang.code);
  }

  /// Streamed text when it arrived; otherwise the recorded clip goes to the batch endpoint.
  Future<String?> _textOf(VoiceHeard heard, AppLanguage lang) async {
    final streamed = heard.text?.trim();
    if (streamed != null) return streamed.isEmpty ? null : streamed;
    final wav = heard.wav;
    return wav == null ? null : _api.transcribeVoice(wav, lang);
  }

  /// Short label for on-device History: the Learn title, else the plan goal, else the first step.
  String? _taskLabelFor(GuidancePlan plan) {
    final candidates = [
      widget.curriculumTaskTitle,
      plan.goal,
      plan.steps.isNotEmpty ? plan.steps.first.caption : null,
    ];
    for (final c in candidates) {
      final t = c?.trim();
      if (t != null && t.isNotEmpty) return t.length > 80 ? t.substring(0, 80) : t;
    }
    return null;
  }

  Future<bool> _startFloatingGuidance(GuidancePlan plan) async {
    final started = await SaarthiBridge.startGuidance(
      steps: plan.steps.map((s) => s.toMap()).toList(),
      language: appLanguage.value,
      completionText: plan.completionText,
      packageName: plan.appPackage,
      settingsAction: plan.settingsAction,
      launchTargetOnStart: plan.launchTargetOnStart,
      liveAgentMode: plan.isLiveAgent,
      backendUrl: _api.activeBase,
      sessionId: _api.sessionId,
      deviceJwt: _api.deviceJwt,
      eventSeq: _api.eventSeq,
      goalPost: plan.goalPost,
      appVersionRange: plan.appVersionRange,
      taskLabel: _taskLabelFor(plan),
      taskId: widget.curriculumTaskId,
    );
    if (started && plan.steps.isNotEmpty) {
      final safeSummary = plan.steps.first.caption.trim();
      if (safeSummary.isNotEmpty) {
        unawaited(
          SharedPreferences.getInstance().then(
            (prefs) => prefs.setString('saarthi_last_task_prompt', safeSummary),
          ),
        );
      }
    }
    if (!mounted) return started;
    if (!started) {
      final lang = appLanguage.value;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            pickLang(
              lang,
              en: 'Enable Accessibility or Display over other apps so Saarthi can float outside.',
              ta: 'வெளியில் மிதக்கும் வழிகாட்டி தெரிய Accessibility அல்லது Overlay அனுமதி அளிக்கவும்.',
              hi: 'ऐप के बाहर फ़्लोटिंग गाइड दिखाने के लिए Accessibility या Overlay अनुमति चालू करें।',
            ),
          ),
          action: SnackBarAction(
            label: pickLang(lang, en: 'Enable', ta: 'இயக்கு', hi: 'चालू करें'),
            onPressed: () => SaarthiBridge.openOverlaySettings(),
          ),
        ),
      );
    }
    return started;
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<AppLanguage>(
      valueListenable: appLanguage,
      builder: (context, lang, _) {
        final pal = SaarthiPalette.of(context); // U19b: theme colours so dark mode works.
        final title = pickLang(lang, en: 'Saarthi Chat', ta: 'சாரதி உரையாடல்', hi: 'सारथी चैट');
        final hint = pickLang(
          lang,
          en: 'Type your message…',
          ta: 'உங்கள் செய்தியை தட்டச்சு செய்யவும்…',
          hi: 'अपना संदेश लिखें…',
        );
        final quickPrompts = [
          pickLang(lang, en: 'Turn on Bluetooth', ta: 'Bluetooth இயக்கவும்', hi: 'ब्लूटूथ चालू करें'),
          pickLang(lang, en: 'Turn on captions in YouTube', ta: 'YouTube captions இயக்கவும்', hi: 'YouTube कैप्शन चालू करें'),
          pickLang(lang, en: 'Send a photo on WhatsApp', ta: 'WhatsApp-ல் புகைப்படம் அனுப்பு', hi: 'WhatsApp पर फोटो भेजें'),
        ];

        if (_listening) {
          // U5: full Listening screen while recording or understanding.
          return Scaffold(
            body: ListeningView(
              lang: lang,
              level: SaarthiBridge.voiceLevel,
              partial: SaarthiBridge.voicePartial,
              transcribing: _transcribing,
              onDone: SaarthiBridge.stopVoiceInput,
              onCancel: () {
                setState(() {
                  _listening = false;
                  _voiceMode = false;
                });
                SaarthiBridge.stopVoiceInput();
              },
            ),
          );
        }
        return Scaffold(
          appBar: AppBar(
            title: Row(
              children: [
                CircleAvatar(
                  radius: 14,
                  backgroundColor: pal.primary,
                  child: Icon(Icons.auto_awesome_rounded, color: pal.onPrimary, size: 16),
                ),
                const SizedBox(width: 8),
                // U18: long Tamil/Hindi titles shrink instead of overflowing.
                Flexible(child: Text(title, overflow: TextOverflow.ellipsis)),
              ],
            ),
          ),
          body: Column(
            children: [
              if (_api.status == BackendStatus.degraded ||
                  _api.status == BackendStatus.rateLimited)
                Container(
                  width: double.infinity,
                  margin: const EdgeInsets.fromLTRB(16, 8, 16, 4),
                  padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
                  decoration: BoxDecoration(
                    color: pal.card,
                    borderRadius: BorderRadius.circular(12),
                    border: Border.all(color: pal.divider),
                  ),
                  child: Text(
                    _api.status == BackendStatus.rateLimited
                        ? pickLang(
                            lang,
                            en: 'AI is busy — quick guide mode is active',
                            ta: 'AI பிஸியாக உள்ளது — விரைவு வழிகாட்டி முறை செயல்படுகிறது',
                            hi: 'AI व्यस्त है — क्विक गाइड मोड सक्रिय है',
                          )
                        : pickLang(
                            lang,
                            en: 'Quick guide mode (AI unavailable right now)',
                            ta: 'விரைவு வழிகாட்டி முறை (AI இப்போது கிடைக்கவில்லை)',
                            hi: 'क्विक गाइड मोड (AI अभी उपलब्ध नहीं है)',
                          ),
                    style: TextStyle(fontSize: SaarthiType.body, color: pal.ink),
                  ),
                ),
              if (_isOffline)
                Container(
                  key: const Key('offline_banner'),
                  width: double.infinity,
                  margin: const EdgeInsets.symmetric(horizontal: 16, vertical: 6),
                  padding: const EdgeInsets.all(14),
                  decoration: BoxDecoration(
                    color: pal.surface,
                    borderRadius: BorderRadius.circular(18),
                    border: Border.all(color: pal.primary),
                  ),
                  child: Row(
                    children: [
                      Icon(Icons.wifi_off, color: pal.primary, size: 28),
                      const SizedBox(width: 12),
                      Expanded(
                        child: Text(
                          pickLang(
                            lang,
                            en: 'I need internet for this. Please check your connection.',
                            ta: 'இதற்கு இணையம் தேவை. இணைப்பைச் சரிபார்க்கவும்.',
                            hi: 'इसके लिए इंटरनेट चाहिए। कृपया अपना कनेक्शन जाँचें।',
                          ),
                          style: const TextStyle(fontSize: SaarthiType.body, fontWeight: FontWeight.w600),
                        ),
                      ),
                    ],
                  ),
                ),
              Expanded(
                child: _isOffline
                    ? _OfflinePlansList(lang: lang, onSelect: _openOfflinePlan)
                    : _messages.isEmpty
                    ? ListView(
                        padding: const EdgeInsets.all(20),
                        children: [
                          Text(
                            pickLang(
                              lang,
                              en: 'Ask Saarthi by message or voice:',
                              ta: 'செய்தி அல்லது குரல் மூலம் கேளுங்கள்:',
                              hi: 'संदेश लिखकर या बोलकर पूछें:',
                            ),
                            style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w600),
                          ),
                          const SizedBox(height: 12),
                          ...quickPrompts.map(
                            (p) => Padding(
                              padding: const EdgeInsets.only(bottom: 8),
                              child: ActionChip(
                                materialTapTargetSize: MaterialTapTargetSize.padded,
                                padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
                                label: Text(p, style: const TextStyle(fontSize: SaarthiType.body)),
                                backgroundColor: pal.surface,
                                onPressed: () => _sendMessage(p),
                              ),
                            ),
                          ),
                        ],
                      )
                    : ListView.builder(
                        padding: const EdgeInsets.all(16),
                        itemCount: _messages.length + (_sending ? 1 : 0),
                        itemBuilder: (context, index) {
                          if (_sending && index == _messages.length) {
                            return const Padding(
                              padding: EdgeInsets.all(8),
                              child: Align(
                                alignment: Alignment.centerLeft,
                                child: CircularProgressIndicator(),
                              ),
                            );
                          }
                          final msg = _messages[index];
                          return _MessageBubble(
                            msg: msg,
                            lang: lang,
                            onStartGuidance: _startFloatingGuidance,
                            onSelectChip: _sendMessage,
                            onCancelPlan: () {
                              setState(() {
                                _messages[index] = ChatMessage(
                                  isUser: false,
                                  text: pickLang(
                                    lang,
                                    en: 'Okay, cancelled. Ask me anything else.',
                                    ta: 'சரி, ரத்து செய்யப்பட்டது. வேறு எதுவும் கேளுங்கள்.',
                                    hi: 'ठीक है, रद्द कर दिया। कुछ और पूछें।',
                                  ),
                                );
                              });
                            },
                          );
                        },
                      ),
              ),
              SafeArea(
                top: false,
                child: Container(
                  padding: const EdgeInsets.fromLTRB(12, 8, 12, 12),
                  decoration: BoxDecoration(
                    color: pal.surface,
                    border: Border(top: BorderSide(color: pal.divider)),
                  ),
                  child: Row(
                    children: [
                      IconButton.filledTonal(
                        // U19 (B-14): spoken name for TalkBack.
                        tooltip: _listening
                            ? pickLang(lang, en: 'Stop listening', ta: 'கேட்பதை நிறுத்து', hi: 'सुनना बंद करें')
                            : pickLang(lang, en: 'Speak', ta: 'பேசு', hi: 'बोलें'),
                        onPressed: () {
                          if (_listening) {
                            // Tapping the mic again finishes the utterance.
                            SaarthiBridge.stopVoiceInput();
                          } else {
                            _startVoiceOrOffline();
                          }
                        },
                        icon: Icon(_listening ? Icons.mic : Icons.mic_none),
                        style: IconButton.styleFrom(
                          backgroundColor: _listening ? pal.primary : pal.card,
                          foregroundColor: _listening ? pal.onPrimary : pal.primary,
                        ),
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        child: TextField(
                          controller: _controller,
                          textInputAction: TextInputAction.send,
                          onSubmitted: _sendMessage,
                          decoration: InputDecoration(
                            hintText: hint,
                            filled: true,
                            fillColor: pal.bg,
                            border: OutlineInputBorder(
                              borderRadius: BorderRadius.circular(24),
                              borderSide: BorderSide.none,
                            ),
                            contentPadding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
                          ),
                        ),
                      ),
                      const SizedBox(width: 8),
                      IconButton.filled(
                        tooltip: pickLang(lang, en: 'Send', ta: 'அனுப்பு', hi: 'भेजें'),
                        onPressed: () => _sendMessage(_controller.text),
                        icon: const Icon(Icons.send),
                        style: IconButton.styleFrom(
                          backgroundColor: pal.primary,
                          foregroundColor: pal.onPrimary,
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ],
          ),
        );
      },
    );
  }
}

class _MessageBubble extends StatelessWidget {
  const _MessageBubble({
    required this.msg,
    required this.lang,
    required this.onStartGuidance,
    this.onSelectChip,
    this.onCancelPlan,
  });

  final ChatMessage msg;
  final AppLanguage lang;
  final ValueChanged<GuidancePlan> onStartGuidance;
  final ValueChanged<String>? onSelectChip;
  final VoidCallback? onCancelPlan;

  @override
  Widget build(BuildContext context) {
    final align = msg.isUser ? Alignment.centerRight : Alignment.centerLeft;
    final pal = SaarthiPalette.of(context);
    final bg = msg.isUser ? pal.primary : pal.surface;
    final fg = msg.isUser ? pal.onPrimary : pal.ink;

    return Align(
      alignment: align,
      child: Container(
        constraints: BoxConstraints(maxWidth: MediaQuery.of(context).size.width * 0.85),
        margin: const EdgeInsets.only(bottom: 12),
        padding: const EdgeInsets.all(14),
        decoration: BoxDecoration(
          color: bg,
          borderRadius: BorderRadius.circular(18),
          border: msg.isUser ? null : Border.all(color: pal.divider),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(msg.text, style: TextStyle(color: fg, fontSize: SaarthiType.body)),
            if (msg.plan == null && msg.chips.isNotEmpty && onSelectChip != null) ...[
              const SizedBox(height: 10),
              Wrap(
                spacing: 8,
                runSpacing: 8,
                children: msg.chips
                    .map(
                      (chip) => ActionChip(
                        materialTapTargetSize: MaterialTapTargetSize.padded,
                        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
                        label: Text(chip, style: const TextStyle(fontSize: SaarthiType.body)),
                        backgroundColor: pal.card,
                        side: BorderSide(color: pal.divider),
                        onPressed: () => onSelectChip!(chip),
                      ),
                    )
                    .toList(),
              ),
            ],
            if (msg.plan != null) ...[
              const Divider(height: 20),
              Text(
                pickLang(
                  lang,
                  en: "I'll show you each step:",
                  ta: 'ஒவ்வொரு படியையும் காட்டுகிறேன்:',
                  hi: 'मैं हर कदम दिखाऊँगा:',
                ),
                style: const TextStyle(fontWeight: FontWeight.bold, fontSize: SaarthiType.body),
              ),
              const SizedBox(height: 8),
              ...msg.plan!.steps.asMap().entries.map((entry) {
                final idx = entry.key + 1;
                final step = entry.value;
                return Padding(
                  padding: const EdgeInsets.only(bottom: 6),
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      CircleAvatar(
                        radius: 14,
                        backgroundColor: pal.card,
                        child: Text(
                          '$idx',
                          style: TextStyle(
                            fontSize: SaarthiType.body,
                            fontWeight: FontWeight.bold,
                            color: pal.primary,
                          ),
                        ),
                      ),
                      const SizedBox(width: 8),
                      Expanded(child: Text(naturalStepText(step.caption, lang), style: const TextStyle(fontSize: SaarthiType.body, height: 1.35))),
                    ],
                  ),
                );
              }),
              const SizedBox(height: 10),
              Row(
                children: [
                  Expanded(
                    child: FilledButton.icon(
                      onPressed: () => onStartGuidance(msg.plan!),
                      icon: const Icon(Icons.play_arrow_rounded),
                      label: Text(
                        pickLang(
                          lang,
                          en: 'Start Guidance',
                          ta: 'வழிகாட்டுதலைத் தொடங்கு',
                          hi: 'गाइड शुरू करें',
                        ),
                      ),
                    ),
                  ),
                  if (onCancelPlan != null) ...[
                    const SizedBox(width: 8),
                    OutlinedButton(
                      onPressed: onCancelPlan,
                      child: Text(
                        pickLang(
                          lang,
                          en: 'Cancel',
                          ta: 'ரத்து',
                          hi: 'रद्द',
                        ),
                      ),
                    ),
                  ],
                ],
              ),
            ],
          ],
        ),
      ),
    );
  }
}

class _OfflinePlansList extends StatelessWidget {
  const _OfflinePlansList({
    required this.lang,
    required this.onSelect,
  });

  final AppLanguage lang;
  final ValueChanged<String> onSelect;

  @override
  Widget build(BuildContext context) {
    final cards = <({String title, String subtitle, String prompt, IconData icon})>[
      (
        title: pickLang(lang, en: 'Open Settings', ta: 'Settings திறக்கவும்', hi: 'Settings खोलें'),
        subtitle: pickLang(lang, en: 'Open phone Settings app', ta: 'போன் அமைப்புகளைத் திறக்க', hi: 'फ़ोन सेटिंग्स खोलें'),
        prompt: 'Open Settings',
        icon: Icons.settings_outlined,
      ),
      (
        title: pickLang(lang, en: 'Open WhatsApp', ta: 'WhatsApp திறக்கவும்', hi: 'WhatsApp खोलें'),
        subtitle: pickLang(lang, en: 'Open WhatsApp messages', ta: 'WhatsApp திறக்க', hi: 'WhatsApp खोलें'),
        prompt: 'Open WhatsApp',
        icon: Icons.chat_outlined,
      ),
      (
        title: pickLang(lang, en: 'Open YouTube', ta: 'YouTube திறக்கவும்', hi: 'YouTube खोलें'),
        subtitle: pickLang(lang, en: 'Open YouTube videos', ta: 'YouTube திறக்க', hi: 'YouTube खोलें'),
        prompt: 'Open YouTube',
        icon: Icons.play_circle_outline,
      ),
      (
        title: pickLang(lang, en: 'Open Chrome', ta: 'Chrome திறக்கவும்', hi: 'Chrome खोलें'),
        subtitle: pickLang(lang, en: 'Open web browser', ta: 'இணைய உலாவி திறக்க', hi: 'ब्राउज़र खोलें'),
        prompt: 'Open Chrome',
        icon: Icons.public_outlined,
      ),
      (
        title: pickLang(lang, en: 'Open Camera', ta: 'Camera திறக்கவும்', hi: 'Camera खोलें'),
        subtitle: pickLang(lang, en: 'Take a photo or video', ta: 'புகைப்படம் எடுக்க', hi: 'फोटो या वीडियो लें'),
        prompt: 'Open Camera',
        icon: Icons.camera_alt_outlined,
      ),
    ];
    final pal = SaarthiPalette.of(context);

    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        Text(
          pickLang(
            lang,
            en: 'Offline quick guides (tap any card):',
            ta: 'ஆஃப்லைன் வழிகாட்டிகள் (அட்டையைத் தட்டவும்):',
            hi: 'ऑफ़लाइन गाइड (किसी भी कार्ड पर दबाएँ):',
          ),
          style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w700),
        ),
        const SizedBox(height: 12),
        for (var i = 0; i < cards.length; i++)
          Padding(
            padding: const EdgeInsets.only(bottom: 12),
            child: Card(
              key: Key('offline_plan_card_$i'),
              color: pal.surface,
              elevation: 0,
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(18),
                side: BorderSide(color: pal.divider),
              ),
              child: InkWell(
                borderRadius: BorderRadius.circular(18),
                onTap: () => onSelect(cards[i].prompt),
                child: Padding(
                  padding: const EdgeInsets.all(18),
                  child: Row(
                    children: [
                      CircleAvatar(
                        radius: 24,
                        backgroundColor: pal.card,
                        child: Icon(cards[i].icon, color: pal.primary, size: 28),
                      ),
                      const SizedBox(width: 16),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              cards[i].title,
                              style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w700),
                            ),
                            const SizedBox(height: 4),
                            Text(
                              cards[i].subtitle,
                              style: TextStyle(fontSize: SaarthiType.body, color: pal.inkMuted),
                            ),
                          ],
                        ),
                      ),
                      Icon(Icons.arrow_forward_ios_rounded, color: pal.primary),
                    ],
                  ),
                ),
              ),
            ),
          ),
      ],
    );
  }
}
