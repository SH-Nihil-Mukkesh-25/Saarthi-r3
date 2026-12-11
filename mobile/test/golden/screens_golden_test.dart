import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/app_theme.dart';
import 'package:saarthi/core/saarthi_fonts.dart';
import 'package:saarthi/features/confirm/confirm_screen.dart';
import 'package:saarthi/features/history/history_screen.dart';
import 'package:saarthi/features/medicines/medicines_screen.dart';
import 'package:saarthi/features/home/home_screen.dart';
import 'package:saarthi/features/home/starter_curriculum_screen.dart';
import 'package:saarthi/features/listening/listening_view.dart';
import 'package:saarthi/features/preferences/preferences_screen.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// U18b: reference images of the key screens, EN / TA / HI, light and dark, with the bundled fonts.
/// Regenerate after an intended visual change:  flutter test test/golden --update-goldens
/// Images are rendered on the developer's machine; tiny anti-aliasing differences on another OS can
/// fail them, so the layout matrix (visual_matrix_test.dart) is the cross-platform gate.
Future<void> _loadFonts() async {
  for (final entry in SaarthiFonts.assets.entries) {
    final loader = FontLoader(entry.key);
    for (final path in entry.value) {
      loader.addFont(rootBundle.load(path));
    }
    await loader.load();
  }
  final icons = FontLoader('MaterialIcons')..addFont(rootBundle.load('fonts/MaterialIcons-Regular.otf'));
  await icons.load();
}

final _screens = <String, Widget Function(AppLanguage lang)>{
  'home': (_) => const HomeScreen(accessibilityEnabled: true),
  'learn': (_) => StarterCurriculumScreen(onSelectTask: (_) {}, verifiedLoader: () async => {'font_size'}),
  'medicines': (_) => MedicinesScreen(loadReminders: () async => const []),
  'history': (_) => const HistoryScreen(
        outcomes: [
          TaskOutcomeItem(taskLabel: 'Increase font size', appName: 'Settings', outcome: 'completed', completed: true),
          TaskOutcomeItem(taskLabel: 'Send a WhatsApp message', appName: 'WhatsApp', outcome: 'stopped', completed: false),
        ],
      ),
  'settings': (_) => PreferencesScreen(onSmartSightConsent: (_) async {}),
  'confirm': (lang) => ConfirmScreen(
        lang: lang,
        taskText: pickLang(lang,
            en: 'Send a WhatsApp message to Priya',
            ta: 'பிரியாவுக்கு WhatsApp செய்தி அனுப்பு',
            hi: 'प्रिया को WhatsApp संदेश भेजें'),
        listenForAnswer: () async => null,
      ),
  // Hosted like ChatScreen does (Scaffold body), which supplies the text style.
  'listening': (lang) => Scaffold(
        body: ListeningView(
          lang: lang,
          level: ValueNotifier(0.4),
          transcribing: false,
          onCancel: () {},
          onDone: () {},
        ),
      ),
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
        testWidgets('${screen.key} ${lang.name} $theme', (tester) async {
          appLanguage.value = lang;
          tester.view.physicalSize = const Size(390, 844) * 2;
          tester.view.devicePixelRatio = 2;
          addTearDown(tester.view.reset);
          await tester.pumpWidget(MaterialApp(
            debugShowCheckedModeBanner: false,
            theme: theme == 'light' ? SaarthiTheme.light : SaarthiTheme.dark,
            home: screen.value(lang),
          ));
          for (var i = 0; i < 5; i++) {
            await tester.pump(const Duration(milliseconds: 100));
          }
          await expectLater(
            find.byType(MaterialApp),
            matchesGoldenFile('goldens/${screen.key}_${lang.name}_$theme.png'),
          );
          await tester.pumpWidget(const SizedBox.shrink());
          await tester.pump(const Duration(seconds: 1));
        });
      }
    }
  }
}
