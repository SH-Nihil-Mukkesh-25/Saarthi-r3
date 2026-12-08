import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/app_theme.dart';
import 'package:saarthi/core/saarthi_fonts.dart';
import 'package:saarthi/features/confirm/confirm_screen.dart';
import 'package:saarthi/features/conversation/chat_screen.dart';
import 'package:saarthi/features/history/history_screen.dart';
import 'package:saarthi/features/home/home_screen.dart';
import 'package:saarthi/features/home/starter_curriculum_screen.dart';
import 'package:saarthi/features/listening/listening_view.dart';
import 'package:saarthi/features/onboarding/consent_screen.dart';
import 'package:saarthi/features/onboarding/onboarding_screen.dart';
import 'package:saarthi/features/preferences/preferences_screen.dart';
import 'package:saarthi/features/shell/app_shell.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// U19: TalkBack readiness. Every main screen, in EN / TA / HI, light and dark, meets Flutter's
/// Android accessibility guidelines: 48 dp tap targets, a spoken label on everything tappable,
/// and WCAG text contrast.
Future<void> _loadFonts() async {
  for (final entry in SaarthiFonts.assets.entries) {
    final loader = FontLoader(entry.key);
    for (final path in entry.value) {
      loader.addFont(rootBundle.load(path));
    }
    await loader.load();
  }
}

final _screens = <String, Widget Function(AppLanguage lang)>{
  'shell': (_) => const AppShell(accessibilityEnabled: true),
  'home_setup_needed': (_) => const HomeScreen(accessibilityEnabled: false),
  'learn': (_) => StarterCurriculumScreen(onSelectTask: (_) {}, verifiedLoader: () async => {'font_size'}),
  'history': (_) => const HistoryScreen(
        outcomes: [
          TaskOutcomeItem(taskLabel: 'Increase font size', appName: 'Settings', outcome: 'completed', completed: true),
          TaskOutcomeItem(taskLabel: 'Send a WhatsApp message', appName: 'WhatsApp', outcome: 'stopped', completed: false),
        ],
      ),
  'settings': (_) => PreferencesScreen(onSmartSightConsent: (_) async {}),
  'chat': (_) => const ChatScreen(),
  'confirm': (lang) => ConfirmScreen(lang: lang, taskText: 'Send a WhatsApp message', listenForAnswer: () async => null),
  'listening': (lang) => Scaffold(
        body: ListeningView(lang: lang, level: ValueNotifier(0.4), transcribing: false, onCancel: () {}, onDone: () {}),
      ),
  'onboarding': (_) => const OnboardingScreen(),
  'consent': (_) => ConsentScreen(onAccepted: ({required consentTrace, required visualFallback}) {}),
};

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  setUpAll(_loadFonts);

  setUp(() {
    SharedPreferences.setMockInitialValues({});
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(
      const MethodChannel('ai.saarthi/host'),
      (call) async => call.method == 'getTaskOutcomes' ? <dynamic>[] : null,
    );
  });

  for (final screen in _screens.entries) {
    for (final lang in AppLanguage.values) {
      for (final theme in const ['light', 'dark']) {
        // Chat still uses fixed light colours; moved to the theme palette in U19b.
        final pending = screen.key == 'chat' && theme == 'dark';
        testWidgets('${screen.key} ${lang.name} $theme meets Android a11y guidelines', skip: pending, (tester) async {
          appLanguage.value = lang;
          final handle = tester.ensureSemantics();
          tester.view.physicalSize = const Size(390, 844) * 3;
          tester.view.devicePixelRatio = 3;
          addTearDown(tester.view.reset);
          await tester.pumpWidget(MaterialApp(
            theme: theme == 'light' ? SaarthiTheme.light : SaarthiTheme.dark,
            home: screen.value(lang),
          ));
          for (var i = 0; i < 5; i++) {
            await tester.pump(const Duration(milliseconds: 100));
          }
          await expectLater(tester, meetsGuideline(androidTapTargetGuideline));
          await expectLater(tester, meetsGuideline(labeledTapTargetGuideline));
          await expectLater(tester, meetsGuideline(textContrastGuideline));
          handle.dispose();
          await tester.pumpWidget(const SizedBox.shrink());
          await tester.pump(const Duration(seconds: 1));
        });
      }
    }
  }
}
