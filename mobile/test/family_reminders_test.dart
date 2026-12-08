import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/med_reminders.dart';
import 'package:saarthi/features/preferences/preferences_screen.dart';

void main() {
  setUp(() {
    SharedPreferences.setMockInitialValues({});
    appLanguage.value = AppLanguage.en;
  });

  test('MedRemindersStore keeps local alarms and defaults family sharing OFF', () async {
    final store = MedRemindersStore();
    expect(await store.getFamilyConsent(), isFalse);

    await store.addReminder('Morning Medicine', '08:00');
    final items = await store.loadReminders();
    expect(items.length, 1);
    expect(items.first.isDueAt(DateTime(2026, 12, 7, 8, 5)), isTrue);
    expect(items.first.isDueAt(DateTime(2026, 12, 7, 14, 0)), isFalse);

    await store.markStatus(items.first.id, 'taken');
    final updated = await store.loadReminders();
    expect(updated.first.status, 'taken');
  });

  testWidgets('PreferencesScreen renders opt-in family switch defaulting OFF', (tester) async {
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
}
