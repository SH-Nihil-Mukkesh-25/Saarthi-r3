import 'package:flutter/material.dart';

import 'app_language.dart';

/// U7: how far a language has been checked. Shown next to each language in the picker.
/// The status is never set by hand: it is derived from the evidence recorded below.
enum LanguageStatus { verified, beta, experimental }

/// One measured evaluation run for a language (task completion on the eval harness).
class LanguageEvaluation {
  const LanguageEvaluation({required this.source, required this.passed, required this.total});

  /// Where the numbers come from (report path + section), so the claim is sourced.
  final String source;
  final int passed;
  final int total;

  /// Smallest run, and pass rate, that can count towards "Verified".
  static const minTasks = 10;
  static const minPassRate = 0.9;

  bool get meetsBar => total >= minTasks && passed / total >= minPassRate;
}

class LanguageEvidence {
  const LanguageEvidence({this.evaluation, this.nativeReview});

  final LanguageEvaluation? evaluation;

  /// Reference to a recorded native-speaker review of the app's text and speech
  /// (who/when/where it is written up). Null until one exists.
  final String? nativeReview;

  /// Verified = measured evaluation that meets the bar AND a native review.
  /// Beta = measured evaluation exists. Experimental = nothing measured yet.
  LanguageStatus get status {
    final e = evaluation;
    if (e == null) return LanguageStatus.experimental;
    if (e.meetsBar && nativeReview != null) return LanguageStatus.verified;
    return LanguageStatus.beta;
  }
}

/// Recorded evidence per language. Update only together with the report it cites.
/// No native-speaker review is recorded yet (docs/evals/HUMAN_RUBRIC.md describes the method),
/// so no language is Verified.
const Map<AppLanguage, LanguageEvidence> languageEvidence = {
  AppLanguage.en: LanguageEvidence(
    evaluation: LanguageEvaluation(source: 'eval/REPORT.md §5 (multi-app harness)', passed: 10, total: 10),
  ),
  AppLanguage.ta: LanguageEvidence(
    evaluation: LanguageEvaluation(source: 'eval/REPORT.md §5 (multi-app harness)', passed: 10, total: 10),
  ),
  AppLanguage.hi: LanguageEvidence(
    evaluation: LanguageEvaluation(source: 'eval/REPORT.md §5 (multi-app harness)', passed: 10, total: 10),
  ),
};

LanguageStatus statusOf(AppLanguage l) => (languageEvidence[l] ?? const LanguageEvidence()).status;

/// Label in the reader's current UI language.
String languageStatusLabel(LanguageStatus s, AppLanguage ui) => switch (s) {
      LanguageStatus.verified => pickLang(ui, en: 'Verified', ta: 'சரிபார்க்கப்பட்டது', hi: 'जाँचा गया'),
      LanguageStatus.beta => pickLang(ui, en: 'Beta', ta: 'சோதனை நிலை', hi: 'बीटा'),
      LanguageStatus.experimental => pickLang(ui, en: 'Experimental', ta: 'பரிசோதனை', hi: 'प्रायोगिक'),
    };

IconData languageStatusIcon(LanguageStatus s) => switch (s) {
      LanguageStatus.verified => Icons.verified_rounded,
      LanguageStatus.beta => Icons.new_releases_outlined,
      LanguageStatus.experimental => Icons.science_outlined,
    };
