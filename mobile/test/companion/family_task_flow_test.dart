import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/companion/family/family_link_api.dart';
import 'package:saarthi/companion/family/family_task_flow.dart';
import 'package:saarthi/core/app_language.dart';

void main() {
  const offer = FamilyTaskOffer(taskId: 'ft_1', skillId: 'wa.video_call', caregiverName: 'Kavya');
  final t0 = DateTime.utc(2026, 12, 10, 10);

  FamilyTaskFlow flow(List<String> log, {required bool yes, required bool verified}) => FamilyTaskFlow(
        clock: () => t0,
        answer: (id, a) async {
          log.add('answer:$a');
          return true;
        },
        askYesNo: (key, vars) async {
          log.add('ask:$key:${vars['family']}:${vars['skill']}');
          return yes;
        },
        runGuide: (task) async => log.add('guide:${task.id}'),
        verifiedSince: (skill, since) async {
          log.add('check:$skill');
          return verified;
        },
        say: (key, vars) async => log.add('say:$key'),
      );

  test('no answers declined and tells the senior the family will hear "not now"', () async {
    final log = <String>[];
    expect(await flow(log, yes: false, verified: false).handle(offer, AppLanguage.en), FamilyTaskResult.declined);
    expect(log, ['ask:family.task.invite:Kavya:WhatsApp video call', 'answer:declined', 'say:family.task.declined']);
  });

  test('yes accepts, runs the normal guide and reports done only when verified', () async {
    final log = <String>[];
    expect(await flow(log, yes: true, verified: true).handle(offer, AppLanguage.en), FamilyTaskResult.done);
    expect(log, [
      'ask:family.task.invite:Kavya:WhatsApp video call',
      'answer:accepted',
      'guide:wa.video_call',
      'check:wa.video_call',
      'answer:done',
    ]);
  });

  test('a started but unverified guide never reports done', () async {
    final log = <String>[];
    expect(await flow(log, yes: true, verified: false).handle(offer, AppLanguage.en), FamilyTaskResult.startedUnverified);
    expect(log, isNot(contains('answer:done')));
  });

  test('unknown skill is never offered', () async {
    final log = <String>[];
    const bad = FamilyTaskOffer(taskId: 'ft_2', skillId: 'bank.transfer', caregiverName: 'Kavya');
    expect(await flow(log, yes: true, verified: true).handle(bad, AppLanguage.en), FamilyTaskResult.unknownSkill);
    expect(log, isEmpty);
  });

  test('invitation uses the skill title in the app language', () async {
    final log = <String>[];
    await flow(log, yes: false, verified: false).handle(offer, AppLanguage.ta);
    expect(log.first, isNot(contains('WhatsApp video call')));
  });

  group('hasVerified', () {
    final since = DateTime.utc(2026, 12, 10, 10);
    final at = since.millisecondsSinceEpoch;
    test('VERIFIED of that skill after the yes counts', () {
      expect(FamilyTaskFlow.hasVerified([{'outcome': 'VERIFIED', 'taskId': 'wa.video_call', 'at': at + 5}], 'wa.video_call', since), isTrue);
    });
    test('older, other skill, ALREADY_DONE, UNVERIFIED or STOPPED do not', () {
      for (final o in [
        {'outcome': 'VERIFIED', 'taskId': 'wa.video_call', 'at': at - 1},
        {'outcome': 'VERIFIED', 'taskId': 'sys.torch', 'at': at + 5},
        {'outcome': 'ALREADY_DONE', 'taskId': 'wa.video_call', 'at': at + 5},
        {'outcome': 'UNVERIFIED', 'taskId': 'wa.video_call', 'at': at + 5},
        {'outcome': 'STOPPED', 'taskId': 'wa.video_call', 'at': at + 5},
      ]) {
        expect(FamilyTaskFlow.hasVerified([o], 'wa.video_call', since), isFalse, reason: '$o');
      }
    });
    test('hasStopped: STOPPED of that skill after the yes, nothing else', () {
      expect(FamilyTaskFlow.hasStopped([{'outcome': 'STOPPED', 'taskId': 'sys.brightness', 'at': at + 5}], 'sys.brightness', since), isTrue);
      expect(FamilyTaskFlow.hasStopped([{'outcome': 'STOPPED', 'taskId': 'sys.brightness', 'at': at - 1}], 'sys.brightness', since), isFalse);
      expect(FamilyTaskFlow.hasStopped([{'outcome': 'VERIFIED', 'taskId': 'sys.brightness', 'at': at + 5}], 'sys.brightness', since), isFalse);
    });
  });
}
