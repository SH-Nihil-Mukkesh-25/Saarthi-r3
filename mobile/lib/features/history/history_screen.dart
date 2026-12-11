import 'package:flutter/material.dart';

import '../../core/app_language.dart';
import '../../core/design_tokens.dart';
import '../../core/saarthi_ui.dart';
import '../../core/saarthi_bridge.dart';

/// alreadyDone (Phase 1b B2): the goal was true before guidance started. A success, not practice.
enum TaskOutcomeKind { verified, alreadyDone, unverified, stopped }

/// One finished guide, as stored on the phone (U15). Only a short task label, the app and the
/// outcome; never transcripts or screen content.
class TaskOutcomeItem {
  const TaskOutcomeItem({
    required this.taskLabel,
    required this.appName,
    required this.outcome,
    required this.completed,
    this.kind,
    this.at,
  });

  factory TaskOutcomeItem.fromMap(Map<dynamic, dynamic> m) {
    final kind = switch (m['outcome']) {
      'VERIFIED' => TaskOutcomeKind.verified,
      'ALREADY_DONE' => TaskOutcomeKind.alreadyDone,
      'UNVERIFIED' => TaskOutcomeKind.unverified,
      _ => TaskOutcomeKind.stopped,
    };
    final ms = m['at'];
    return TaskOutcomeItem(
      taskLabel: (m['label'] as String?)?.trim() ?? '',
      appName: appNameForPackage(m['package'] as String?),
      outcome: kind.name,
      completed: kind == TaskOutcomeKind.verified,
      kind: kind,
      at: ms is int && ms > 0 ? DateTime.fromMillisecondsSinceEpoch(ms) : null,
    );
  }

  final String taskLabel;
  final String appName;
  final String outcome;
  final bool completed;
  final TaskOutcomeKind? kind;
  final DateTime? at;

  TaskOutcomeKind get effectiveKind => kind ?? (completed ? TaskOutcomeKind.verified : TaskOutcomeKind.stopped);
}

/// Friendly names for common packages; unknown packages show no app name rather than a raw id.
String appNameForPackage(String? pkg) => switch (pkg) {
      'com.android.settings' => 'Settings',
      'com.whatsapp' => 'WhatsApp',
      'com.google.android.youtube' => 'YouTube',
      'com.android.chrome' => 'Chrome',
      'com.google.android.deskclock' => 'Clock',
      'com.google.android.dialer' => 'Phone',
      'com.google.android.apps.messaging' => 'Messages',
      'com.google.android.GoogleCamera' => 'Camera',
      'com.google.android.apps.photos' => 'Photos',
      _ => '',
    };

/// History (U15): what Saarthi guided on this phone, newest first. Fixes B-05.
class HistoryScreen extends StatefulWidget {
  const HistoryScreen({super.key, this.outcomes, this.loader, this.onClear});

  /// Fixed list (tests / previews). When null, [loader] (default: the phone's log) is used.
  final List<TaskOutcomeItem>? outcomes;
  final Future<List<TaskOutcomeItem>> Function()? loader;
  final Future<void> Function()? onClear;

  @override
  State<HistoryScreen> createState() => _HistoryScreenState();
}

class _HistoryScreenState extends State<HistoryScreen> {
  List<TaskOutcomeItem>? _items;

  @override
  void initState() {
    super.initState();
    _items = widget.outcomes;
    if (_items == null) _load();
  }

  Future<void> _load() async {
    final load = widget.loader ?? _loadFromPhone;
    final items = await load();
    if (mounted) setState(() => _items = items);
  }

  static Future<List<TaskOutcomeItem>> _loadFromPhone() async =>
      (await SaarthiBridge.getTaskOutcomes()).map(TaskOutcomeItem.fromMap).toList();

  Future<void> _confirmClear(AppLanguage lang) async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text(pickLang(lang, en: 'Clear history?', ta: 'வரலாற்றை அழிக்கவா?', hi: 'इतिहास मिटाएँ?')),
        content: Text(pickLang(lang,
            en: 'This removes the list of past tasks from this phone.',
            ta: 'முந்தைய பணிகளின் பட்டியல் இந்த ஃபோனிலிருந்து நீக்கப்படும்.',
            hi: 'इससे पिछले कार्यों की सूची इस फ़ोन से हट जाएगी।')),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(false),
            child: Text(pickLang(lang, en: 'Keep', ta: 'வைத்திரு', hi: 'रहने दें')),
          ),
          FilledButton(
            key: const Key('history_clear_confirm'),
            onPressed: () => Navigator.of(ctx).pop(true),
            child: Text(pickLang(lang, en: 'Clear', ta: 'அழி', hi: 'मिटाएँ')),
          ),
        ],
      ),
    );
    if (ok != true) return;
    await (widget.onClear ?? SaarthiBridge.clearTaskOutcomes)();
    if (widget.outcomes != null) {
      if (mounted) setState(() => _items = const []);
    } else {
      await _load();
    }
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<AppLanguage>(
      valueListenable: appLanguage,
      builder: (context, lang, _) {
        final p = SaarthiPalette.of(context);
        final items = _items;
        return Scaffold(
          appBar: AppBar(
            toolbarHeight: 76,
            titleSpacing: SaarthiSpace.lg,
            title: const SaarthiWordmark(size: 28),
            flexibleSpace: const SafeArea(
              child: Align(alignment: Alignment.topRight, child: LeafSprig(width: 72, height: 76)),
            ),
            actions: [
              if (items != null && items.isNotEmpty)
                IconButton(
                  key: const Key('history_clear'),
                  tooltip: pickLang(lang, en: 'Clear history', ta: 'வரலாற்றை அழி', hi: 'इतिहास मिटाएँ'),
                  icon: const Icon(Icons.delete_outline_rounded),
                  onPressed: () => _confirmClear(lang),
                ),
            ],
          ),
          body: items == null
              // Local read is quick: a blank frame instead of a spinner avoids a flash.
              ? const SizedBox.shrink()
              : ListView(
                  padding: const EdgeInsets.all(SaarthiSpace.lg),
                  children: [
                    SaarthiPageTitle(title: pickLang(lang, en: 'History', ta: 'வரலாறு', hi: 'इतिहास')),
                    const SizedBox(height: SaarthiSpace.sm),
                    Text(
                      pickLang(lang,
                          en: 'Kept on this phone only. Transcripts are never saved.',
                          ta: 'இந்த ஃபோனில் மட்டும் வைக்கப்படும். உரையாடல்கள் சேமிக்கப்படுவதில்லை.',
                          hi: 'सिर्फ़ इस फ़ोन पर रखा जाता है। बातचीत कभी सेव नहीं की जाती।'),
                      style: TextStyle(fontSize: SaarthiType.body, color: p.inkMuted),
                    ),
                    const SizedBox(height: SaarthiSpace.lg),
                    if (items.isEmpty)
                      _EmptyHistory(lang: lang)
                    else
                      for (final item in items) _OutcomeCard(item: item, lang: lang),
                  ],
                ),
        );
      },
    );
  }
}

class _EmptyHistory extends StatelessWidget {
  const _EmptyHistory({required this.lang});

  final AppLanguage lang;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    return Padding(
      padding: const EdgeInsets.only(top: SaarthiSpace.xl),
      child: Column(
        children: [
          Icon(Icons.history_rounded, size: 56, color: p.accentInk),
          const SizedBox(height: SaarthiSpace.md),
          Text(
            pickLang(lang,
                en: 'No tasks yet.\nTasks Saarthi guides you through will appear here.',
                ta: 'இன்னும் பணிகள் இல்லை.\nசாரதி வழிகாட்டும் பணிகள் இங்கே தோன்றும்.',
                hi: 'अभी कोई कार्य नहीं।\nसारथी जिन कार्यों में मदद करेगा, वे यहाँ दिखेंगे।'),
            textAlign: TextAlign.center,
            style: TextStyle(fontSize: SaarthiType.body, color: p.ink, height: 1.4),
          ),
        ],
      ),
    );
  }
}

class _OutcomeCard extends StatelessWidget {
  const _OutcomeCard({required this.item, required this.lang});

  final TaskOutcomeItem item;
  final AppLanguage lang;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    final (IconData icon, Color color, String word) = switch (item.effectiveKind) {
      TaskOutcomeKind.verified => (
          Icons.check_circle_rounded,
          p.success,
          pickLang(lang, en: 'Done', ta: 'முடிந்தது', hi: 'पूरा हुआ'),
        ),
      TaskOutcomeKind.alreadyDone => (
          Icons.check_circle_outline_rounded,
          p.success,
          pickLang(lang, en: 'Already done', ta: 'ஏற்கனவே முடிந்தது', hi: 'पहले से हो चुका'),
        ),
      TaskOutcomeKind.unverified => (
          Icons.help_outline_rounded,
          p.accentInk,
          pickLang(lang, en: 'Not confirmed', ta: 'உறுதியாகவில்லை', hi: 'पक्का नहीं'),
        ),
      TaskOutcomeKind.stopped => (
          Icons.stop_circle_outlined,
          p.inkMuted,
          pickLang(lang, en: 'Stopped', ta: 'நிறுத்தப்பட்டது', hi: 'रोका गया'),
        ),
    };
    final details = [
      if (item.appName.isNotEmpty) item.appName,
      word,
      if (item.at != null) MaterialLocalizations.of(context).formatShortDate(item.at!),
    ].join(' · ');
    return Card(
      margin: const EdgeInsets.only(bottom: SaarthiSpace.md),
      child: Padding(
        padding: const EdgeInsets.all(SaarthiSpace.lg),
        child: Row(
          children: [
            Icon(icon, color: color, size: 32),
            const SizedBox(width: SaarthiSpace.md),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(item.taskLabel,
                      style: TextStyle(fontSize: SaarthiType.body, fontWeight: SaarthiType.bold, color: p.ink)),
                  const SizedBox(height: SaarthiSpace.xs),
                  Text(details, style: TextStyle(fontSize: SaarthiType.body, color: p.inkMuted)),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
