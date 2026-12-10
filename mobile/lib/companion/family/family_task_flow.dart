import 'package:flutter/material.dart';

import '../../core/app_language.dart';
import '../../core/starter_curriculum.dart';
import 'family_link_api.dart';

enum FamilyTaskResult { declined, startedUnverified, done, unknownSkill }

/// A family request becomes a spoken invitation. Only the senior's yes starts the normal guided
/// flow; `done` is reported only when the phone's task log shows a VERIFIED finish of that skill
/// after the yes (never on "started").
class FamilyTaskFlow {
  FamilyTaskFlow({
    required this.answer,
    required this.askYesNo,
    required this.runGuide,
    required this.verifiedSince,
    required this.say,
    DateTime Function()? clock,
  }) : _clock = clock ?? DateTime.now;

  final Future<bool> Function(String taskId, String answer) answer;

  /// Speaks the invitation line and waits for an explicit yes or no.
  final Future<bool> Function(String inviteKey, Map<String, String> vars) askYesNo;
  final Future<void> Function(CurriculumTask task) runGuide;
  final Future<bool> Function(String skillId, DateTime since) verifiedSince;
  final Future<void> Function(String key, Map<String, String> vars) say;
  final DateTime Function() _clock;

  Future<FamilyTaskResult> handle(FamilyTaskOffer offer, AppLanguage lang) async {
    CurriculumTask? task;
    for (final t in StarterCurriculum.items) {
      if (t.id == offer.skillId) task = t;
    }
    if (task == null) return FamilyTaskResult.unknownSkill;
    final family = offer.caregiverName.isEmpty
        ? pickLang(lang, en: 'Your family', ta: 'உங்கள் குடும்பம்', hi: 'आपका परिवार')
        : offer.caregiverName;
    final vars = {'family': family, 'skill': task.titleFor(lang)};

    if (!await askYesNo('family.task.invite', vars)) {
      await answer(offer.taskId, 'declined');
      await say('family.task.declined', vars);
      return FamilyTaskResult.declined;
    }
    final since = _clock();
    await answer(offer.taskId, 'accepted');
    await runGuide(task);
    if (await verifiedSince(task.id, since)) {
      await answer(offer.taskId, 'done');
      return FamilyTaskResult.done;
    }
    return FamilyTaskResult.startedUnverified;
  }

  /// True when [outcomes] (the phone's task log) has a VERIFIED finish of [skillId] at or after
  /// [since]. ALREADY_DONE does not count: nothing was learned.
  static bool hasVerified(List<Map<dynamic, dynamic>> outcomes, String skillId, DateTime since) =>
      outcomes.any((o) =>
          o['outcome'] == 'VERIFIED' &&
          o['taskId'] == skillId &&
          o['at'] is int &&
          (o['at'] as int) >= since.millisecondsSinceEpoch);
}

/// Spoken + on-screen invitation; two large buttons, no default.
Future<bool> askFamilyTaskDialog(
  BuildContext context,
  String spokenLine,
  Future<void> Function() speak,
) async {
  final lang = appLanguage.value;
  final speaking = speak();
  final yes = await showDialog<bool>(
    context: context,
    barrierDismissible: false,
    builder: (ctx) => AlertDialog(
      key: const Key('family_task_invite'),
      content: Text(spokenLine, style: Theme.of(ctx).textTheme.titleLarge),
      actions: [
        TextButton(
          key: const Key('family_task_no'),
          onPressed: () => Navigator.of(ctx).pop(false),
          child: Text(pickLang(lang, en: 'Not now', ta: 'இப்போது வேண்டாம்', hi: 'अभी नहीं')),
        ),
        FilledButton(
          key: const Key('family_task_yes'),
          onPressed: () => Navigator.of(ctx).pop(true),
          child: Text(pickLang(lang, en: "Yes, let's start", ta: 'ஆம், தொடங்கலாம்', hi: 'हाँ, शुरू करें')),
        ),
      ],
    ),
  );
  await speaking;
  return yes == true;
}
