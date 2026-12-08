import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/app_theme.dart';
import 'package:saarthi/core/language_status.dart';
import 'package:saarthi/features/language/language_picker.dart';

/// U7: a language's status comes only from recorded evidence (measured evaluation + native review).
void main() {
  const measured = LanguageEvaluation(source: 'eval/REPORT.md §5', passed: 10, total: 10);

  group('LanguageEvidence.status', () {
    test('Verified needs a passing measured evaluation AND a native-speaker review', () {
      expect(const LanguageEvidence(evaluation: measured, nativeReview: 'review 2026-12-01').status,
          LanguageStatus.verified);
      expect(const LanguageEvidence(evaluation: measured).status, LanguageStatus.beta);
    });

    test('a native review without a measured evaluation is not enough', () {
      expect(const LanguageEvidence(nativeReview: 'review').status, LanguageStatus.experimental);
    });

    test('a failing or tiny evaluation is not Verified', () {
      const failing = LanguageEvaluation(source: 'x', passed: 7, total: 10);
      expect(const LanguageEvidence(evaluation: failing, nativeReview: 'r').status, LanguageStatus.beta);
      const tiny = LanguageEvaluation(source: 'x', passed: 2, total: 2);
      expect(const LanguageEvidence(evaluation: tiny, nativeReview: 'r').status, LanguageStatus.beta);
    });

    test('no evidence means Experimental', () {
      expect(const LanguageEvidence().status, LanguageStatus.experimental);
    });

    test('shipped registry: nothing is Verified until a native review is recorded', () {
      for (final l in AppLanguage.values) {
        final e = languageEvidence[l]!;
        expect(e.status, isNot(LanguageStatus.verified), reason: l.code);
        if (e.nativeReview == null) expect(e.status, isNot(LanguageStatus.verified));
      }
      expect(languageEvidence[AppLanguage.ta]!.status, LanguageStatus.beta);
    });
  });

  testWidgets('picker tiles show the status as text + icon in the current language', (tester) async {
    appLanguage.value = AppLanguage.ta;
    await tester.pumpWidget(MaterialApp(theme: SaarthiTheme.light, home: const Scaffold(body: LanguagePickerSheet())));
    for (final l in AppLanguage.values) {
      final label = find.byKey(Key('language_status_${l.code}'));
      expect(label, findsOneWidget);
      expect(find.descendant(of: label, matching: find.byType(Icon)), findsOneWidget);
    }
    expect(find.text('சோதனை நிலை'), findsNWidgets(3)); // Beta, in Tamil
    expect(find.textContaining('Beta'), findsNothing);
    appLanguage.value = AppLanguage.en;
  });

  testWidgets('picker does not overflow at 2x text on a small phone', (tester) async {
    tester.view.physicalSize = const Size(360, 640);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(MaterialApp(
      theme: SaarthiTheme.light,
      home: const MediaQuery(
        data: MediaQueryData(size: Size(360, 640), textScaler: TextScaler.linear(2)),
        child: Scaffold(body: SingleChildScrollView(child: LanguagePickerSheet())),
      ),
    ));
    expect(tester.takeException(), isNull);
  });
}
