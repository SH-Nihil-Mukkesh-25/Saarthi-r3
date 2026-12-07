import 'package:flutter/material.dart';

import '../../core/app_language.dart';
import '../../core/app_theme.dart';
import '../../core/starter_curriculum.dart';

class StarterCurriculumScreen extends StatefulWidget {
  const StarterCurriculumScreen({super.key, required this.onSelectTask});

  final ValueChanged<String> onSelectTask;

  @override
  State<StarterCurriculumScreen> createState() =>
      _StarterCurriculumScreenState();
}

class _StarterCurriculumScreenState extends State<StarterCurriculumScreen> {
  Set<String> _completed = <String>{};

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final ids = await CurriculumMasteryStore.loadCompletedIds();
    if (!mounted) return;
    setState(() => _completed = ids);
  }

  Future<void> _handleTap(CurriculumTask task, AppLanguage lang) async {
    final updated = await CurriculumMasteryStore.markCompleted(task.id);
    if (mounted) setState(() => _completed = updated);
    widget.onSelectTask(task.promptFor(lang));
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<AppLanguage>(
      valueListenable: appLanguage,
      builder: (context, lang, _) {
        final doneCount = _completed.length;
        return Scaffold(
          appBar: AppBar(
            title: Text(
              pickLang(
                lang,
                en: 'First 15 Phone Skills',
                ta: 'முதல் 15 ஃபோன் திறன்கள்',
                hi: 'पहली 15 फ़ोन कलाएँ',
              ),
              style: const TextStyle(fontSize: 21, fontWeight: FontWeight.w700),
            ),
          ),
          body: SafeArea(
            top: false,
            child: ListView(
              padding: const EdgeInsets.fromLTRB(20, 12, 20, 32),
              children: [
                Text(
                  pickLang(
                    lang,
                    en: 'Tap any skill to learn it step by step ($doneCount of 15 practiced)',
                    ta: 'படிப்படியாகக் கற்றுக்கொள்ள எதையும் தட்டவும் ($doneCount / 15 பயிற்சி)',
                    hi: 'कदम-दर-कदम सीखने के लिए किसी भी कौशल पर दबाएँ ($doneCount / 15 अभ्यास)',
                  ),
                  style: const TextStyle(
                    fontSize: 17,
                    color: SaarthiColors.inkMuted,
                    height: 1.4,
                  ),
                ),
                const SizedBox(height: 16),
                for (final tier in CurriculumTier.values) ...[
                  Padding(
                    padding: const EdgeInsets.only(top: 12, bottom: 8),
                    child: Text(
                      StarterCurriculum.tierTitle(tier, lang),
                      style: const TextStyle(
                        fontSize: 19,
                        fontWeight: FontWeight.w700,
                        color: SaarthiColors.inkDark,
                      ),
                    ),
                  ),
                  for (final task in StarterCurriculum.byTier(tier))
                    Padding(
                      padding: const EdgeInsets.only(bottom: 10),
                      child: Material(
                        color: Colors.white,
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(16),
                          side: const BorderSide(
                              color: SaarthiColors.peachBorder),
                        ),
                        child: InkWell(
                          borderRadius: BorderRadius.circular(16),
                          onTap: () => _handleTap(task, lang),
                          child: ConstrainedBox(
                            constraints: const BoxConstraints(minHeight: 56),
                            child: Padding(
                              padding: const EdgeInsets.symmetric(
                                  horizontal: 16, vertical: 14),
                              child: Row(
                                children: [
                                  Icon(
                                    _completed.contains(task.id)
                                        ? Icons.check_circle_rounded
                                        : Icons.play_circle_outline_rounded,
                                    color: _completed.contains(task.id)
                                        ? const Color(0xFF1F6E3C)
                                        : SaarthiColors.terracotta,
                                    size: 28,
                                  ),
                                  const SizedBox(width: 14),
                                  Expanded(
                                    child: Column(
                                      crossAxisAlignment:
                                          CrossAxisAlignment.start,
                                      children: [
                                        Text(
                                          task.titleFor(lang),
                                          style: const TextStyle(
                                            fontSize: 18,
                                            fontWeight: FontWeight.w700,
                                            color: SaarthiColors.inkDark,
                                          ),
                                        ),
                                        const SizedBox(height: 2),
                                        Text(
                                          task.appLabel,
                                          style: const TextStyle(
                                            fontSize: 15,
                                            color: SaarthiColors.inkMuted,
                                          ),
                                        ),
                                      ],
                                    ),
                                  ),
                                  const Icon(Icons.chevron_right_rounded,
                                      color: SaarthiColors.inkMuted, size: 26),
                                ],
                              ),
                            ),
                          ),
                        ),
                      ),
                    ),
                ],
              ],
            ),
          ),
        );
      },
    );
  }
}
