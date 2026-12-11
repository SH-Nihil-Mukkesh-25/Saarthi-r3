import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/features/onboarding/onboarding_screen.dart';
import 'package:saarthi/features/onboarding/voice_test_card.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// A40 spoken onboarding steps and A10 voice test.
void main() {
  setUp(() {
    SharedPreferences.setMockInitialValues({});
    appLanguage.value = AppLanguage.en;
  });

  group('spoken steps', () {
    testWidgets('each step is spoken when it appears, in the chosen language', (tester) async {
      final said = <String>[];
      await tester.pumpWidget(MaterialApp(
        home: OnboardingScreen(speak: (text, lang) async => said.add('$lang:$text')),
      ));
      await tester.pumpAndSettle();
      expect(said.last, equals("en:Hi, I'm Saarthi. I'll help you use your phone, one step at a time."));

      await tester.tap(find.text('தமிழ்'));
      await tester.pumpAndSettle();
      expect(said.last, startsWith('ta:வணக்கம், நான் சாரதி.'));

      await tester.tap(find.text('English'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('I agree, continue'));
      await tester.pumpAndSettle();
      expect(said.last, startsWith('en:Please turn on Saarthi in Accessibility'));
    });

    testWidgets('spoken lines stay short (one or two sentences)', (tester) async {
      final said = <String>[];
      await tester.pumpWidget(MaterialApp(
        home: OnboardingScreen(speak: (text, lang) async => said.add(text)),
      ));
      await tester.pumpAndSettle();
      expect(said.last.length, lessThan(90));
    });

    testWidgets('spoken text has no bullet marks', (tester) async {
      final said = <String>[];
      await tester.pumpWidget(MaterialApp(
        home: OnboardingScreen(speak: (text, lang) async => said.add(text)),
      ));
      await tester.pumpAndSettle();
      expect(said.last.contains('•'), isFalse);
    });
  });

  group('voice test', () {
    late List<String> log;
    late double rate;

    Widget card() => MaterialApp(
          home: Scaffold(
            body: VoiceTestCard(
              lang: AppLanguage.en,
              speak: (text) async => log.add('speak:$text'),
              slower: () async {
                rate -= 0.1;
                log.add('slower');
              },
              louder: () async => log.add('louder'),
            ),
          ),
        );

    setUp(() {
      log = [];
      rate = 0.85;
    });

    testWidgets('play speaks a sample and asks if it was clear', (tester) async {
      await tester.pumpWidget(card());
      await tester.tap(find.byKey(const Key('voice_test_play')));
      await tester.pumpAndSettle();
      expect(log.single, startsWith('speak:'));
      expect(find.text('Can you hear me clearly?'), findsOneWidget);
    });

    testWidgets('slower lowers the speed and plays again', (tester) async {
      await tester.pumpWidget(card());
      await tester.tap(find.byKey(const Key('voice_test_play')));
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('voice_test_slower')));
      await tester.pumpAndSettle();
      expect(log.sublist(1), ['slower', log[0]]);
      expect(rate, closeTo(0.75, 1e-9));
    });

    testWidgets('louder opens the volume control and plays again', (tester) async {
      await tester.pumpWidget(card());
      await tester.tap(find.byKey(const Key('voice_test_play')));
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('voice_test_louder')));
      await tester.pumpAndSettle();
      expect(log.sublist(1), ['louder', log[0]]);
    });

    testWidgets('yes confirms and closes the question', (tester) async {
      await tester.pumpWidget(card());
      await tester.tap(find.byKey(const Key('voice_test_play')));
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const Key('voice_test_yes')));
      await tester.pumpAndSettle();
      expect(find.text('Can you hear me clearly?'), findsNothing);
      expect(find.byKey(const Key('voice_test_ok')), findsOneWidget);
    });
  });

  testWidgets('the welcome step shows the voice test', (tester) async {
    await tester.pumpWidget(MaterialApp(home: OnboardingScreen(speak: (_, __) async {})));
    await tester.pumpAndSettle();
    expect(find.byType(VoiceTestCard), findsOneWidget);
  });
}
