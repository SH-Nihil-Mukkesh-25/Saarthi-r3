import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/settings_store.dart';
import 'package:saarthi/features/onboarding/consent_screen.dart';
import 'package:saarthi/features/onboarding/onboarding_screen.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const hostChannel = MethodChannel('ai.saarthi/host');
  MethodCall? capturedCall;

  setUp(() {
    SharedPreferences.setMockInitialValues({});
    appLanguage.value = AppLanguage.en;
    capturedCall = null;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(hostChannel, (call) async {
      capturedCall = call;
      return null;
    });
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(hostChannel, null);
  });

  testWidgets('ConsentScreen defaults optional toggles OFF, reads aloud, and returns choices',
      (tester) async {
    bool? gotTrace;
    bool? gotVision;

    await tester.pumpWidget(
      MaterialApp(
        home: ConsentScreen(
          onAccepted: ({required consentTrace, required visualFallback}) {
            gotTrace = consentTrace;
            gotVision = visualFallback;
          },
        ),
      ),
    );
      await tester.pumpAndSettle();
    await tester.pumpAndSettle();

    expect(find.textContaining('Your Privacy & Safety'), findsOneWidget);
    expect(find.textContaining('hidden on your phone'), findsOneWidget);

    await tester.tap(find.byKey(const Key('consent_read_aloud_btn')));
    await tester.pumpAndSettle();
    expect(capturedCall?.method, 'speak');

    await tester.tap(find.byKey(const Key('consent_agree_btn')));
    await tester.pumpAndSettle();
    expect(gotTrace, isFalse);
    expect(gotVision, isFalse);
  });

  testWidgets('OnboardingScreen navigates into ConsentScreen on completion', (tester) async {
    appLanguage.value = AppLanguage.en;
    await tester.pumpWidget(
      MaterialApp(
        routes: {
          '/home': (_) => const Scaffold(body: Text('HOME_ROUTE')),
        },
        home: const OnboardingScreen(),
      ),
    );
      await tester.pumpAndSettle();
    await tester.pumpAndSettle();

    // Step 0: primary button; Steps 1-4: 'Skip for now'; Step 5: 'Continue'
    await tester.tap(find.byType(FilledButton));
    await tester.pumpAndSettle();
    for (var i = 0; i < 4; i++) {
      await tester.tap(find.text('Skip for now'));
      await tester.pumpAndSettle();
    }
    await tester.tap(find.text('Continue'));
    await tester.pumpAndSettle();
    expect(find.byType(ConsentScreen), findsOneWidget);

    // U21a: the Smart sight choice made here is saved on the phone too, not only sent to the server.
    await tester.tap(find.byKey(const Key('consent_vision_switch')));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.byKey(const Key('consent_agree_btn')));
    await tester.tap(find.byKey(const Key('consent_agree_btn')));
    await tester.pumpAndSettle();
    expect(find.text('HOME_ROUTE'), findsOneWidget);
    expect(SettingsStore.current.value.smartSight, isTrue);
    final prefs = await SharedPreferences.getInstance();
    expect(prefs.getBool('settings_smart_sight'), isTrue);
    SettingsStore.current.value = const SaarthiSettings();
  });
}
