import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/features/onboarding/onboarding_screen.dart';

void main() {
  setUp(() {
    SharedPreferences.setMockInitialValues({});
    appLanguage.value = AppLanguage.en;
  });

  group('OnboardingScreen single-language & language selector', () {
    testWidgets('shows only English by default and lets user switch to Tamil or Hindi', (tester) async {
      await tester.pumpWidget(
        MaterialApp(home: OnboardingScreen(speak: (_, __) async {})),
      );
      await tester.pumpAndSettle();

      // Only English is rendered initially (no Tamil/Hindi stacked)
      expect(find.text('Welcome to Saarthi'), findsOneWidget);
      expect(find.text('சாரதிக்கு வரவேற்பு'), findsNothing);
      expect(find.text('सारथी में आपका स्वागत है'), findsNothing);

      // Switch to Tamil
      await tester.tap(find.text('தமிழ்'));
      await tester.pumpAndSettle();
      expect(find.text('சாரதிக்கு வரவேற்பு'), findsOneWidget);
      expect(find.text('Welcome to Saarthi'), findsNothing);

      // Switch to Hindi
      await tester.tap(find.text('हिन्दी'));
      await tester.pumpAndSettle();
      expect(find.text('सारथी में आपका स्वागत है'), findsOneWidget);
      expect(find.text('சாரதிக்கு வரவேற்பு'), findsNothing);
    });

    testWidgets('tapping agree advances to step 2', (tester) async {
      await tester.pumpWidget(
        MaterialApp(home: OnboardingScreen(speak: (_, __) async {})),
      );
      await tester.pumpAndSettle();

      await tester.tap(find.text('I agree, continue'));
      await tester.pumpAndSettle();

      expect(find.text('Enable Accessibility'), findsOneWidget);
    });

    // B-09 (U21a): "Not now" used to do nothing. It now opens Home in limited mode; onboarding is
    // not marked done, so it comes back next launch (Home shows its "Setup needed" card meanwhile).
    testWidgets('not-now opens Home without finishing onboarding', (tester) async {
      await tester.pumpWidget(
        MaterialApp(
          routes: {'/home': (_) => const Scaffold(body: Text('HOME_ROUTE'))},
          home: OnboardingScreen(speak: (_, __) async {}),
        ),
      );
      await tester.pumpAndSettle();

      await tester.tap(find.text('Not now'));
      await tester.pumpAndSettle();

      expect(find.text('HOME_ROUTE'), findsOneWidget);
      final prefs = await SharedPreferences.getInstance();
      expect(prefs.getBool(kOnboardingDoneKey), isNot(true));
    });
  });
}
