import 'package:flutter/material.dart';

import '../../core/app_language.dart';
import '../conversation/chat_screen.dart';
import '../history/history_screen.dart';
import '../home/home_screen.dart';
import '../home/starter_curriculum_screen.dart';
import '../preferences/preferences_screen.dart';

/// Bottom-navigation shell: Home, Learn, History, Settings (target design).
class AppShell extends StatefulWidget {
  const AppShell({super.key, this.initialIndex = 0, this.accessibilityEnabled});

  final int initialIndex;

  /// Test override passed to Home; null queries live permission status.
  final bool? accessibilityEnabled;

  @override
  State<AppShell> createState() => AppShellState();
}

class AppShellState extends State<AppShell> {
  static const home = 0, learn = 1, history = 2, settings = 3;
  late int _index = widget.initialIndex;

  void select(int index) => setState(() => _index = index);

  void _openChat(String prompt) {
    Navigator.of(context).push(
      MaterialPageRoute<void>(builder: (_) => ChatScreen(initialPrompt: prompt)),
    );
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<AppLanguage>(
      valueListenable: appLanguage,
      builder: (context, lang, _) {
        final tabs = <Widget>[
          HomeScreen(accessibilityEnabled: widget.accessibilityEnabled, onOpenTab: select),
          StarterCurriculumScreen(onSelectTask: _openChat),
          const HistoryScreen(),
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
