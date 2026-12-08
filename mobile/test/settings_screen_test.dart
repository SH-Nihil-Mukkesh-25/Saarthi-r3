import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/settings_store.dart';
import 'package:saarthi/features/preferences/preferences_screen.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// U16b: Settings screen — saved settings, separate Smart sight consent, developer tools under Advanced.
void main() {
  final hostCalls = <MethodCall>[];
  final consentCalls = <bool>[];

  setUp(() {
    appLanguage.value = AppLanguage.en;
    SharedPreferences.setMockInitialValues({});
    hostCalls.clear();
    consentCalls.clear();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(
      const MethodChannel('ai.saarthi/host'),
      (call) async {
        hostCalls.add(call);
        return null;
      },
    );
  });

  Widget app() => MaterialApp(
        home: PreferencesScreen(onSmartSightConsent: (on) async => consentCalls.add(on)),
      );

  Finder list() => find.byKey(const Key('settings_list'));

  Future<void> scrollTo(WidgetTester tester, Finder target) async {
    await tester.scrollUntilVisible(
      target,
      150,
      scrollable: find.descendant(of: list(), matching: find.byType(Scrollable)).first,
    );
    await tester.pumpAndSettle();
  }

  testWidgets('Always confirm and Smart sight default OFF', (tester) async {
    await tester.pumpWidget(app());
    await tester.pumpAndSettle();
    await scrollTo(tester, find.byKey(const Key('settings_always_confirm')));
    expect(tester.widget<SwitchListTile>(find.byKey(const Key('settings_always_confirm'))).value, isFalse);
    await scrollTo(tester, find.byKey(const Key('settings_smart_sight')));
    expect(tester.widget<SwitchListTile>(find.byKey(const Key('settings_smart_sight'))).value, isFalse);
    expect(find.text('Visual fallback (opt-in)'), findsNothing);
  });

  testWidgets('Smart sight asks for separate consent; Not now keeps it OFF', (tester) async {
    await tester.pumpWidget(app());
    await tester.pumpAndSettle();
    await scrollTo(tester, find.byKey(const Key('settings_smart_sight')));
    await tester.tap(find.byKey(const Key('settings_smart_sight')));
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('smart_sight_consent_dialog')), findsOneWidget);
    await tester.tap(find.byKey(const Key('smart_sight_not_now')));
    await tester.pumpAndSettle();
    expect(tester.widget<SwitchListTile>(find.byKey(const Key('settings_smart_sight'))).value, isFalse);
    expect(consentCalls, isEmpty);
    expect(SettingsStore.current.value.smartSight, isFalse);
  });

  testWidgets('Smart sight Allow turns it ON, saves it and tells the phone', (tester) async {
    await tester.pumpWidget(app());
    await tester.pumpAndSettle();
    await scrollTo(tester, find.byKey(const Key('settings_smart_sight')));
    await tester.tap(find.byKey(const Key('settings_smart_sight')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('smart_sight_allow')));
    await tester.pumpAndSettle();
    expect(tester.widget<SwitchListTile>(find.byKey(const Key('settings_smart_sight'))).value, isTrue);
    expect(consentCalls, [true]);
    final prefs = await SharedPreferences.getInstance();
    expect(prefs.getBool('settings_smart_sight'), isTrue);
    expect(hostCalls.where((c) => c.method == 'applySettings'), isNotEmpty);

    // Turning it off needs no dialog.
    await tester.tap(find.byKey(const Key('settings_smart_sight')));
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('smart_sight_consent_dialog')), findsNothing);
    expect(consentCalls, [true, false]);
  });

  testWidgets('Saarthi bubble in other apps is OFF by default and saves when turned on (U17c)', (tester) async {
    await tester.pumpWidget(app());
    await tester.pumpAndSettle();
    await scrollTo(tester, find.byKey(const Key('settings_orb_always')));
    expect(tester.widget<SwitchListTile>(find.byKey(const Key('settings_orb_always'))).value, isFalse);
    await tester.tap(find.byKey(const Key('settings_orb_always')));
    await tester.pumpAndSettle();
    final prefs = await SharedPreferences.getInstance();
    expect(prefs.getBool('settings_orb_always_available'), isTrue);
  });

  testWidgets('Saved settings are shown when the screen opens', (tester) async {
    SharedPreferences.setMockInitialValues({'settings_always_confirm': true});
    await tester.pumpWidget(app());
    await tester.pumpAndSettle();
    await scrollTo(tester, find.byKey(const Key('settings_always_confirm')));
    expect(tester.widget<SwitchListTile>(find.byKey(const Key('settings_always_confirm'))).value, isTrue);
  });

  testWidgets('Server tools are hidden under Advanced (B-20)', (tester) async {
    await tester.pumpWidget(app());
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('server_url_field')), findsNothing);
    await scrollTo(tester, find.byKey(const Key('settings_advanced')));
    await tester.tap(find.byKey(const Key('settings_advanced')));
    await tester.pumpAndSettle();
    await scrollTo(tester, find.byKey(const Key('server_url_field')));
    expect(find.byKey(const Key('server_url_field')), findsOneWidget);
  });

  testWidgets('Family sharing and medicine sit right after Share contact names', (tester) async {
    await tester.pumpWidget(app());
    await tester.pumpAndSettle();
    await scrollTo(tester, find.byKey(const Key('add_local_med_btn')));
    final contactsY = tester.getTopLeft(find.byKey(const Key('settings_share_contacts'))).dy;
    final familyY = tester.getTopLeft(find.byKey(const Key('family_consent_switch'))).dy;
    final medY = tester.getTopLeft(find.byKey(const Key('add_local_med_btn'))).dy;
    expect(contactsY < familyY, isTrue);
    expect(familyY < medY, isTrue);
  });
}
