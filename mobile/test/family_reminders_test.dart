import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'package:saarthi/companion/companion_bridge.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/med_reminders.dart';
import 'package:saarthi/features/preferences/preferences_screen.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  setUp(() {
    SharedPreferences.setMockInitialValues({});
    appLanguage.value = AppLanguage.en;
  });

  group('MedRemindersStore migration (owner decision 9)', () {
    const legacy = '[{"id":"rem_1765","label":"Morning Medicine","hhmm":"08:00","status":"due"}]';

    test('moves old reminders into the engine once, then is a no-op', () async {
      SharedPreferences.setMockInitialValues({
        MedRemindersStore.legacyRemindersKey: legacy,
        MedRemindersStore.legacyFamilyFlagKey: true,
      });
      final sent = <List<Map<String, Object?>>>[];
      final store = MedRemindersStore(migrateNative: (items) async {
        sent.add(items);
        return items.length;
      });

      expect(await store.migrate(), 1);
      expect(sent.single, [
        {'id': 'rem_1765', 'label': 'Morning Medicine', 'hhmm': '08:00'},
      ]);
      final prefs = await SharedPreferences.getInstance();
      expect(prefs.containsKey(MedRemindersStore.legacyRemindersKey), isFalse);
      expect(prefs.containsKey(MedRemindersStore.legacyFamilyFlagKey), isFalse, reason: 'old flag retired');

      expect(await store.migrate(), 0, reason: 'second run changes nothing');
      expect(sent.length, 1);
    });

    test('keeps the old list when the phone side is not reachable', () async {
      SharedPreferences.setMockInitialValues({MedRemindersStore.legacyRemindersKey: legacy});
      final store = MedRemindersStore(migrateNative: (_) async => null);
      expect(await store.migrate(), 0);
      final prefs = await SharedPreferences.getInstance();
      expect(prefs.getString(MedRemindersStore.legacyRemindersKey), legacy);
    });

    test('the old ON flag never turns a consent on', () async {
      SharedPreferences.setMockInitialValues({MedRemindersStore.legacyFamilyFlagKey: true});
      final calls = <MethodCall>[];
      final messenger = TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
      messenger.setMockMethodCallHandler(CompanionBridge.channel, (call) async {
        calls.add(call);
        return 0;
      });
      addTearDown(() => messenger.setMockMethodCallHandler(CompanionBridge.channel, null));
      await MedRemindersStore().migrate();
      expect(calls.where((c) => c.method == 'setConsent'), isEmpty);
    });
  });

  testWidgets('PreferencesScreen family switch follows share_with_family and defaults OFF', (tester) async {
    await tester.pumpWidget(const MaterialApp(home: PreferencesScreen()));
    await tester.pumpAndSettle();

    await tester.scrollUntilVisible(
      find.byKey(const Key('family_consent_switch')),
      150,
      scrollable: find.descendant(of: find.byKey(const Key('settings_list')), matching: find.byType(Scrollable)).first,
    );
    final tile = tester.widget<SwitchListTile>(find.byKey(const Key('family_consent_switch')));
    expect(tile.value, isFalse);
  });

  testWidgets('Settings adds a medicine through the phone engine as a local reminder', (tester) async {
    final calls = <MethodCall>[];
    final saved = <Map<String, Object?>>[];
    final messenger = TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(CompanionBridge.channel, (call) async {
      calls.add(call);
      switch (call.method) {
        case 'med.list':
          return {'reminders': saved, 'doses': []};
        case 'med.upsert':
          final args = Map<String, Object?>.from(call.arguments as Map);
          saved.add({'id': 'm_1', 'label': args['label'], 'purpose': args['purpose'], 'times': args['times'], 'source': 'local', 'active': true});
          return {'ok': true, 'id': 'm_1'};
      }
      return null;
    });
    addTearDown(() => messenger.setMockMethodCallHandler(CompanionBridge.channel, null));

    await tester.pumpWidget(const MaterialApp(home: PreferencesScreen()));
    await tester.pumpAndSettle();
    final list = find.descendant(of: find.byKey(const Key('settings_list')), matching: find.byType(Scrollable)).first;
    await tester.scrollUntilVisible(find.byKey(const Key('add_local_med_btn')), 150, scrollable: list);
    await tester.ensureVisible(find.byKey(const Key('add_local_med_btn')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('add_local_med_btn')));
    await tester.pumpAndSettle();

    await tester.enterText(find.byKey(const Key('med_add_label')), 'small white tablet');
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('med_add_save')));
    await tester.pumpAndSettle();

    final upsert = calls.singleWhere((c) => c.method == 'med.upsert').arguments as Map;
    expect(upsert['label'], 'small white tablet');
    expect(upsert['times'], ['08:00']);
    expect(upsert['source'], 'local');
    await tester.scrollUntilVisible(find.byKey(const Key('med_item_m_1')), 150, scrollable: list);
    expect(find.text('small white tablet'), findsOneWidget);
  });
}