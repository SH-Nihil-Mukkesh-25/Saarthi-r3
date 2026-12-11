import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/settings_store.dart';
import 'package:saarthi/features/conversation/chat_screen.dart';
import 'package:saarthi/features/onboarding/onboarding_screen.dart';
import 'package:saarthi/features/shell/app_shell.dart';
import 'package:saarthi/main.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// U20a: app-level journeys through the real SaarthiApp (routes, shell, settings, orb contract),
/// with only the phone channel mocked. Device-only behaviour is listed in docs/DEVICE_CHECKS.md.
void main() {
  final calls = <MethodCall>[];
  var a11yOn = true;

  setUp(() {
    calls.clear();
    a11yOn = true;
    appLanguage.value = AppLanguage.en;
    SettingsStore.current.value = const SaarthiSettings();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(
      const MethodChannel('ai.saarthi/host'),
      (call) async {
        calls.add(call);
        return switch (call.method) {
          'getTaskOutcomes' => <dynamic>[],
          'getPermissionsStatus' => <String, dynamic>{'accessibility': a11yOn, 'overlay': true},
          _ => null,
        };
      },
    );
    // permission_handler: microphone and notifications granted (1 = granted).
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(
      const MethodChannel('flutter.baseflow.com/permissions/methods'),
      (call) async => call.method == 'checkPermissionStatus' ? 1 : null,
    );
  });

  Future<void> settle(WidgetTester tester) async {
    for (var i = 0; i < 10; i++) {
      await tester.pump(const Duration(milliseconds: 100));
    }
  }

  testWidgets('first run (accessibility not yet on) opens onboarding', (tester) async {
    SharedPreferences.setMockInitialValues({});
    a11yOn = false;
    await tester.pumpWidget(const SaarthiApp());
    await settle(tester);
    expect(find.byType(OnboardingScreen), findsOneWidget);
    expect(find.byType(AppShell), findsNothing);
  });

  testWidgets('returning user lands on Home with the bottom bar', (tester) async {
    SharedPreferences.setMockInitialValues({kOnboardingDoneKey: true});
    await tester.pumpWidget(const SaarthiApp());
    await settle(tester);
    expect(find.byType(AppShell), findsOneWidget);
    expect(find.byType(NavigationBar), findsOneWidget);
  });

  testWidgets('leaving Saarthi asks the phone about the orb; coming back hides it (U17)', (tester) async {
    SharedPreferences.setMockInitialValues({kOnboardingDoneKey: true});
    await tester.pumpWidget(const SaarthiApp());
    await settle(tester);
    calls.clear();
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.hidden);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.paused);
    await tester.pump();
    expect(calls.where((c) => c.method == 'showFloatingBubble').length, 1);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.hidden);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await tester.pump();
    expect(calls.where((c) => c.method == 'hideFloatingBubble').length, 1);
  });

  testWidgets('a setting changed in Settings survives an app restart', (tester) async {
    SharedPreferences.setMockInitialValues({kOnboardingDoneKey: true});
    await tester.pumpWidget(const SaarthiApp());
    await settle(tester);
    await tester.tap(find.descendant(of: find.byType(NavigationBar), matching: find.text('Settings')));
    await settle(tester);
    final list = find.descendant(of: find.byKey(const Key('settings_list')), matching: find.byType(Scrollable)).first;
    await tester.scrollUntilVisible(find.byKey(const Key('settings_always_confirm')), 150, scrollable: list);
    await tester.ensureVisible(find.byKey(const Key('settings_always_confirm')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('settings_always_confirm')));
    await settle(tester);

    // Restart: a fresh widget tree reading the same phone storage.
    SettingsStore.current.value = const SaarthiSettings();
    await tester.pumpWidget(const SizedBox.shrink());
    await tester.pumpWidget(const SaarthiApp());
    await settle(tester);
    expect((await SettingsStore.load()).alwaysConfirm, isTrue);
    expect(calls.where((c) => c.method == 'applySettings'), isNotEmpty);
  });

  testWidgets('choosing a Learn skill opens Chat with that skill', (tester) async {
    SharedPreferences.setMockInitialValues({kOnboardingDoneKey: true});
    await tester.pumpWidget(const SaarthiApp());
    await settle(tester);
    // Learn is no longer a tab: it opens from the Home tile "Learn something".
    await tester.ensureVisible(find.byKey(const Key('home_practice_btn')));
    await settle(tester);
    await tester.tap(find.byKey(const Key('home_practice_btn')));
    await settle(tester);
    await tester.tap(find.text('Bigger phone text'));
    await settle(tester);
    expect(find.byType(ChatScreen), findsOneWidget);
  });

  testWidgets('language picked on Home carries to every tab', (tester) async {
    SharedPreferences.setMockInitialValues({kOnboardingDoneKey: true});
    await tester.pumpWidget(const SaarthiApp());
    await settle(tester);
    await tester.tap(find.byKey(const Key('home_language_chip')));
    await settle(tester);
    await tester.tap(find.text('தமிழ்').last);
    await settle(tester);
    final nav = find.byType(NavigationBar);
    expect(find.descendant(of: nav, matching: find.text('Settings')), findsNothing);
    await tester.tap(find.descendant(of: nav, matching: find.byIcon(Icons.settings_outlined)).first);
    await settle(tester);
    expect(find.text('அமைப்புகள்'), findsWidgets);
  });
}
