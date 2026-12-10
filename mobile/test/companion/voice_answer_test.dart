import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/companion/family/family_task_flow.dart';
import 'package:saarthi/companion/voice_answer.dart';

/// A06 answer window and A18 voice yes: a spoken yes or no answers a yes/no question.
void main() {
  group('spokenYesNo', () {
    test('short yes words in each language', () {
      for (final t in ['yes', 'Yes please', 'ஆம்', 'சரி', 'haan', 'हाँ', 'ok', 'aama']) {
        expect(spokenYesNo(t), SpokenAnswer.yes, reason: t);
      }
    });

    test('short no words in each language', () {
      for (final t in ['no', 'not now', 'இல்லை', 'வேண்டாம்', 'nahi', 'नहीं']) {
        expect(spokenYesNo(t), SpokenAnswer.no, reason: t);
      }
    });

    test('long or mixed or empty speech is not an answer', () {
      expect(spokenYesNo('no I meant open Instagram for me'), isNull);
      expect(spokenYesNo('yes no'), isNull);
      expect(spokenYesNo('what is this'), isNull);
      expect(spokenYesNo(''), isNull);
      expect(spokenYesNo(null), isNull);
    });
  });

  group('AnswerWindow', () {
    test('listens once and returns the answer', () async {
      var heard = 0;
      final w = AnswerWindow(hear: () async => (heard++, 'yes').$2, mediaPlaying: () async => false);
      expect(await w.listen(), SpokenAnswer.yes);
      expect(heard, 1);
    });

    test('never opens the mic while media or music plays', () async {
      var heard = 0;
      final w = AnswerWindow(hear: () async => (heard++, 'yes').$2, mediaPlaying: () async => true);
      expect(await w.listen(), isNull);
      expect(heard, 0);
    });

    test('silence past the window gives no answer and stops listening', () async {
      var stopped = 0;
      final never = Completer<String?>();
      final w = AnswerWindow(
        hear: () => never.future,
        mediaPlaying: () async => false,
        stop: () async => stopped++,
        window: const Duration(milliseconds: 10),
      );
      expect(await w.listen(), isNull);
      expect(stopped, 1);
    });
  });

  group('family lesson invite', () {
    Future<bool?> openInvite(WidgetTester tester, Future<SpokenAnswer?> Function() listen) async {
      bool? result;
      await tester.pumpWidget(MaterialApp(
        home: Builder(
          builder: (context) => TextButton(
            onPressed: () async => result = await askFamilyTaskDialog(
              context,
              'Kavya wants to teach you a video call. Shall we start?',
              () async {},
              listen: listen,
            ),
            child: const Text('open'),
          ),
        ),
      ));
      await tester.tap(find.text('open'));
      await tester.pumpAndSettle();
      return result;
    }

    testWidgets('a spoken yes starts', (tester) async {
      bool? result;
      await tester.pumpWidget(MaterialApp(
        home: Builder(
          builder: (context) => TextButton(
            onPressed: () async => result = await askFamilyTaskDialog(
              context,
              'Shall we start?',
              () async {},
              listen: () async => SpokenAnswer.yes,
            ),
            child: const Text('open'),
          ),
        ),
      ));
      await tester.tap(find.text('open'));
      await tester.pumpAndSettle();
      expect(find.byKey(const Key('family_task_invite')), findsNothing);
      expect(result, isTrue);
    });

    testWidgets('a spoken no declines', (tester) async {
      bool? result;
      await tester.pumpWidget(MaterialApp(
        home: Builder(
          builder: (context) => TextButton(
            onPressed: () async => result = await askFamilyTaskDialog(
              context,
              'Shall we start?',
              () async {},
              listen: () async => SpokenAnswer.no,
            ),
            child: const Text('open'),
          ),
        ),
      ));
      await tester.tap(find.text('open'));
      await tester.pumpAndSettle();
      expect(result, isFalse);
    });

    testWidgets('silence leaves the buttons, and a tap still answers', (tester) async {
      await openInvite(tester, () async => null);
      expect(find.byKey(const Key('family_task_invite')), findsOneWidget);
      await tester.tap(find.byKey(const Key('family_task_yes')));
      await tester.pumpAndSettle();
      expect(find.byKey(const Key('family_task_invite')), findsNothing);
    });
  });
}
