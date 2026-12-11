import 'dart:async';

import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../../core/app_language.dart';
import '../../core/backend_api.dart';
import '../../core/design_tokens.dart';
import '../../core/saarthi_bridge.dart';
import '../../core/saarthi_ui.dart';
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
    // The orb itself is handled once, in main.dart (U17).
    if (state == AppLifecycleState.resumed) {
      _refreshPermissions();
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
        final hour = DateTime.now().hour;
        final greeting = hour < 12
            ? pickLang(lang, en: 'Good morning!', ta: 'காலை வணக்கம்!', hi: 'सुप्रभात!')
            : hour < 17
                ? pickLang(lang, en: 'Good afternoon!', ta: 'மதிய வணக்கம்!', hi: 'नमस्कार!')
                : pickLang(lang, en: 'Good evening!', ta: 'மாலை வணக்கம்!', hi: 'शुभ संध्या!');
        return Scaffold(
          body: SafeArea(
            child: SingleChildScrollView(
              padding: const EdgeInsets.only(bottom: SaarthiSpace.md),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Padding(
                    padding: const EdgeInsets.fromLTRB(SaarthiSpace.lg, SaarthiSpace.sm, SaarthiSpace.md, 0),
                    child: Row(
                      children: [
                        Expanded(
                          child: Align(
                            alignment: Alignment.centerLeft,
                            child: SaarthiWordmark(
                              size: 30,
                              label: pickLang(lang, en: 'Saarthi', ta: 'சாரதி', hi: 'सारथी'),
                            ),
                          ),
                        ),
                        SoftIconButton(
                          icon: Icons.history_rounded,
                          tooltip: pickLang(lang, en: 'History', ta: 'வரலாறு', hi: 'इतिहास'),
                          onPressed: () => _openTabOrPush(2, const HistoryScreen()),
                        ),
                        SoftIconButton(
                          icon: Icons.settings_outlined,
                          tooltip: pickLang(lang, en: 'Settings', ta: 'அமைப்புகள்', hi: 'सेटिंग्स'),
                          onPressed: () => _openTabOrPush(3, const PreferencesScreen()),
                        ),
                      ],
                    ),
                  ),
                  Padding(
                    padding: const EdgeInsets.symmetric(horizontal: SaarthiSpace.lg),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        const SizedBox(height: SaarthiSpace.md),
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
                        Row(
                          children: [
                            Flexible(
                              child: Text(
                                greeting,
                                style: TextStyle(
                                    fontFamily: kSerifFamily,
                                    fontFamilyFallback: kSerifFallback,
                                    fontSize: 34,
                                    fontWeight: FontWeight.w700,
                                    color: p.ink),
                              ),
                            ),
                            const SizedBox(width: SaarthiSpace.sm),
                            ExcludeSemantics(
                              child: Icon(hour < 17 ? Icons.wb_sunny_rounded : Icons.nights_stay_rounded,
                                  color: p.accent, size: 34),
                            ),
                          ],
                        ),
                        const SizedBox(height: SaarthiSpace.xs),
                        Text(
                          pickLang(lang, en: "I'm Saarthi.", ta: 'நான் சாரதி.', hi: 'मैं सारथी हूँ।'),
                          style: TextStyle(fontSize: 22, color: p.ink),
                        ),
                        Text(
                          pickLang(lang,
                              en: 'How can I help you today?',
                              ta: 'இன்று நான் எப்படி உதவலாம்?',
                              hi: 'आज मैं आपकी क्या मदद करूँ?'),
                          style: TextStyle(fontSize: 22, color: p.ink, height: 1.35),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: SaarthiSpace.lg),
                  _AskButton(
                    label: pickLang(lang, en: 'Ask Saarthi', ta: 'சாரதியிடம் கேளுங்கள்', hi: 'सारथी से पूछें'),
                    hint: pickLang(lang, en: 'Tap and speak', ta: 'தட்டி பேசுங்கள்', hi: 'दबाकर बोलिए'),
                    onTap: () => _openChat(startListening: true),
                  ),
                  const SizedBox(height: SaarthiSpace.xl),
                  Padding(
                    padding: const EdgeInsets.symmetric(horizontal: SaarthiSpace.lg),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        _TileGrid(children: [
                          _HomeTile(
                            key: const Key('home_call_tile'),
                            icon: Icons.call_rounded,
                            label: pickLang(lang, en: 'Make a call', ta: 'அழைப்பு செய்', hi: 'कॉल करें'),
                            onTap: () => _openChat(
                              initialPrompt: pickLang(lang,
                                  en: 'Help me make a phone call',
                                  ta: 'ஃபோன் அழைப்பு செய்ய உதவுங்கள்',
                                  hi: 'फ़ोन कॉल करने में मदद करें'),
                            ),
                          ),
                          _HomeTile(
                            key: const Key('home_open_app_tile'),
                            icon: Icons.grid_view_rounded,
                            label: pickLang(lang, en: 'Open an app', ta: 'ஆப்பைத் திற', hi: 'ऐप खोलें'),
                            onTap: () => _openChat(
                              initialPrompt: pickLang(lang,
                                  en: 'Help me open an app',
                                  ta: 'ஒரு ஆப்பைத் திறக்க உதவுங்கள்',
                                  hi: 'ऐप खोलने में मदद करें'),
                            ),
                          ),
                          _HomeTile(
                            key: const Key('home_message_chat_btn'),
                            icon: Icons.chat_bubble_outline_rounded,
                            label: pickLang(lang, en: 'Message Chat', ta: 'செய்தி உரையாடல்', hi: 'मैसेज चैट'),
                            onTap: () => _openChat(),
                          ),
                          _HomeTile(
                            key: const Key('home_practice_btn'),
                            icon: Icons.menu_book_rounded,
                            label: pickLang(lang, en: 'Learn something', ta: 'ஏதாவது கற்க', hi: 'कुछ सीखें'),
                            onTap: _openPractice,
                          ),
                        ]),
                        if (_lastTaskPrompt != null) ...[
                          const SizedBox(height: SaarthiSpace.md),
                          SaarthiMenuTile(
                            key: const Key('home_continue_last_btn'),
                            icon: Icons.replay_rounded,
                            title: pickLang(lang,
                                en: 'Continue: $_lastTaskPrompt',
                                ta: 'தொடரவும்: $_lastTaskPrompt',
                                hi: 'जारी रखें: $_lastTaskPrompt'),
                            onTap: () => _openChat(initialPrompt: _lastTaskPrompt),
                          ),
                        ],
                      ],
                    ),
                  ),
                  const LandscapeFooter(height: 110),
                ],
              ),
            ),
          ),
        );
      },
    );
  }
}

/// Two columns of equal-height tiles; drops to one column when text is very large.
class _TileGrid extends StatelessWidget {
  const _TileGrid({required this.children});

  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    final bigText = MediaQuery.textScalerOf(context).scale(10) > 16;
    if (bigText) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (final c in children) Padding(padding: const EdgeInsets.only(bottom: SaarthiSpace.md), child: c),
        ],
      );
    }
    final rows = <Widget>[];
    for (var i = 0; i < children.length; i += 2) {
      rows.add(Padding(
        padding: const EdgeInsets.only(bottom: SaarthiSpace.md),
        child: IntrinsicHeight(
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Expanded(child: children[i]),
              const SizedBox(width: SaarthiSpace.md),
              Expanded(child: i + 1 < children.length ? children[i + 1] : const SizedBox.shrink()),
            ],
          ),
        ),
      ));
    }
    return Column(children: rows);
  }
}

/// Soft square tile with a big icon and a short label.
class _HomeTile extends StatelessWidget {
  const _HomeTile({super.key, required this.icon, required this.label, required this.onTap});

  final IconData icon;
  final String label;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    return Semantics(
      button: true,
      label: label,
      excludeSemantics: true,
      child: DecoratedBox(
        decoration: softCard(p),
        child: Material(
          color: Colors.transparent,
          child: InkWell(
            borderRadius: BorderRadius.circular(SaarthiRadius.card),
            onTap: onTap,
            child: ConstrainedBox(
              constraints: const BoxConstraints(minHeight: 128),
              child: Padding(
                padding: const EdgeInsets.all(SaarthiSpace.md),
                child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    Icon(icon, color: p.primary, size: 44),
                    const SizedBox(height: SaarthiSpace.sm),
                    Text(
                      label,
                      textAlign: TextAlign.center,
                      style: TextStyle(fontSize: 20, fontWeight: SaarthiType.bold, color: p.ink, height: 1.2),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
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
                      pickLang(lang,
                          en: 'Smart sight on', ta: 'ஸ்மார்ட் பார்வை இயக்கத்தில்', hi: 'स्मार्ट दृष्टि चालू'),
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

/// The one primary action: a large mic circle with soft halo, then "Tap and speak".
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
      child: Column(
        children: [
          Container(
            width: 220,
            height: 220,
            decoration: BoxDecoration(shape: BoxShape.circle, color: p.accent.withValues(alpha: 0.12)),
            alignment: Alignment.center,
            child: Container(
              width: 190,
              height: 190,
              decoration: BoxDecoration(shape: BoxShape.circle, color: p.accent.withValues(alpha: 0.16)),
              alignment: Alignment.center,
              child: Material(
                key: const Key('primary_action'),
                color: p.primary,
                shape: const CircleBorder(),
                elevation: 6,
                shadowColor: p.primary.withValues(alpha: 0.4),
                child: InkWell(
                  customBorder: const CircleBorder(),
                  onTap: onTap,
                  child: SizedBox.square(
                    dimension: 156,
                    child: Icon(Icons.mic_none_rounded, color: p.onPrimary, size: 84),
                  ),
                ),
              ),
            ),
          ),
          const SizedBox(height: SaarthiSpace.sm),
          Text(label, style: TextStyle(fontSize: SaarthiType.title, fontWeight: SaarthiType.bold, color: p.ink)),
          const SizedBox(height: SaarthiSpace.xs),
          Material(
            color: p.card,
            shape: const StadiumBorder(),
            child: InkWell(
              customBorder: const StadiumBorder(),
              onTap: onTap,
              child: Padding(
                padding: const EdgeInsets.symmetric(horizontal: SaarthiSpace.xl, vertical: SaarthiSpace.md),
                child: Text(hint, style: TextStyle(fontSize: 20, color: p.ink)),
              ),
            ),
          ),
        ],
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
      decoration: softCard(p),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              IconBadge(icon: Icons.settings_accessibility_rounded, size: 44),
              const SizedBox(width: SaarthiSpace.md),
              Expanded(child: Text(title, style: Theme.of(context).textTheme.titleMedium)),
            ],
          ),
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
              if (a11yOff) OutlinedButton(onPressed: SaarthiBridge.openAccessibilitySettings, child: Text(a11yName)),
              if (overlayOff) OutlinedButton(onPressed: SaarthiBridge.openOverlaySettings, child: Text(overlayName)),
            ],
          ),
        ],
      ),
    );
  }
}
