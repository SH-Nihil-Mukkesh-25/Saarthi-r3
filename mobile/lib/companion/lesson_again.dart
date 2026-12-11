// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
// Maga port C17 (Maga's engine._past_actions): "that lesson again" resolves, on the phone, to the
// last lesson Saarthi verified. Only curriculum lessons count; nothing is sent anywhere.
import '../core/starter_curriculum.dart';

class LessonAgain {
  LessonAgain._();

  static final List<RegExp> _asks = [
    RegExp(r'\b(that|the same|last|previous) (lesson|task|thing|one) again\b', caseSensitive: false),
    RegExp(r'\b(teach|show) me (that|the last one|the same) again\b', caseSensitive: false),
    RegExp(r'\b(do|show) (it|that) again\b', caseSensitive: false),
    // TA / HI (NEEDS NATIVE REVIEW)
    RegExp(r'(அதே|கடைசி) (பாடம்|வேலை).*(மீண்டும்|திரும்ப)'),
    RegExp(r'(वही|पिछला|पिछली) (पाठ|सबक|काम).*(फिर से|दोबारा)'),
    RegExp(r'\b(wahi|pichla) (paath|sabak|kaam) (phir se|dobara)\b', caseSensitive: false),
  ];

  static bool matches(String text) => _asks.any((r) => r.hasMatch(text.trim()));

  /// The newest VERIFIED outcome that names a curriculum lesson. [outcomes] are newest first,
  /// as the phone's TaskOutcomeLog returns them.
  static CurriculumTask? lastVerified(List<Map<dynamic, dynamic>> outcomes, [List<CurriculumTask>? catalog]) {
    final byId = {for (final t in catalog ?? StarterCurriculum.items) t.id: t};
    for (final o in outcomes) {
      if (o['outcome'] != 'VERIFIED') continue;
      final task = byId[o['taskId']];
      if (task != null) return task;
    }
    return null;
  }
}
