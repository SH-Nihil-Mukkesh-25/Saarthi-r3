import 'package:flutter/material.dart';

import '../../companion/companion_bridge.dart';
import '../../companion/family/family_poller.dart';
import '../../core/app_language.dart';
import '../../core/backend_api.dart';
import '../../core/saarthi_bridge.dart';
import '../../core/starter_curriculum.dart';
import '../conversation/chat_screen.dart';
import '../history/history_screen.dart';
import '../home/home_screen.dart';
import '../home/starter_curriculum_screen.dart';
import '../preferences/preferences_screen.dart';

/// Bottom-navigation shell: Home, Learn, History, Settings (target design).
class AppShell extends StatefulWidget {
  const AppShell({
    super.key,
    this.initialIndex = 0,
    this.accessibilityEnabled,
    this.familyPolling = true,
  });

  final int initialIndex;

  /// Test override passed to Home; null queries live permission status.
  final bool? accessibilityEnabled;

  /// Polls the family channel (Family Link) while the app is open. Off in widget tests.
  final bool familyPolling;

  @override
  State<AppShell> createState() => AppShellState();
}

class AppShellState extends State<AppShell> {
  static const home = 0, learn = 1, history = 2, settings = 3;
  late int _index = widget.initialIndex;

  /// Bumped when History / Learn are opened or a chat returns, so they re-read the phone's
  /// task log (a guide may have finished meanwhile).
  int _refresh = 0;

  FamilyPoller? _familyPoller;

  @override
  void initState() {
    super.initState();
    if (widget.familyPolling) {
      _familyPoller = FamilyPoller(
        api: SaarthiBackendApi.shared.familyLink(),
        say: _sayLine,
        onConnected: (name, _) => CompanionBridge.setFamilyLink(name: name),
      )..start();
    }
  }

  @override
  void dispose() {
    _familyPoller?.stop();
    super.dispose();
  }

  /// Speaks a vetted template line in the app language.
  Future<bool> _sayLine(String key, Map<String, String> vars) async {
    final code = appLanguage.value.code;
    final text = await CompanionBridge.getLine(key, code, vars);
    if (text == null) return false;
    await SaarthiBridge.speak(text, code);
    return true;
  }

  void select(int index) => setState(() {
        _index = index;
        if (index == history || index == learn) _refresh++;
      });

  Future<void> _openChat(String prompt, {CurriculumTask? task}) async {
    final lang = appLanguage.value;
    await Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => ChatScreen(
          initialPrompt: prompt,
          curriculumTaskId: task?.id,
          curriculumTaskTitle: task?.titleFor(lang),
        ),
      ),
    );
    if (mounted) setState(() => _refresh++);
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<AppLanguage>(
      valueListenable: appLanguage,
      builder: (context, lang, _) {
        final tabs = <Widget>[
          HomeScreen(accessibilityEnabled: widget.accessibilityEnabled, onOpenTab: select),
          StarterCurriculumScreen(
            key: ValueKey('learn_$_refresh'),
            onSelectTask: _openChat,
            onSelectCurriculumTask: (task, prompt) => _openChat(prompt, task: task),
          ),
          HistoryScreen(key: ValueKey('history_$_refresh')),
          const PreferencesScreen(),
        ];
        return Scaffold(
          body: IndexedStack(index: _index, children: tabs),
          bottomNavigationBar: NavigationBar(
            selectedIndex: _index,
            onDestinationSelected: select,
            labelBehavior: NavigationDestinationLabelBehavior.alwaysShow,
            destinations: [
              NavigationDestination(
                icon: const Icon(Icons.home_outlined),
                selectedIcon: const Icon(Icons.home_rounded),
                label: pickLang(lang, en: 'Home', ta: 'முகப்பு', hi: 'होम'),
              ),
              NavigationDestination(
                icon: const Icon(Icons.menu_book_outlined),
                selectedIcon: const Icon(Icons.menu_book_rounded),
                label: pickLang(lang, en: 'Learn', ta: 'கற்க', hi: 'सीखें'),
              ),
              NavigationDestination(
                icon: const Icon(Icons.history_rounded),
                selectedIcon: const Icon(Icons.history_toggle_off_rounded),
                label: pickLang(lang, en: 'History', ta: 'வரலாறு', hi: 'इतिहास'),
              ),
              NavigationDestination(
                icon: const Icon(Icons.settings_outlined),
                selectedIcon: const Icon(Icons.settings_rounded),
                label: pickLang(lang, en: 'Settings', ta: 'அமைப்புகள்', hi: 'सेटिंग्स'),
              ),
            ],
          ),
        );
      },
    );
  }
}
