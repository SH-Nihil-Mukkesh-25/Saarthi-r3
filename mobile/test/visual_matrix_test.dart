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
import 'package:shared_preferences/shared_preferences.dart';

/// U18: multilingual visual regression matrix. Every main screen is laid out with the bundled
/// Noto fonts (real Tamil / Devanagari widths) in EN / TA / HI, at text scale 1.0 / 1.3 / 2.0,
/// in light and dark, on a small phone (360×640 dp). Any overflow or layout error fails the test.
Future<void> _loadFonts() async {
  for (final entry in SaarthiFonts.assets.entries) {
    final loader = FontLoader(entry.key);
    for (final path in entry.value) {
      loader.addFont(rootBundle.load(path));
    }
    await loader.load();
  }
}

const _smallPhone = Size(360, 640);
const _scales = [1.0, 1.3, 2.0];

final _screens = <String, Widget Function(AppLanguage lang)>{
  'home_ready': (_) => const HomeScreen(accessibilityEnabled: true),
  'home_setup_needed': (_) => const HomeScreen(accessibilityEnabled: false),
  'learn': (_) => StarterCurriculumScreen(onSelectTask: (_) {}, verifiedLoader: () async => {'font_size'}),
  'history': (_) => const HistoryScreen(
        outcomes: [
          TaskOutcomeItem(taskLabel: 'Increase font size', appName: 'Settings', outcome: 'completed', completed: true),
          TaskOutcomeItem(taskLabel: 'Send a WhatsApp message', appName: 'WhatsApp', outcome: 'stopped', completed: false),
        ],
      ),
  'history_empty': (_) => const HistoryScreen(outcomes: []),
  'settings': (_) => PreferencesScreen(onSmartSightConsent: (_) async {}),
  'chat': (_) => const ChatScreen(),
  'confirm': (lang) => ConfirmScreen(
        lang: lang,
        taskText: pickLang(lang,
            en: 'Send a WhatsApp message to Priya',
            ta: 'பிரியாவுக்கு WhatsApp செய்தி அனுப்பு',
            hi: 'प्रिया को WhatsApp संदेश भेजें'),
        listenForAnswer: () async => null,
      ),
  'listening': (lang) => ListeningView(
        lang: lang,
        level: ValueNotifier(0.4),
        transcribing: false,
        onCancel: () {},
        onDone: () {},
      ),
  'transcribing': (lang) => ListeningView(
        lang: lang,
        level: ValueNotifier(0.0),
        transcribing: true,
        onCancel: () {},
        onDone: () {},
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
      (call) async => switch (call.method) {
        'getTaskOutcomes' => <dynamic>[],
        'getPermissionsStatus' => <String, dynamic>{},
        _ => null,
      },
    );
  });

  for (final screen in _screens.entries) {
    for (final lang in AppLanguage.values) {
      for (final theme in const ['light', 'dark']) {
        for (final scale in _scales) {
          testWidgets('${screen.key} · ${lang.name} · $theme · ${scale}x fits a small phone', (tester) async {
            appLanguage.value = lang;
            tester.view.physicalSize = _smallPhone * 3;
            tester.view.devicePixelRatio = 3;
            addTearDown(tester.view.reset);
            await tester.pumpWidget(MaterialApp(
              theme: theme == 'light' ? SaarthiTheme.light : SaarthiTheme.dark,
              home: MediaQuery(
                data: MediaQueryData(size: _smallPhone, textScaler: TextScaler.linear(scale)),
                child: screen.value(lang),
              ),
            ));
            // Fixed pumps (some screens animate forever, e.g. the listening pulse).
            for (var i = 0; i < 5; i++) {
              await tester.pump(const Duration(milliseconds: 100));
            }
            final error = tester.takeException();
            expect(
              error,
              isNull,
              reason: '${screen.key} ${lang.name} $theme ${scale}x\n'
                  '${error is FlutterError ? error.toStringDeep() : error}',
            );
            await tester.pumpWidget(const SizedBox.shrink());
            await tester.pump(const Duration(seconds: 1));
          });
        }
      }
    }
  }
}
