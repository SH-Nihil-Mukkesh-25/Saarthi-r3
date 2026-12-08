import '../../core/backend_api.dart';

/// Why the Confirm screen is (or is not) shown. See docs/GUIDANCE_CYCLE.md (state 3).
enum ConfirmReason { none, userSetting, serverRequested, riskyAction, ambiguousApp, lowConfidence }

class ConfirmDecision {
  const ConfirmDecision(this.reason);
  final ConfirmReason reason;
  bool get confirm => reason != ConfirmReason.none;
}

/// U6: skip confirmation for unambiguous, low-risk, recipe-grounded requests; confirm when the
/// target app or action is ambiguous, the intent confidence is low, or the action is risky.
/// [minConfidence] is configurable (default 0.75).
class ConfirmPolicy {
  const ConfirmPolicy({this.minConfidence = 0.75, this.alwaysConfirm = false});

  final double minConfidence;

  /// "Confirm before starting" user setting.
  final bool alwaysConfirm;

  /// Words that signal a destructive or sensitive action (EN / HI / TA). Money, OTP and password
  /// tasks are refused upstream by the safety guard; this only adds a confirmation step.
  static const _risky = [
    'delete', 'remove', 'erase', 'reset', 'uninstall', 'block', 'clear', 'format', 'sign out', 'log out', 'logout',
    'डिलीट', 'हटा', 'मिटा', 'रीसेट', 'अनइंस्टॉल', 'ब्लॉक',
    'நீக்கு', 'அழி', 'ரீசெட்', 'பிளாக்',
  ];

  ConfirmDecision decide(GuidancePlan plan, {required String utterance}) {
    if (plan.steps.isEmpty) return const ConfirmDecision(ConfirmReason.none);
    if (alwaysConfirm) return const ConfirmDecision(ConfirmReason.userSetting);
    if (plan.serverConfirmRequested) return const ConfirmDecision(ConfirmReason.serverRequested);
    final text = '${utterance.toLowerCase()} ${(plan.goal ?? '').toLowerCase()}';
    if (_risky.any(text.contains)) return const ConfirmDecision(ConfirmReason.riskyAction);
    if (plan.appPackage == null && plan.settingsAction == null) {
      return const ConfirmDecision(ConfirmReason.ambiguousApp);
    }
    // Live-agent plans are the normal path: every step is checked against the real screen
    // (PathVerifier), so a known app with no low-confidence signal does not need a confirmation.
    final c = plan.confidence;
    if (c != null && c < minConfidence) return const ConfirmDecision(ConfirmReason.lowConfidence);
    return const ConfirmDecision(ConfirmReason.none);
  }
}

enum YesNo { yes, no, unclear }

/// Spoken yes / no in English, Hindi (Devanagari + romanised) and Tamil. "No" wins over "yes"
/// when both appear ("no, not okay"), because a wrong yes is worse than asking again.
YesNo parseYesNo(String? said) {
  if (said == null) return YesNo.unclear;
  final tokens = said.toLowerCase().split(RegExp(r'[\s.,!?।]+')).where((w) => w.isNotEmpty).toList();
  // Whole-word match; longer words also match as a prefix ("okay" ← "ok", "ठीक" in "ठीक है").
  bool has(List<String> words) =>
      tokens.any((tok) => words.any((w) => tok == w || (w.length > 2 && tok.startsWith(w))));
  const no = ['no', 'nope', 'cancel', 'change', 'wrong', 'nahi', 'nahin', 'नहीं', 'नही', 'ना', 'இல்லை', 'வேண்டாம்', 'வேணாம்'];
  const yes = [
    'yes', 'yeah', 'yep', 'ok', 'okay', 'sure', 'correct', 'right', 'haan', 'ha', 'ji',
    'हाँ', 'हां', 'जी', 'ठीक', 'சரி', 'ஆம்', 'ஆமாம்', 'ஆமா',
  ];
  if (has(no)) return YesNo.no;
  if (has(yes)) return YesNo.yes;
  return YesNo.unclear;
}
