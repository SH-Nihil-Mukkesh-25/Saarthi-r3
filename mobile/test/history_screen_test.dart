import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/app_theme.dart';
import 'package:saarthi/features/history/history_screen.dart';

/// U15: History shows on-device task outcomes (never transcripts). Fixes B-05.
void main() {
  setUp(() => appLanguage.value = AppLanguage.en);

  final sample = [
    TaskOutcomeItem.fromMap({'label': 'Turn on Wi-Fi', 'package': 'com.android.settings', 'outcome': 'VERIFIED', 'at': 0}),
    TaskOutcomeItem.fromMap({'label': 'Send a photo', 'package': 'com.whatsapp', 'outcome': 'UNVERIFIED', 'at': 0}),
    TaskOutcomeItem.fromMap({'label': 'Set an alarm', 'package': null, 'outcome': 'STOPPED', 'at': 0}),
  ];

  testWidgets('loads outcomes and labels each one in words, not colour only', (tester) async {
    await tester.pumpWidget(MaterialApp(
      theme: SaarthiTheme.light,
      home: HistoryScreen(loader: () async => sample),
    ));
    await tester.pumpAndSettle();
    expect(find.text('Turn on Wi-Fi'), findsOneWidget);
    expect(find.textContaining('Settings'), findsOneWidget);
    expect(find.textContaining('Done'), findsOneWidget);
    expect(find.textContaining('Not confirmed'), findsOneWidget);
    expect(find.textContaining('Stopped'), findsOneWidget);
    expect(find.textContaining('Transcripts are never saved'), findsOneWidget);
  });

  test('ALREADY_DONE is a success of its own kind, never a failure', () {
    final item = TaskOutcomeItem.fromMap({'label': 'Turn on Wi-Fi', 'package': 'com.android.settings', 'outcome': 'ALREADY_DONE', 'at': 0});
    expect(item.effectiveKind, TaskOutcomeKind.alreadyDone);
    expect(item.completed, isFalse); // not counted as practice
  });

  testWidgets('empty history explains what will appear and offers a next step', (tester) async {
    await tester.pumpWidget(MaterialApp(
      theme: SaarthiTheme.light,
      home: HistoryScreen(loader: () async => const []),
    ));
    await tester.pumpAndSettle();
    expect(find.textContaining('No tasks yet'), findsOneWidget);
    expect(find.byKey(const Key('history_clear')), findsNothing);
  });

  testWidgets('Clear history asks first, then clears', (tester) async {
    var cleared = false;
    await tester.pumpWidget(MaterialApp(
      theme: SaarthiTheme.light,
      home: HistoryScreen(loader: () async => cleared ? const [] : sample, onClear: () async => cleared = true),
    ));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('history_clear')));
    await tester.pumpAndSettle();
    expect(cleared, isFalse);
    await tester.tap(find.byKey(const Key('history_clear_confirm')));
    await tester.pumpAndSettle();
    expect(cleared, isTrue);
    expect(find.text('Turn on Wi-Fi'), findsNothing);
  });

  testWidgets('Tamil labels', (tester) async {
    appLanguage.value = AppLanguage.ta;
    await tester.pumpWidget(MaterialApp(
      theme: SaarthiTheme.light,
      home: HistoryScreen(loader: () async => sample),
    ));
    await tester.pumpAndSettle();
    expect(find.text('வரலாறு'), findsOneWidget);
    expect(find.textContaining('Done'), findsNothing);
  });

  test('fromMap tolerates missing fields', () {
    final i = TaskOutcomeItem.fromMap({'label': 'x', 'outcome': 'nonsense'});
    expect(i.kind, TaskOutcomeKind.stopped);
    expect(i.completed, isFalse);
  });
}
