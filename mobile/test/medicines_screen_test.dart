import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/companion/med/med_bridge.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/features/medicines/medicines_screen.dart';

void main() {
  setUp(() => appLanguage.value = AppLanguage.en);

  Widget app(MedicinesScreen screen) => MaterialApp(home: screen);

  testWidgets('shows the four medicine actions and the safety note', (tester) async {
    await tester.pumpWidget(app(MedicinesScreen(loadReminders: () async => const [])));
    await tester.pumpAndSettle();
    for (final t in ['Medicines', 'Read a medicine label', 'Set a medicine reminder', 'Check a medicine', 'Read from a photo', 'For your safety']) {
      await tester.scrollUntilVisible(find.text(t), 200, scrollable: find.byType(Scrollable).first);
      expect(find.text(t), findsWidgets, reason: t);
    }
    expect(find.text('Your reminders'), findsNothing);
  });

  testWidgets('label and photo open a chat with a prompt; check opens listening', (tester) async {
    final opened = <String>[];
    await tester.pumpWidget(app(MedicinesScreen(
      loadReminders: () async => const [],
      openChat: (prompt, {startListening = false}) async => opened.add('${prompt ?? '-'}|$startListening'),
    )));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('med_read_label')));
    await tester.tap(find.byKey(const Key('med_check')));
    await tester.ensureVisible(find.byKey(const Key('med_read_photo')));
    await tester.tap(find.byKey(const Key('med_read_photo')));
    await tester.pumpAndSettle();
    expect(opened, [
      'Help me read a medicine label with Google Lens|false',
      '-|true',
      'Use Google Lens on a photo of my medicine strip|false',
    ]);
  });

  testWidgets('saving a reminder reloads and lists it', (tester) async {
    var items = <MedReminderInfo>[];
    await tester.pumpWidget(app(MedicinesScreen(
      loadReminders: () async => items,
      addReminder: (_, __) async {
        items = [const MedReminderInfo(id: 'm1', label: 'Amlo 5', times: ['08:00'], purpose: 'bp')];
        return true;
      },
    )));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('med_set_reminder')));
    await tester.pumpAndSettle();
    await tester.scrollUntilVisible(find.text('Amlo 5'), 200, scrollable: find.byType(Scrollable).first);
    expect(find.text('Your reminders'), findsOneWidget);
    expect(find.text('Amlo 5'), findsOneWidget);
    expect(find.text('08:00 · Blood pressure'), findsOneWidget);
  });
}
