import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/cloud_vision_consent.dart';
import 'package:saarthi/core/settings_store.dart';
import 'package:saarthi/features/preferences/preferences_screen.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// Visual intelligence Phase 3: Cloud Vision consent is separate from Smart sight, OFF by default,
/// needs explicit agreement, and revoking works at once (also offline).
void main() {
  final hostCalls = <MethodCall>[];
  final sent = <List<Object>>[];
  bool? serverReply = false;

  setUp(() {
    appLanguage.value = AppLanguage.en;
    SharedPreferences.setMockInitialValues({});
    CloudVisionConsentStore.current.value = const CloudVisionConsentState();
    hostCalls.clear();
    sent.clear();
    serverReply = false;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(
      const MethodChannel('ai.saarthi/host'),
      (call) async {
        hostCalls.add(call);
        return null;
      },
    );
  });

  Widget app() => MaterialApp(
        home: PreferencesScreen(
          onSmartSightConsent: (on) async {},
          onCloudVisionConsent: (granted, version) async {
            sent.add([granted, version]);
            return serverReply;
          },
        ),
      );

  Finder tile() => find.byKey(const Key('settings_cloud_vision'));

  Future<void> scrollTo(WidgetTester tester, Finder target, {double delta = 150}) async {
    await tester.scrollUntilVisible(
      target,
      delta,
      scrollable: find.descendant(of: find.byKey(const Key('settings_list')), matching: find.byType(Scrollable)).first,
    );
    await tester.pumpAndSettle();
  }

  List<MethodCall> consentCalls() => hostCalls.where((c) => c.method == 'applyCloudVisionConsent').toList();

  testWidgets('Cloud Vision defaults OFF and is a separate switch from Smart sight', (tester) async {
    await tester.pumpWidget(app());
    await tester.pumpAndSettle();
    await scrollTo(tester, tile());
    expect(tester.widget<SwitchListTile>(tile()).value, isFalse);

    await scrollTo(tester, find.byKey(const Key('settings_smart_sight')), delta: -150);
    await tester.tap(find.byKey(const Key('settings_smart_sight')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('smart_sight_allow')));
    await tester.pumpAndSettle();
    expect(SettingsStore.current.value.smartSight, isTrue);
    await scrollTo(tester, tile());
    expect(tester.widget<SwitchListTile>(tile()).value, isFalse);
    expect(consentCalls(), isEmpty);
    expect(sent, isEmpty);
  });

  testWidgets('Not now keeps Cloud Vision OFF and sends nothing', (tester) async {
    await tester.pumpWidget(app());
    await tester.pumpAndSettle();
    await scrollTo(tester, tile());
    await tester.tap(tile());
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('cloud_vision_consent_dialog')), findsOneWidget);
    await tester.tap(find.byKey(const Key('cloud_vision_not_now')));
    await tester.pumpAndSettle();
    expect(tester.widget<SwitchListTile>(tile()).value, isFalse);
    expect(sent, isEmpty);
    expect(consentCalls(), isEmpty);
  });

  testWidgets('I agree turns it ON, saves the disclosure version, tells phone and server', (tester) async {
    await tester.pumpWidget(app());
    await tester.pumpAndSettle();
    await scrollTo(tester, tile());
    await tester.tap(tile());
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('cloud_vision_agree')));
    await tester.pumpAndSettle();
    expect(tester.widget<SwitchListTile>(tile()).value, isTrue);
    expect(sent, [
      [true, CloudVisionDisclosure.version],
    ]);
    final prefs = await SharedPreferences.getInstance();
    expect(prefs.getBool('cloud_vision_consent'), isTrue);
    expect(prefs.getString('cloud_vision_disclosure_version'), CloudVisionDisclosure.version);
    final native = consentCalls();
    expect(native, isNotEmpty);
    expect(native.first.arguments['granted'], isTrue);
    expect(native.first.arguments['disclosureVersion'], CloudVisionDisclosure.version);
    expect(native.last.arguments['serverEnabled'], isFalse); // server master switch is off
  });

  testWidgets('Turning it off needs no dialog and works even when the server is unreachable', (tester) async {
    SharedPreferences.setMockInitialValues({
      'cloud_vision_consent': true,
      'cloud_vision_disclosure_version': CloudVisionDisclosure.version,
    });
    serverReply = null; // offline
    await tester.pumpWidget(app());
    await tester.pumpAndSettle();
    await scrollTo(tester, tile());
    expect(tester.widget<SwitchListTile>(tile()).value, isTrue);
    await tester.tap(tile());
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('cloud_vision_consent_dialog')), findsNothing);
    expect(tester.widget<SwitchListTile>(tile()).value, isFalse);
    final prefs = await SharedPreferences.getInstance();
    expect(prefs.getBool('cloud_vision_consent'), isFalse);
    expect(prefs.getString('cloud_vision_disclosure_version'), isNull);
    expect(consentCalls().first.arguments['granted'], isFalse); // phone told before the server
    expect(sent.single.first, isFalse);
  });

  test('Disclosure names the processor and the redaction limits in every language', () {
    for (final lang in AppLanguage.values) {
      final body = CloudVisionDisclosure.body(lang);
      expect(body, contains('Groq'));
      expect(body, contains('Qwen 3.8 27B'));
      expect(CloudVisionDisclosure.title(lang), isNotEmpty);
      expect(CloudVisionDisclosure.agree(lang), isNotEmpty);
    }
    expect(CloudVisionDisclosure.body(AppLanguage.en), contains('can miss things'));
    expect(CloudVisionDisclosure.body(AppLanguage.en), contains('nothing is sent'));
  });
}
