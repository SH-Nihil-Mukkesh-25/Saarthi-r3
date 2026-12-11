import 'package:flutter/material.dart';

import '../../core/app_language.dart';
import '../../core/design_tokens.dart';
import '../../core/saarthi_bridge.dart';
import '../../core/saarthi_ui.dart';
import '../../core/starter_curriculum.dart';

/// Learn (U14): the seeded "First 15 Phone Skills" starter set. A skill counts as practiced only
/// after Saarthi verified the finish on the phone (fixes B-08); opening a skill does not count.
class StarterCurriculumScreen extends StatefulWidget {
  const StarterCurriculumScreen({
    super.key,
    required this.onSelectTask,
    this.onSelectCurriculumTask,
    this.verifiedLoader,
  });

  /// Opens the skill's prompt (kept for callers that only need the text).
  final ValueChanged<String> onSelectTask;

  /// Preferred: also receives the task, so its id / title travel with the guide (U15 log).
  final void Function(CurriculumTask task, String prompt)? onSelectCurriculumTask;

  /// Curriculum ids finished with a VERIFIED outcome; defaults to the phone's task log.
  final Future<Set<String>> Function()? verifiedLoader;

  @override
  State<StarterCurriculumScreen> createState() => _StarterCurriculumScreenState();
}

class _StarterCurriculumScreenState extends State<StarterCurriculumScreen> {
  Set<String> _practiced = <String>{};

  @override
  void initState() {
    super.initState();
    _load();
  }

  static Future<Set<String>> _verifiedFromPhone() async {
    final outcomes = await SaarthiBridge.getTaskOutcomes();
    return {
      for (final o in outcomes)
        if (o['outcome'] == 'VERIFIED' && o['taskId'] is String && (o['taskId'] as String).isNotEmpty)
          o['taskId'] as String,
    };
  }

  Future<void> _load() async {
    final verified = await (widget.verifiedLoader ?? _verifiedFromPhone)();
    final all = await CurriculumMasteryStore.addVerified(verified);
    if (!mounted) return;
    setState(() => _practiced = all);
  }

  void _open(CurriculumTask task, AppLanguage lang) {
    final prompt = task.promptFor(lang);
    final withTask = widget.onSelectCurriculumTask;
    if (withTask != null) {
      withTask(task, prompt);
    } else {
      widget.onSelectTask(prompt);
    }
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<AppLanguage>(
      valueListenable: appLanguage,
      builder: (context, lang, _) {
        final p = SaarthiPalette.of(context);
        final doneCount = _practiced.where((id) => StarterCurriculum.items.any((t) => t.id == id)).length;
        final canPop = Navigator.of(context).canPop();
        return Scaffold(
          body: SafeArea(
            child: ListView(
              padding: const EdgeInsets.fromLTRB(SaarthiSpace.lg, SaarthiSpace.sm, SaarthiSpace.lg, 0),
              children: [
                SaarthiHeader(
                  onBack: canPop ? () => Navigator.of(context).maybePop() : null,
                  backTooltip: pickLang(lang, en: 'Back', ta: 'பின்செல்', hi: 'वापस'),
                ),
                const SizedBox(height: SaarthiSpace.md),
                SaarthiPageTitle(
                  title: pickLang(lang,
                      en: 'First 15 Phone Skills', ta: 'முதல் 15 ஃபோன் திறன்கள்', hi: 'पहली 15 फ़ोन कलाएँ'),
                  subtitle: pickLang(lang,
                      en: 'Choose what you need help with.',
                      ta: 'உங்களுக்கு எதில் உதவி வேண்டும் என்று தேர்ந்தெடுங்கள்.',
                      hi: 'चुनिए आपको किसमें मदद चाहिए।'),
                ),
                const SizedBox(height: SaarthiSpace.lg),
                // Honest label: this list is seeded, not chosen from the user's own use.
                Container(
                  key: const Key('learn_seeded_label'),
                  padding: const EdgeInsets.all(SaarthiSpace.md),
                  decoration: BoxDecoration(
                    color: p.successBg,
                    borderRadius: BorderRadius.circular(SaarthiRadius.card),
                    border: Border.all(color: p.success.withValues(alpha: 0.25)),
                  ),
                  child: Row(
                    children: [
                      Icon(Icons.auto_stories_outlined, color: p.success, size: 32),
                      const SizedBox(width: SaarthiSpace.md),
                      Expanded(
                        child: Text(
                          pickLang(lang,
                              en: 'Starter set: 15 common skills chosen by the Saarthi team, the same for everyone.',
                              ta: 'தொடக்கத் தொகுப்பு: சாரதி குழு தேர்ந்தெடுத்த 15 பொதுவான திறன்கள், அனைவருக்கும் ஒன்றே.',
                              hi: 'शुरुआती सेट: सारथी टीम द्वारा चुनी गई 15 आम कलाएँ, सबके लिए एक जैसी।'),
                          style: TextStyle(fontSize: SaarthiType.body, color: p.ink, height: 1.35),
                        ),
                      ),
                    ],
                  ),
                ),
                const SizedBox(height: SaarthiSpace.md),
                Text(
                  pickLang(lang,
                      en: 'Tap a skill to learn it step by step. $doneCount of 15 practiced.',
                      ta: 'படிப்படியாகக் கற்க ஒரு திறனைத் தட்டவும். $doneCount / 15 பயிற்சி செய்யப்பட்டது.',
                      hi: 'कदम-दर-कदम सीखने के लिए किसी कला पर दबाएँ। 15 में से $doneCount का अभ्यास हुआ।'),
                  style: TextStyle(fontSize: SaarthiType.body, color: p.inkMuted, height: 1.4),
                ),
                for (final tier in CurriculumTier.values) ...[
                  Padding(
                    padding: const EdgeInsets.only(top: SaarthiSpace.lg, bottom: SaarthiSpace.sm),
                    child: Text(
                      StarterCurriculum.tierTitle(tier, lang),
                      style: TextStyle(fontSize: SaarthiType.title, fontWeight: SaarthiType.bold, color: p.ink),
                    ),
                  ),
                  for (final task in StarterCurriculum.byTier(tier))
                    _SkillTile(
                      task: task,
                      lang: lang,
                      practiced: _practiced.contains(task.id),
                      onTap: () => _open(task, lang),
                    ),
                ],
                const SizedBox(height: SaarthiSpace.md),
                const LandscapeFooter(height: 110),
              ],
            ),
          ),
        );
      },
    );
  }
}

class _SkillTile extends StatelessWidget {
  const _SkillTile({required this.task, required this.lang, required this.practiced, required this.onTap});

  final CurriculumTask task;
  final AppLanguage lang;
  final bool practiced;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    final status = practiced
        ? pickLang(lang, en: 'Practiced', ta: 'பயிற்சி செய்யப்பட்டது', hi: 'अभ्यास हुआ')
        : pickLang(lang, en: 'Not yet', ta: 'இன்னும் இல்லை', hi: 'अभी नहीं');
    return Padding(
      padding: const EdgeInsets.only(bottom: SaarthiSpace.md),
      child: Semantics(
        button: true,
        label: '${task.titleFor(lang)}, ${task.appLabel}, $status',
        excludeSemantics: true,
        child: DecoratedBox(
          decoration: softCard(p),
          child: Material(
            color: Colors.transparent,
            child: InkWell(
              borderRadius: BorderRadius.circular(SaarthiRadius.card),
              onTap: onTap,
              child: ConstrainedBox(
                constraints: const BoxConstraints(minHeight: 84),
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: SaarthiSpace.lg, vertical: SaarthiSpace.md),
                  child: Row(
                    children: [
                      IconBadge(
                        icon: practiced ? Icons.check_circle_rounded : Icons.play_arrow_rounded,
                        color: practiced ? p.success : p.primary,
                      ),
                      const SizedBox(width: SaarthiSpace.lg),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(task.titleFor(lang),
                                style: TextStyle(fontSize: 20, fontWeight: SaarthiType.bold, color: p.ink)),
                            const SizedBox(height: 2),
                            Text('${task.appLabel} · $status', style: TextStyle(fontSize: 16, color: p.inkMuted)),
                          ],
                        ),
                      ),
                      Icon(Icons.chevron_right_rounded, color: p.ink, size: 32),
                    ],
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}
