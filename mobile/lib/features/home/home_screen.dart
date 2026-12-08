import 'dart:async';

import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../../core/app_language.dart';
import '../../core/backend_api.dart';
import '../../core/design_tokens.dart';
import '../../core/saarthi_bridge.dart';
import '../../core/settings_store.dart';
import '../conversation/chat_screen.dart';
import '../history/history_screen.dart';
import '../language/language_picker.dart';
import '../preferences/preferences_screen.dart';
import 'starter_curriculum_screen.dart';

/// Home (U4): title bar with History and Settings, current-language chip, readiness chip,
/// headline, one primary action (Ask Saarthi), secondary Message Chat, tertiary practice link.
class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key, this.accessibilityEnabled, this.onOpenTab});

  /// Optional override for widget tests; when null, queries live native status.
  final bool? accessibilityEnabled;

  /// When hosted in the AppShell, History/Settings switch tabs instead of pushing a screen.
  final ValueChanged<int>? onOpenTab;

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> with WidgetsBindingObserver {
  bool _a11yEnabled = true;
  bool _overlayEnabled = true;
  String? _lastTaskPrompt;

  static const String _lastTaskPrefKey = 'saarthi_last_task_prompt';

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    unawaited(SaarthiBackendApi.shared.prewarmSession(appLanguage.value));
    _refreshPermissions();
    _loadLastTask();
  }

  Future<void> _loadLastTask() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      final saved = prefs.getString(_lastTaskPrefKey)?.trim();
      if (!mounted) return;
      setState(() => _lastTaskPrompt = (saved != null && saved.isNotEmpty) ? saved : null);
    } catch (_) {}
  }

  Future<void> _rememberLastTask(String prompt) async {
    final cleaned = prompt.trim();
    if (cleaned.isEmpty) return;
    try {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setString(_lastTaskPrefKey, cleaned);
    } catch (_) {}
    if (!mounted) return;
    setState(() => _lastTaskPrompt = cleaned);
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _refreshPermissions();
    } else if (state == AppLifecycleState.paused) {
      SaarthiBridge.showFloatingBubble();
    }
  }

  Future<void> _refreshPermissions() async {
    if (widget.accessibilityEnabled != null) {
      setState(() {
        _a11yEnabled = widget.accessibilityEnabled!;
        _overlayEnabled = widget.accessibilityEnabled!;
      });
      return;
    }
    final status = await SaarthiBridge.getPermissionsStatus();
    if (!mounted) return;
    setState(() {
      _a11yEnabled = status['accessibility'] ?? false;
      _overlayEnabled = status['overlay'] ?? false;
    });
  }

  Future<void> _openChat({String? initialPrompt, bool startListening = false}) async {
    await Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => ChatScreen(initialPrompt: initialPrompt, startListening: startListening),
      ),
    );
    await _loadLastTask();
  }

  void _openTabOrPush(int tab, Widget screen) {
    if (widget.onOpenTab != null) {
      widget.onOpenTab!(tab);
    } else {
      Navigator.of(context).push(MaterialPageRoute<void>(builder: (_) => screen));
    }
  }

  void _openPractice() {
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => StarterCurriculumScreen(
          onSelectTask: (prompt) {
            Navigator.of(context).pop();
            unawaited(_rememberLastTask(prompt));
            _openChat(initialPrompt: prompt);
          },
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final a11yOff = !_a11yEnabled;
    final overlayOff = !_overlayEnabled;
    final needsSetup = a11yOff || overlayOff;
    final p = SaarthiPalette.of(context);

    return ValueListenableBuilder<AppLanguage>(
      valueListenable: appLanguage,
      builder: (context, lang, _) {
        return Scaffold(
          appBar: AppBar(
            titleSpacing: SaarthiSpace.lg,
            title: Text(pickLang(lang, en: 'Saarthi', ta: 'சாரதி', hi: 'सारथी')),
            actions: [
              IconButton(
                icon: const Icon(Icons.history_rounded),
                tooltip: pickLang(lang, en: 'History', ta: 'வரலாறு', hi: 'इतिहास'),
                onPressed: () => _openTabOrPush(2, const HistoryScreen()),
              ),
              IconButton(
                icon: const Icon(Icons.settings_outlined),
                tooltip: pickLang(lang, en: 'Settings', ta: 'அமைப்புகள்', hi: 'सेटिंग्स'),
                onPressed: () => _openTabOrPush(3, const PreferencesScreen()),
              ),
              const SizedBox(width: SaarthiSpace.sm),
            ],
          ),
          body: SafeArea(
            top: false,
            child: SingleChildScrollView(
              padding: const EdgeInsets.fromLTRB(SaarthiSpace.lg, SaarthiSpace.xs, SaarthiSpace.lg, SaarthiSpace.xl),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Wrap(
                    spacing: SaarthiSpace.sm,
                    runSpacing: SaarthiSpace.sm,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    children: [
                      _LanguageChip(lang: lang, onTap: () => showLanguagePicker(context)),
                      _StatusChip(lang: lang, ready: !needsSetup),
                      // U16c: Smart sight is never on silently.
                      ValueListenableBuilder<SaarthiSettings>(
                        valueListenable: SettingsStore.current,
                        builder: (context, s, _) => s.smartSight
                            ? _SmartSightChip(
                                lang: lang,
                                onTap: () => _openTabOrPush(3, const PreferencesScreen()),
                              )
                            : const SizedBox.shrink(),
                      ),
                    ],
                  ),
                  if (needsSetup) ...[
                    const SizedBox(height: SaarthiSpace.lg),
                    _SetupCard(lang: lang, a11yOff: a11yOff, overlayOff: overlayOff),
                  ],
                  const SizedBox(height: SaarthiSpace.xl),
                  Text(
                    pickLang(lang,
                        en: 'How can I help you today?',
                        ta: 'இன்று நான் எப்படி உதவலாம்?',
                        hi: 'आज मैं आपकी क्या मदद करूँ?'),
                    style: Theme.of(context).textTheme.headlineMedium,
                  ),
                  const SizedBox(height: SaarthiSpace.sm),
                  Text(
                    pickLang(lang,
                        en: "Say it. I'll show you where to tap.",
                        ta: 'சொல்லுங்கள். எங்கே தட்டுவது என்று காட்டுவேன்.',
                        hi: 'बोलिए। मैं दिखाऊँगा कहाँ दबाना है।'),
                    style: TextStyle(fontSize: SaarthiType.body, height: 1.4, color: p.inkMuted),
                  ),
                  const SizedBox(height: SaarthiSpace.xl),
                  _AskButton(
                    label: pickLang(lang, en: 'Ask Saarthi', ta: 'சாரதியிடம் கேளுங்கள்', hi: 'सारथी से पूछें'),
                    hint: pickLang(lang, en: 'Tap and speak', ta: 'தட்டி பேசுங்கள்', hi: 'दबाकर बोलिए'),
                    onTap: () => _openChat(startListening: true),
                  ),
                  const SizedBox(height: SaarthiSpace.md),
                  OutlinedButton.icon(
                    key: const Key('home_message_chat_btn'),
                    onPressed: () => _openChat(),
                    style: OutlinedButton.styleFrom(
                      minimumSize: const Size.fromHeight(SaarthiSize.primaryButton),
                      side: BorderSide(color: p.outline, width: 1.5),
                    ),
                    icon: const Icon(Icons.chat_bubble_outline_rounded),
                    label: Text(pickLang(lang, en: 'Message Chat', ta: 'செய்தி உரையாடல்', hi: 'मैसेज चैट')),
                  ),
                  const SizedBox(height: SaarthiSpace.md),
                  TextButton.icon(
                    key: const Key('home_practice_btn'),
                    onPressed: _openPractice,
                    style: TextButton.styleFrom(
                      backgroundColor: p.card,
                      minimumSize: const Size.fromHeight(SaarthiSize.primaryButton),
                      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(SaarthiRadius.control)),
                    ),
                    icon: const Icon(Icons.school_outlined),
                    label: Text(pickLang(lang,
                        en: 'First 15 Phone Skills · Practice',
                        ta: 'முதல் 15 ஃபோன் திறன்கள் · பயிற்சி',
                        hi: 'पहली 15 फ़ोन कलाएँ · अभ्यास')),
                  ),
                  if (_lastTaskPrompt != null) ...[
                    const SizedBox(height: SaarthiSpace.md),
                    TextButton.icon(
                      key: const Key('home_continue_last_btn'),
                      onPressed: () => _openChat(initialPrompt: _lastTaskPrompt),
                      icon: const Icon(Icons.replay_rounded),
                      label: Text(
                        pickLang(lang,
                            en: 'Continue: $_lastTaskPrompt',
                            ta: 'தொடரவும்: $_lastTaskPrompt',
                            hi: 'जारी रखें: $_lastTaskPrompt'),
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                  ],
                ],
              ),
            ),
          ),
        );
      },
    );
  }
}

/// Current language; opens the picker grid.
class _LanguageChip extends StatelessWidget {
  const _LanguageChip({required this.lang, required this.onTap});

  final AppLanguage lang;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    return Semantics(
      button: true,
      label: pickLang(lang, en: 'Language', ta: 'மொழி', hi: 'भाषा'),
      child: Material(
        color: p.surface,
        shape: StadiumBorder(side: BorderSide(color: p.outline)),
        child: InkWell(
          key: const Key('home_language_chip'),
          customBorder: const StadiumBorder(),
          onTap: onTap,
          child: ConstrainedBox(
            constraints: const BoxConstraints(minHeight: SaarthiSize.minTarget),
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: SaarthiSpace.lg),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Icon(Icons.translate_rounded, size: 20, color: p.primary),
                  const SizedBox(width: SaarthiSpace.sm),
                  Text(lang.nativeName,
                      style: TextStyle(fontSize: SaarthiType.label, fontWeight: SaarthiType.bold, color: p.ink)),
                  Icon(Icons.expand_more_rounded, color: p.inkMuted),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// Green "Ready to help" when guidance can run; otherwise a neutral "Setup needed" (icon + text, never colour only).
class _StatusChip extends StatelessWidget {
  const _StatusChip({required this.lang, required this.ready});

  final AppLanguage lang;
  final bool ready;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    final fg = ready ? p.success : p.primary;
    return Semantics(
      liveRegion: true,
      child: Container(
        key: const Key('home_ready_badge'),
        constraints: const BoxConstraints(minHeight: SaarthiSize.minTarget),
        padding: const EdgeInsets.symmetric(horizontal: SaarthiSpace.md),
        decoration: ShapeDecoration(
          color: ready ? p.successBg : p.card,
          shape: StadiumBorder(side: BorderSide(color: fg.withValues(alpha: 0.4))),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(ready ? Icons.check_circle_rounded : Icons.info_outline_rounded, size: 20, color: fg),
            const SizedBox(width: SaarthiSpace.sm),
            Flexible(
              child: Text(
                ready
                    ? pickLang(lang, en: 'Ready to help', ta: 'உதவத் தயார்', hi: 'मदद के लिए तैयार')
                    : pickLang(lang, en: 'Setup needed', ta: 'அமைப்பு தேவை', hi: 'सेटअप ज़रूरी'),
                style: TextStyle(fontSize: SaarthiType.label, fontWeight: SaarthiType.bold, color: fg),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// Shown on Home while Smart sight is on. Tap opens Settings to turn it off.
class _SmartSightChip extends StatelessWidget {
  const _SmartSightChip({required this.lang, required this.onTap});

  final AppLanguage lang;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    return Semantics(
      button: true,
      hint: pickLang(lang, en: 'Opens Settings', ta: 'அமைப்புகளைத் திறக்கும்', hi: 'सेटिंग्स खोलता है'),
      child: Material(
        color: p.card,
        shape: StadiumBorder(side: BorderSide(color: p.accentInk.withValues(alpha: 0.4))),
        child: InkWell(
          key: const Key('home_smart_sight_chip'),
          customBorder: const StadiumBorder(),
          onTap: onTap,
          child: ConstrainedBox(
            constraints: const BoxConstraints(minHeight: SaarthiSize.minTarget),
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: SaarthiSpace.md),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Icon(Icons.visibility_outlined, size: 20, color: p.accentInk),
                  const SizedBox(width: SaarthiSpace.sm),
                  Flexible(
                    child: Text(
                      pickLang(lang, en: 'Smart sight on', ta: 'ஸ்மார்ட் பார்வை இயக்கத்தில்', hi: 'स्मार्ट दृष्टि चालू'),
                      style: TextStyle(fontSize: SaarthiType.label, fontWeight: SaarthiType.bold, color: p.accentInk),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// The one primary action: large, mic badge, thumb-reachable.
class _AskButton extends StatelessWidget {
  const _AskButton({required this.label, required this.hint, required this.onTap});

  final String label;
  final String hint;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    return Semantics(
      button: true,
      label: '$label. $hint',
      excludeSemantics: true,
      child: Material(
        key: const Key('primary_action'),
        color: p.primary,
        borderRadius: BorderRadius.circular(SaarthiRadius.card),
        shadowColor: p.primary.withValues(alpha: 0.3),
        elevation: 4,
        child: InkWell(
          borderRadius: BorderRadius.circular(SaarthiRadius.card),
          onTap: onTap,
          child: ConstrainedBox(
            constraints: const BoxConstraints(minHeight: SaarthiSize.primaryButton + 24),
            child: Padding(
              padding: const EdgeInsets.all(SaarthiSpace.lg),
              child: Row(
                children: [
                  Container(
                    width: 56,
                    height: 56,
                    decoration: BoxDecoration(shape: BoxShape.circle, color: p.onPrimary.withValues(alpha: 0.16)),
                    child: Icon(Icons.mic_rounded, color: p.onPrimary, size: 32),
                  ),
                  const SizedBox(width: SaarthiSpace.lg),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(label,
                            style: TextStyle(
                                fontSize: SaarthiType.title, fontWeight: SaarthiType.bold, color: p.onPrimary)),
                        Text(hint, style: TextStyle(fontSize: SaarthiType.label, color: p.onPrimary)),
                      ],
                    ),
                  ),
                  Icon(Icons.arrow_forward_rounded, color: p.onPrimary),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// Shown only when a permission Saarthi needs to guide is missing; names exactly which one.
class _SetupCard extends StatelessWidget {
  const _SetupCard({required this.lang, required this.a11yOff, required this.overlayOff});

  final AppLanguage lang;
  final bool a11yOff;
  final bool overlayOff;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    final a11yName = pickLang(lang, en: 'Accessibility', ta: 'அணுகல்தன்மை', hi: 'एक्सेसिबिलिटी');
    final overlayName =
        pickLang(lang, en: 'Show over other apps', ta: 'பிற ஆப்களின் மேல் காட்டு', hi: 'दूसरे ऐप्स के ऊपर दिखाएँ');
    final title = a11yOff
        ? pickLang(lang,
            en: 'Accessibility is turned off', ta: 'அணுகல்தன்மை அணைக்கப்பட்டுள்ளது', hi: 'एक्सेसिबिलिटी बंद है')
        : pickLang(lang,
            en: '"Show over other apps" is off',
            ta: '"பிற ஆப்களின் மேல் காட்டு" அணைக்கப்பட்டுள்ளது',
            hi: '"दूसरे ऐप्स के ऊपर दिखाएँ" बंद है');
    return Container(
      padding: const EdgeInsets.all(SaarthiSpace.lg),
      decoration: BoxDecoration(
        color: p.card,
        borderRadius: BorderRadius.circular(SaarthiRadius.card),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(title, style: Theme.of(context).textTheme.titleMedium),
          const SizedBox(height: SaarthiSpace.sm),
          Text(
            pickLang(lang,
                en: 'Turn this on so Saarthi can show you where to tap.',
                ta: 'எங்கே தட்டுவது என்று காட்ட இதை இயக்கவும்.',
                hi: 'कहाँ दबाना है दिखाने के लिए इसे चालू करें।'),
            style: TextStyle(fontSize: SaarthiType.body, color: p.inkMuted),
          ),
          const SizedBox(height: SaarthiSpace.md),
          Wrap(
            spacing: SaarthiSpace.sm,
            runSpacing: SaarthiSpace.sm,
            children: [
              if (a11yOff)
                OutlinedButton(onPressed: SaarthiBridge.openAccessibilitySettings, child: Text(a11yName)),
              if (overlayOff) OutlinedButton(onPressed: SaarthiBridge.openOverlaySettings, child: Text(overlayName)),
            ],
          ),
        ],
      ),
    );
  }
}
