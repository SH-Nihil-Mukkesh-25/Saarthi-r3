import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/companion/companion_bridge.dart';
import 'package:saarthi/companion/scam_shield_settings.dart';
import 'package:saarthi/core/app_language.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  final messenger = TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
  late Map<String, bool> consents;
  late List<MethodCall> calls;

  setUp(() {
    consents = {'scam_read_messages': false, 'share_with_family': false, 'emergency_sharing': false};
    calls = [];
    messenger.setMockMethodCallHandler(CompanionBridge.channel, (call) async {
      calls.add(call);
      final args = (call.arguments as Map?) ?? {};
      switch (call.method) {
        case 'getConsents':
          return consents;
        case 'getDisclosure':
          return 'Disclosure for ${args['key']} in ${args['lang']}';
        case 'setConsent':
          consents[args['key'] as String] = args['on'] as bool;
          return true;
      }
      return null;
    });
  });

  tearDown(() => messenger.setMockMethodCallHandler(CompanionBridge.channel, null));

  Widget app() => const MaterialApp(
        home: Scaffold(body: ScamShieldSettingsTiles(lang: AppLanguage.en)),
      );

  testWidgets('every consent shows OFF by default', (tester) async {
    await tester.pumpWidget(app());
    await tester.pumpAndSettle();
    final switches = tester.widgetList<SwitchListTile>(find.byType(SwitchListTile));
    expect(switches.length, 3);
    expect(switches.every((s) => !s.value), isTrue);
  });

  testWidgets('turning on shows the vetted disclosure and saves only after yes', (tester) async {
    await tester.pumpWidget(app());
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('consent_scam_read_messages')));
    await tester.pumpAndSettle();
    expect(find.text('Disclosure for scam_read_messages in en'), findsOneWidget);
    expect(consents['scam_read_messages'], isFalse);

    await tester.tap(find.byKey(const Key('consent_not_now')));
    await tester.pumpAndSettle();
    expect(consents['scam_read_messages'], isFalse);

    await tester.tap(find.byKey(const Key('consent_scam_read_messages')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('consent_allow')));
    await tester.pumpAndSettle();
    expect(consents['scam_read_messages'], isTrue);
    final set = calls.lastWhere((c) => c.method == 'setConsent');
    expect((set.arguments as Map)['source'], 'settings');
  });

  testWidgets('turning off needs no dialog', (tester) async {
    consents['share_with_family'] = true;
    await tester.pumpWidget(app());
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('consent_share_with_family')));
    await tester.pumpAndSettle();
    expect(find.byType(AlertDialog), findsNothing);
    expect(consents['share_with_family'], isFalse);
  });

  test('bridge falls back to all OFF when the platform is missing', () async {
    messenger.setMockMethodCallHandler(CompanionBridge.channel, null);
    final all = await CompanionBridge.getConsents();
    expect(all.values.every((v) => !v), isTrue);
    expect(await CompanionBridge.setConsent('scam_read_messages', true), isFalse);
    expect(await CompanionBridge.getDisclosure('scam_read_messages', 'en'), isNull);
  });
}
