import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

import 'core/app_language.dart';
import 'core/app_theme.dart';
import 'core/saarthi_bridge.dart';
import 'core/settings_store.dart';
import 'features/conversation/chat_screen.dart';
import 'features/shell/app_shell.dart';
import 'features/onboarding/onboarding_screen.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  appLanguage.loadSaved();
  SettingsStore.load(); // U16: native side keeps its own copy (NativeSettings)
  SaarthiBridge.ensureIncomingHandler();
  runApp(const SaarthiApp());
}

class SaarthiApp extends StatefulWidget {
  const SaarthiApp({super.key});

  @override
  State<SaarthiApp> createState() => _SaarthiAppState();
}

class _SaarthiAppState extends State<SaarthiApp> with WidgetsBindingObserver {
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    // U17: leaving Saarthi lets the phone decide (orb only during a paused guide, or if the user
    // turned on "Saarthi bubble in other apps"). Coming back always hides it (B-03).
    if (state == AppLifecycleState.paused) {
      SaarthiBridge.showFloatingBubble();
    } else if (state == AppLifecycleState.resumed) {
      SaarthiBridge.hideFloatingBubble();
    }
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<AppLanguage>(
      valueListenable: appLanguage,
      builder: (context, lang, _) {
        return MaterialApp(
          title: 'Saarthi AI',
          debugShowCheckedModeBanner: false,
          locale: lang.locale,
          localizationsDelegates: const [
            GlobalMaterialLocalizations.delegate,
            GlobalWidgetsLocalizations.delegate,
            GlobalCupertinoLocalizations.delegate,
          ],
          supportedLocales: const [
            Locale('en', 'IN'),
            Locale('ta', 'IN'),
            Locale('hi', 'IN'),
          ],
          theme: SaarthiTheme.light,
          darkTheme: SaarthiTheme.dark,
          // Light until every screen reads SaarthiPalette.of(context) (Stage 2); then ThemeMode.system.
          themeMode: ThemeMode.light,
          initialRoute: '/',
          routes: {
            '/': (context) => const OnboardingScreen(),
            '/home': (context) => const AppShell(),
            '/chat': (context) => const ChatScreen(),
          },
        );
      },
    );
  }
}
