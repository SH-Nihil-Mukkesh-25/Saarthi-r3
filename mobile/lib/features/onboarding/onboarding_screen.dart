import 'dart:async';

import 'package:flutter/material.dart';
import 'package:permission_handler/permission_handler.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../../companion/family/setup_report.dart';
import '../../core/app_language.dart';
import '../../core/backend_api.dart';
import '../../core/design_tokens.dart';
import '../../core/saarthi_bridge.dart';
import '../../core/saarthi_ui.dart';
import '../../core/settings_store.dart';
import 'consent_screen.dart';
import 'voice_test_card.dart';

/// Onboarding sequence — guides the user through language choice and required permissions.
/// Displays ONLY ONE active language (English / Tamil / Hindi) at a time.
class OnboardingScreen extends StatefulWidget {
  const OnboardingScreen({super.key, this.speak});

  /// A40: how each step is read aloud. Defaults to the phone's speech (natural voice when online).
  final Future<void> Function(String text, String languageCode)? speak;

  @override
  State<OnboardingScreen> createState() => _OnboardingScreenState();
}

/// SharedPreferences key set once the user has finished onboarding.
const String kOnboardingDoneKey = 'onboarding_done_v1';

class _OnboardingScreenState extends State<OnboardingScreen> {
  int _step = 0;
  bool _checking = true;

  /// A40: the step and language last read aloud, so each is spoken once.
  String? _spokenFor;

  Future<void> _say(String text, String languageCode) async {
    final custom = widget.speak;
    if (custom != null) return custom(text, languageCode);
    // The natural (Sarvam) voice needs the backend token on the phone side. On a fresh install
    // that is not there yet, so the first line would fall back to the robotic system voice.
    try {
      await SaarthiBackendApi.shared
          .prepareVoice(AppLanguage.fromCode(languageCode))
          .timeout(_voicePrepTimeout);
    } catch (_) {
      // Offline or slow backend: speak with the system voice rather than stay silent.
    }
    return SaarthiBridge.speak(text, languageCode);
  }

  static const _voicePrepTimeout = Duration(seconds: 3);

  /// Says the step's short line when it first appears, and again after a language change.
  void _speakStep(String line, AppLanguage lang) {
    final key = '$_step:${lang.code}';
    if (_spokenFor == key) return;
    _spokenFor = key;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) unawaited(_say(line, lang.code));
    });
  }

  Future<void> _slower() => SettingsStore.save(
        SettingsStore.current.value.copyWith(
          speechRate: SettingsStore.current.value.clampedRate - 0.1,
        ),
      );

  @override
  void initState() {
    super.initState();
    _resumeOrSkip();
  }

  /// Onboarding runs once. Later launches go straight home, unless a required
  /// permission was revoked, in which case only that permission step is shown.
  Future<void> _resumeOrSkip() async {
    var done = false;
    try {
      final prefs = await SharedPreferences.getInstance();
      done = prefs.getBool(kOnboardingDoneKey) ?? false;
    } catch (_) {
      done = false;
    }
    if (!done) {
      // First run: show Welcome right away. Installs that finished setup before this flag
      // existed (every permission already granted) are moved home in the background.
      if (mounted) setState(() => _checking = false);
      unawaited(_skipIfAlreadySetUp());
      return;
    }
    final firstMissing = await _firstMissingPermissionStep(from: 1);
    if (firstMissing == null && mounted) {
      Navigator.of(context).pushReplacementNamed('/home');
      return;
    }
    if (!mounted) return;
    setState(() {
      _step = firstMissing ?? _step;
      _checking = false;
    });
  }

  Future<void> _skipIfAlreadySetUp() async {
    if (await _firstMissingPermissionStep(from: 1) != null) return;
    try {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setBool(kOnboardingDoneKey, true);
    } catch (_) {}
    if (mounted && _step == 0) Navigator.of(context).pushReplacementNamed('/home');
  }

  Future<bool> _isStepGranted(int step) async {
    try {
      switch (step) {
        case 1:
          return (await SaarthiBridge.getPermissionsStatus())['accessibility'] ?? false;
        case 2:
          return (await SaarthiBridge.getPermissionsStatus())['overlay'] ?? false;
        case 3:
          return await Permission.microphone.isGranted;
        case 4:
          return await Permission.notification.isGranted;
      }
    } catch (_) {
      return false;
    }
    return true;
  }

  /// First permission step (1..4) at or after [from] that is not granted yet.
  Future<int?> _firstMissingPermissionStep({required int from}) async {
    for (var s = from; s <= 4; s++) {
      if (!await _isStepGranted(s)) return s;
    }
    return null;
  }

  /// Moves to the next step immediately, then skips any permission steps already granted.
  Future<void> _advance() async {
    if (_step >= _steps.length - 1) {
      _openConsentThenHome();
      return;
    }
    final from = _step + 1;
    setState(() => _step = from);
    if (from > 4) return;
    if (!await _isStepGranted(from)) return;
    final next = await _firstMissingPermissionStep(from: from + 1);
    if (!mounted || _step != from) return;
    setState(() => _step = next ?? _steps.length - 1);
  }

  static const _steps = [
    _OnboardingStep(
      titleEn: 'Welcome to Saarthi',
      titleTa: 'சாரதிக்கு வரவேற்பு',
      titleHi: 'सारथी में आपका स्वागत है',
      bodyEn: 'Saarthi helps you use your phone step-by-step with voice and message guidance.\n\n'
          'To help you, Saarthi needs to:\n'
          '• Read what\'s on your screen (only during a session)\n'
          '• Listen to your voice (only when you tap the mic)\n\n'
          'Saarthi never records audio on our servers. '
          'Saarthi stops guiding on payment, banking and password screens it recognises.',
      bodyTa: 'சாரதி உங்கள் மொபைலை படிப்படியாக பயன்படுத்த குரல் மற்றும் செய்தி வழிகாட்டுதல் வழங்குகிறது.\n\n'
          'உதவ, சாரதிக்கு தேவை:\n'
          '• திரையில் உள்ளவற்றை படிக்க (session நேரத்தில் மட்டும்)\n'
          '• உங்கள் குரலை கேட்க (mic-ஐ tap செய்யும்போது மட்டும்)\n\n'
          'சாரதி உங்கள் குரலை சர்வரில் சேமிப்பதில்லை. அது அடையாளம் காணும் வங்கி, பணம் செலுத்தும், கடவுச்சொல் திரைகளில் வழிகாட்டுவதை நிறுத்தும்.',
      bodyHi: 'सारथी आपको आवाज़ और संदेश के ज़रिए फ़ोन इस्तेमाल करने में एक-एक कदम मदद करता है।\n\n'
          'मदद के लिए सारथी को चाहिए:\n'
          '• आपकी स्क्रीन पढ़ना (केवल सत्र के दौरान)\n'
          '• आपकी आवाज़ सुनना (केवल माइक दबाने पर)\n\n'
          'सारथी कभी भी सर्वर पर ऑडियो रिकॉर्ड नहीं करता। पहचानी गई भुगतान, बैंकिंग और पासवर्ड स्क्रीन पर सारथी मार्गदर्शन रोक देता है।',
      sayEn: 'Hi, I\'m Saarthi. I\'ll help you use your phone, one step at a time.',
      sayTa: 'வணக்கம், நான் சாரதி. உங்கள் ஃபோனை ஒவ்வொரு படியாகப் பயன்படுத்த உதவுவேன்.',
      sayHi: 'नमस्ते, मैं सारथी हूँ। फ़ोन चलाने में हर कदम पर आपके साथ हूँ।',
      actionEn: 'I agree, continue',
      actionTa: 'சரி, தொடரவும்',
      actionHi: 'मैं सहमत हूँ, आगे बढ़ें',
      cancelEn: 'Not now',
      cancelTa: 'இப்போது வேண்டாம்',
      cancelHi: 'अभी नहीं',
    ),
    _OnboardingStep(
      titleEn: 'Enable Accessibility',
      titleTa: 'Accessibility இயக்கவும்',
      titleHi: 'Accessibility चालू करें',
      bodyEn: 'Saarthi needs Accessibility permission to highlight controls and float over other apps.\n\n'
          'Tap the button below, find "Saarthi" in the list, and turn it on.',
      bodyTa: 'மற்ற செயலிகளின் மேல் வழிகாட்ட Saarthi-க்கு Accessibility அனுமதி தேவை.\n\n'
          'கீழே உள்ள பொத்தானை tap செய்து, பட்டியலில் "Saarthi" என்பதைத் தேர்ந்தெடுத்து இயக்கவும்.',
      bodyHi: 'अन्य ऐप्स के ऊपर फ़्लोटिंग गाइड दिखाने के लिए सारथी को Accessibility अनुमति चाहिए।\n\n'
          'नीचे बटन दबाएँ, सूची में "Saarthi" चुनें और इसे चालू करें।',
      sayEn: 'Please turn on Saarthi in Accessibility, so I can show you where to tap.',
      sayTa: 'எங்கே தட்ட வேண்டும் என்று காட்ட, Accessibility-ல் சாரதியை இயக்குங்கள்.',
      sayHi: 'कहाँ दबाना है यह दिखाने के लिए, Accessibility में सारथी चालू करें।',
      actionEn: 'Open Accessibility Settings',
      actionTa: 'Accessibility Settings திற',
      actionHi: 'Accessibility सेटिंग्स खोलें',
    ),
    _OnboardingStep(
      titleEn: 'Floating Bubble Permission',
      titleTa: 'மிதக்கும் குமிழி அனுமதி',
      titleHi: 'फ़्लोटिंग बबल अनुमति',
      bodyEn: 'Allow Saarthi to display a floating guide bubble when you switch to WhatsApp or other apps.',
      bodyTa: 'நீங்கள் WhatsApp அல்லது பிற செயலிகளுக்கு செல்லும்போது மிதக்கும் வழிகாட்டி தெரிய அனுமதி அளிக்கவும்.',
      bodyHi: 'जब आप WhatsApp या अन्य ऐप्स पर जाएँ, तब फ़्लोटिंग गाइड दिखाने की अनुमति दें।',
      sayEn: 'Now let me show up over other apps.',
      sayTa: 'இப்போது மற்ற செயலிகளின் மேல் தோன்ற அனுமதி கொடுங்கள்.',
      sayHi: 'अब दूसरे ऐप्स के ऊपर दिखने की अनुमति दें।',
      actionEn: 'Allow Display Over Apps',
      actionTa: 'Display Over Apps அனுமதிக்க',
      actionHi: 'ओवरले अनुमति दें',
    ),
    _OnboardingStep(
      titleEn: 'Microphone Permission',
      titleTa: 'Microphone அனுமதி',
      titleHi: 'माइक्रोफ़ोन अनुमति',
      bodyEn: 'Saarthi needs your microphone to hear your voice commands.\n\n'
          'Your voice is processed securely and never stored on our servers.',
      bodyTa: 'உங்கள் குரல் கட்டளைகளை கேட்க Saarthi-க்கு microphone தேவை.',
      bodyHi: 'आपकी आवाज़ सुनने के लिए सारथी को माइक्रोफ़ोन चाहिए।',
      sayEn: 'Let me hear you. Please allow the microphone.',
      sayTa: 'உங்கள் குரலைக் கேட்க, மைக்கை அனுமதியுங்கள்.',
      sayHi: 'आपकी आवाज़ सुनने के लिए माइक की अनुमति दें।',
      actionEn: 'Allow Microphone',
      actionTa: 'Microphone அனுமதிக்க',
      actionHi: 'माइक्रोफ़ोन की अनुमति दें',
    ),
    _OnboardingStep(
      titleEn: 'Notifications',
      titleTa: 'அறிவிப்புகள்',
      titleHi: 'सूचनाएँ (Notifications)',
      bodyEn: 'Saarthi shows a notification while floating outside the app so Android keeps it active.',
      bodyTa: 'வெளியில் இயங்கும்போது Saarthi தொடர்ந்து செயல்பட notifications தேவை.',
      bodyHi: 'बाहर फ़्लोट करते समय सारथी को चालू रखने के लिए नोटिफिकेशन अनुमति ज़रूरी है।',
      sayEn: 'One last thing: please allow notifications.',
      sayTa: 'கடைசியாக, அறிவிப்புகளை அனுமதியுங்கள்.',
      sayHi: 'आख़िरी बात, सूचनाओं की अनुमति दें।',
      actionEn: 'Allow Notifications',
      actionTa: 'Notifications அனுமதிக்க',
      actionHi: 'सूचनाओं की अनुमति दें',
    ),
    _OnboardingStep(
      titleEn: 'Ready to Guide',
      titleTa: 'வழிகாட்ட தயார்',
      titleHi: 'गाइड करने के लिए तैयार',
      bodyEn: 'All set! Ask Saarthi by voice or message chat. While guiding, Saarthi works in many apps.',
      bodyTa: 'எல்லாம் தயார்! குரல் அல்லது செய்தி மூலம் கேளுங்கள். வழிகாட்டும்போது சாரதி பல செயலிகளில் வேலை செய்யும்.',
      bodyHi: 'सब तैयार है! आवाज़ या चैट से पूछें। मार्गदर्शन के दौरान सारथी कई ऐप में काम करता है।',
      sayEn: 'All set! Just tap the mic and ask me anything.',
      sayTa: 'எல்லாம் தயார்! மைக்கைத் தட்டி என்னிடம் கேளுங்கள்.',
      sayHi: 'सब तैयार है! माइक दबाइए और मुझसे कुछ भी पूछिए।',
      actionEn: 'Continue',
      actionTa: 'தொடரவும்',
      actionHi: 'आगे बढ़ें',
    ),
  ];

  Future<void> _onAction() async {
    switch (_step) {
      case 1:
        await SaarthiBridge.openAccessibilitySettings();
      case 2:
        await SaarthiBridge.openOverlaySettings();
      case 3:
        try {
          await Permission.microphone.request();
        } catch (_) {}
      case 4:
        try {
          await Permission.notification.request();
        } catch (_) {}
    }

    if (!mounted) return;
    await _advance();
  }

  void _skipStep() {
    _advance();
  }

  /// B-09: "Not now" on Welcome opens Home in limited mode. Onboarding is not marked done, so it
  /// returns next launch; Home's "Setup needed" card explains what is missing meanwhile.
  void _notNow() {
    Navigator.of(context).pushReplacementNamed('/home');
  }

  void _openConsentThenHome() {
    Navigator.of(context).pushReplacement(
      MaterialPageRoute(
        builder: (ctx) => ConsentScreen(
          onAccepted: ({required consentTrace, required visualFallback}) {
            // U21a: keep the phone's Smart sight setting in step with this consent (was server only).
            SettingsStore.save(SettingsStore.current.value.copyWith(smartSight: visualFallback));
            SaarthiBackendApi().updateConsentPreferences(
              lang: appLanguage.value,
              consentTrace: consentTrace,
              visualFallback: visualFallback,
            );
            SharedPreferences.getInstance().then((p) => p.setBool(kOnboardingDoneKey, true)).catchError((_) => false);
            Navigator.of(ctx).pushReplacementNamed('/home');
          },
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    if (_checking) {
      return const Scaffold(body: SizedBox.shrink());
    }
    final step = _steps[_step];
    return ValueListenableBuilder<AppLanguage>(
      valueListenable: appLanguage,
      builder: (context, lang, _) {
        final title = pickLang(lang, en: step.titleEn, ta: step.titleTa, hi: step.titleHi);
        final body = pickLang(lang, en: step.bodyEn, ta: step.bodyTa, hi: step.bodyHi);
        final actionLabel = pickLang(lang, en: step.actionEn, ta: step.actionTa, hi: step.actionHi);
        _speakStep(pickLang(lang, en: step.sayEn, ta: step.sayTa, hi: step.sayHi), lang);
        final cancelLabel =
            step.cancelEn == null ? null : pickLang(lang, en: step.cancelEn!, ta: step.cancelTa!, hi: step.cancelHi!);

        final p = SaarthiPalette.of(context);
        // Short screens keep the language rows and buttons in view: smaller hero, no landscape.
        final compact = MediaQuery.sizeOf(context).height < 760;
        return Scaffold(
          body: SafeArea(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Padding(
                  padding: const EdgeInsets.fromLTRB(SaarthiSpace.xl, SaarthiSpace.md, SaarthiSpace.xl, 0),
                  child: ClipRRect(
                    borderRadius: BorderRadius.circular(SaarthiRadius.chip),
                    child: LinearProgressIndicator(
                      value: (_step + 1) / _steps.length,
                      minHeight: 6,
                      backgroundColor: p.card,
                    ),
                  ),
                ),
                Expanded(
                  child: Stack(
                    children: [
                      const Positioned(right: -6, top: 0, child: LeafSprig()),
                      SingleChildScrollView(
                        padding: const EdgeInsets.fromLTRB(SaarthiSpace.xl, SaarthiSpace.lg, SaarthiSpace.xl, 0),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: [
                            if (_step == 0) ...[
                              if (compact)
                                const Center(child: SaarthiWordmark(size: 34))
                              else ...[
                                const SizedBox(height: SaarthiSpace.lg),
                                const Center(child: SaarthiFlower(size: 120)),
                                const SizedBox(height: SaarthiSpace.md),
                                Text(
                                  'Saarthi',
                                  textAlign: TextAlign.center,
                                  style: TextStyle(
                                      fontFamily: kSerifFamily,
                                      fontFamilyFallback: kSerifFallback,
                                      fontSize: 52,
                                      fontWeight: FontWeight.w700,
                                      color: p.ink),
                                ),
                              ],
                              if (!compact) ...[
                                const SizedBox(height: SaarthiSpace.sm),
                                Text(
                                  pickLang(lang,
                                      en: 'Your everyday companion on the smartphone',
                                      ta: 'ஸ்மார்ட்போனில் உங்கள் அன்றாடத் துணை',
                                      hi: 'स्मार्टफ़ोन पर आपका रोज़ का साथी'),
                                  textAlign: TextAlign.center,
                                  style: TextStyle(fontSize: 24, color: p.ink, height: 1.3),
                                ),
                              ],
                              SizedBox(height: compact ? SaarthiSpace.md : SaarthiSpace.xxl),
                              Text(
                                pickLang(lang,
                                    en: 'Choose your language',
                                    ta: 'உங்கள் மொழியைத் தேர்ந்தெடுக்கவும்',
                                    hi: 'अपनी भाषा चुनें'),
                                textAlign: TextAlign.center,
                                style: Theme.of(context).textTheme.headlineMedium,
                              ),
                              const SizedBox(height: SaarthiSpace.xs),
                              Text(
                                pickLang(lang,
                                    en: 'We will speak and guide you in the language you prefer.',
                                    ta: 'நீங்கள் விரும்பும் மொழியில் பேசி வழிகாட்டுவோம்.',
                                    hi: 'हम आपकी पसंद की भाषा में बोलेंगे और राह दिखाएँगे।'),
                                textAlign: TextAlign.center,
                                style: TextStyle(fontSize: SaarthiType.body, color: p.inkMuted, height: 1.4),
                              ),
                              const SizedBox(height: SaarthiSpace.lg),
                              LanguageSelectorSection(
                                selected: lang,
                                showTitle: false,
                                onChanged: (selected) => appLanguage.setLanguage(selected),
                              ),
                              VoiceTestCard(
                                lang: lang,
                                speak: (text) => _say(text, lang.code),
                                slower: _slower,
                                louder: SaarthiBridge.showVolumePanel,
                                onHeard: () async {
                                  try {
                                    final prefs = await SharedPreferences.getInstance();
                                    await prefs.setBool(kVoiceTestDoneKey, true);
                                  } catch (_) {}
                                },
                              ),
                              const SizedBox(height: SaarthiSpace.xl),
                            ] else ...[
                              const SizedBox(height: SaarthiSpace.sm),
                              const Align(alignment: Alignment.centerLeft, child: SaarthiWordmark(size: 26)),
                              const SizedBox(height: SaarthiSpace.xl),
                              Align(
                                alignment: Alignment.centerLeft,
                                child: IconBadge(icon: _stepIcons[_step], size: 76),
                              ),
                              const SizedBox(height: SaarthiSpace.lg),
                            ],
                            Container(
                              padding: _step == 0 ? const EdgeInsets.all(SaarthiSpace.lg) : EdgeInsets.zero,
                              decoration: _step == 0 ? softCard(p) : null,
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.stretch,
                                children: [
                                  Text(
                                    title,
                                    style: _step == 0
                                        ? Theme.of(context).textTheme.titleLarge
                                        : const TextStyle(fontSize: 32, fontWeight: FontWeight.w700, height: 1.2),
                                  ),
                                  const SizedBox(height: SaarthiSpace.md),
                                  Text(body, style: TextStyle(fontSize: 18, height: 1.45, color: p.ink)),
                                ],
                              ),
                            ),
                            const SizedBox(height: SaarthiSpace.lg),
                          ],
                        ),
                      ),
                    ],
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.fromLTRB(SaarthiSpace.xl, SaarthiSpace.md, SaarthiSpace.xl, 0),
                  child: FilledButton(
                    onPressed: _onAction,
                    style: FilledButton.styleFrom(
                      minimumSize: const Size.fromHeight(64),
                      textStyle: kBigButtonText,
                    ),
                    child: Row(
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: [
                        Flexible(child: Text(actionLabel, textAlign: TextAlign.center)),
                        const SizedBox(width: SaarthiSpace.md),
                        const Icon(Icons.arrow_forward_rounded, size: 28),
                      ],
                    ),
                  ),
                ),
                if (cancelLabel != null)
                  TextButton(
                    onPressed: _notNow,
                    child: Text(cancelLabel, style: const TextStyle(fontSize: 18)),
                  )
                else if (_step > 0 && _step < _steps.length - 1)
                  TextButton(
                    onPressed: _skipStep,
                    child: Text(
                      pickLang(lang, en: 'Skip for now', ta: 'இப்போதைக்கு தவிர்', hi: 'अभी छोड़ें'),
                      style: const TextStyle(fontSize: 18),
                    ),
                  )
                else
                  const SizedBox(height: SaarthiSpace.md),
                if (!compact) const LandscapeFooter(height: 90),
              ],
            ),
          ),
        );
      },
    );
  }

  static const _stepIcons = <IconData>[
    Icons.favorite_rounded,
    Icons.accessibility_new_rounded,
    Icons.bubble_chart_rounded,
    Icons.mic_rounded,
    Icons.notifications_active_rounded,
    Icons.check_circle_rounded,
  ];
}

class _OnboardingStep {
  const _OnboardingStep({
    required this.titleEn,
    required this.titleTa,
    required this.titleHi,
    required this.bodyEn,
    required this.bodyTa,
    required this.bodyHi,
    required this.sayEn,
    required this.sayTa,
    required this.sayHi,
    required this.actionEn,
    required this.actionTa,
    required this.actionHi,
    this.cancelEn,
    this.cancelTa,
    this.cancelHi,
  });

  final String titleEn;
  final String titleTa;
  final String titleHi;
  final String bodyEn;
  final String bodyTa;
  final String bodyHi;
  /// One short, warm line spoken aloud for this step (the screen keeps the full text).
  final String sayEn;
  final String sayTa;
  final String sayHi;
  final String actionEn;
  final String actionTa;
  final String actionHi;
  final String? cancelEn;
  final String? cancelTa;
  final String? cancelHi;
}
