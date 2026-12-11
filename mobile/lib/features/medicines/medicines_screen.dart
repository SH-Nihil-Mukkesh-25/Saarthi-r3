import 'package:flutter/material.dart';

import '../../companion/med/med_add_dialog.dart';
import '../../companion/med/med_bridge.dart';
import '../../core/app_language.dart';
import '../../core/design_tokens.dart';
import '../../core/saarthi_ui.dart';
import '../conversation/chat_screen.dart';

/// Medicines tab: read a label, set a reminder, check a medicine, read from a photo.
/// Reminders live on the phone (MedBridge); the other actions open a Saarthi chat or guide.
class MedicinesScreen extends StatefulWidget {
  const MedicinesScreen({super.key, this.openChat, this.loadReminders, this.addReminder});

  /// Test hook: replaces opening the chat screen.
  final Future<void> Function(String? prompt, {bool startListening})? openChat;

  /// Test hook: replaces reading reminders from the phone.
  final Future<List<MedReminderInfo>> Function()? loadReminders;

  /// Test hook: replaces the add-medicine form.
  final Future<bool> Function(BuildContext context, AppLanguage lang)? addReminder;

  @override
  State<MedicinesScreen> createState() => _MedicinesScreenState();
}

class _MedicinesScreenState extends State<MedicinesScreen> {
  List<MedReminderInfo> _reminders = const [];

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final items = await (widget.loadReminders ?? MedBridge.list)();
    if (mounted) setState(() => _reminders = items);
  }

  Future<void> _chat(String? prompt, {bool startListening = false}) async {
    final custom = widget.openChat;
    if (custom != null) return custom(prompt, startListening: startListening);
    await Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => ChatScreen(initialPrompt: prompt, startListening: startListening),
      ),
    );
  }

  Future<void> _addReminder(AppLanguage lang) async {
    final saved = await (widget.addReminder ?? addMedicineReminder)(context, lang);
    if (saved) await _load();
  }

  Future<void> _remove(String id) async {
    await MedBridge.remove(id);
    await _load();
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<AppLanguage>(
      valueListenable: appLanguage,
      builder: (context, lang, _) {
        return Scaffold(
          appBar: AppBar(
            toolbarHeight: 76,
            titleSpacing: SaarthiSpace.lg,
            title: const SaarthiWordmark(size: 28),
            flexibleSpace: const SafeArea(
              child: Align(alignment: Alignment.topRight, child: LeafSprig(width: 72, height: 76)),
            ),
          ),
          body: ListView(
            key: const Key('medicines_list'),
            padding: const EdgeInsets.fromLTRB(SaarthiSpace.lg, SaarthiSpace.lg, SaarthiSpace.lg, 0),
            children: [
              SaarthiPageTitle(
                title: pickLang(lang, en: 'Medicines', ta: 'மருந்துகள்', hi: 'दवाइयाँ'),
                subtitle: pickLang(lang,
                    en: 'Help with your medicines, safely and easily.',
                    ta: 'உங்கள் மருந்துகளுக்குப் பாதுகாப்பாக, எளிதாக உதவி.',
                    hi: 'आपकी दवाइयों में सुरक्षित और आसान मदद।'),
              ),
              const SizedBox(height: SaarthiSpace.lg),
              ..._actions(lang),
              if (_reminders.isNotEmpty) ..._reminderList(lang),
              const SizedBox(height: SaarthiSpace.sm),
              SaarthiInfoCard(
                icon: Icons.verified_user_outlined,
                title: pickLang(lang, en: 'For your safety', ta: 'உங்கள் பாதுகாப்பிற்கு', hi: 'आपकी सुरक्षा के लिए'),
                body: pickLang(lang,
                    en: "Saarthi gives general guidance only. Always follow your doctor's advice.",
                    ta: 'சாரதி பொதுவான வழிகாட்டல் மட்டுமே தரும். எப்போதும் உங்கள் மருத்துவரின் ஆலோசனையைப் பின்பற்றுங்கள்.',
                    hi: 'सारथी सिर्फ़ सामान्य जानकारी देता है। हमेशा अपने डॉक्टर की सलाह मानें।'),
              ),
              const SizedBox(height: SaarthiSpace.lg),
              const LandscapeFooter(height: 110),
            ],
          ),
        );
      },
    );
  }

  List<Widget> _actions(AppLanguage lang) => [
        SaarthiMenuTile(
          key: const Key('med_read_label'),
          icon: Icons.document_scanner_outlined,
          title: pickLang(lang, en: 'Read a medicine label', ta: 'மருந்து லேபிளைப் படி', hi: 'दवा का लेबल पढ़ें'),
          subtitle: pickLang(lang,
              en: 'Know the name, use and how to take it',
              ta: 'பெயர், பயன், எப்படி எடுப்பது என்று அறியுங்கள்',
              hi: 'नाम, उपयोग और लेने का तरीका जानें'),
          onTap: () => _chat(pickLang(lang,
              en: 'Help me read a medicine label with Google Lens',
              ta: 'Google Lens மூலம் மருந்து லேபிளைப் படிக்க உதவுங்கள்',
              hi: 'Google Lens से दवा का लेबल पढ़ने में मदद करें')),
        ),
        SaarthiMenuTile(
          key: const Key('med_set_reminder'),
          icon: Icons.medication_outlined,
          title: pickLang(lang, en: 'Set a medicine reminder', ta: 'மருந்து நினைவூட்டல் அமை', hi: 'दवा का रिमाइंडर लगाएँ'),
          subtitle: pickLang(lang,
              en: 'Get timely alerts to take your medicine',
              ta: 'சரியான நேரத்தில் மருந்து எடுக்க நினைவூட்டல்',
              hi: 'समय पर दवा लेने की याद दिलाएँ'),
          onTap: () => _addReminder(lang),
        ),
        SaarthiMenuTile(
          key: const Key('med_check'),
          icon: Icons.info_outline_rounded,
          title: pickLang(lang, en: 'Check a medicine', ta: 'ஒரு மருந்தைச் சரிபார்', hi: 'दवा के बारे में जानें'),
          subtitle: pickLang(lang,
              en: 'Understand its purpose and basic details',
              ta: 'அதன் பயனும் அடிப்படை விவரங்களும்',
              hi: 'इसका उपयोग और ज़रूरी जानकारी समझें'),
          onTap: () => _chat(null, startListening: true),
        ),
        SaarthiMenuTile(
          key: const Key('med_read_photo'),
          icon: Icons.add_photo_alternate_outlined,
          title: pickLang(lang, en: 'Read from a photo', ta: 'புகைப்படத்திலிருந்து படி', hi: 'फ़ोटो से पढ़ें'),
          subtitle: pickLang(lang,
              en: 'Use a photo of a medicine strip or bottle',
              ta: 'மருந்து அட்டை அல்லது பாட்டிலின் புகைப்படம்',
              hi: 'दवा की पट्टी या बोतल की फ़ोटो से'),
          onTap: () => _chat(pickLang(lang,
              en: 'Use Google Lens on a photo of my medicine strip',
              ta: 'என் மருந்து அட்டையின் புகைப்படத்தில் Google Lens பயன்படுத்த உதவுங்கள்',
              hi: 'मेरी दवा की पट्टी की फ़ोटो पर Google Lens चलाने में मदद करें')),
        ),
      ];

  List<Widget> _reminderList(AppLanguage lang) {
    final p = SaarthiPalette.of(context);
    return [
      const SizedBox(height: SaarthiSpace.sm),
      Text(
        pickLang(lang, en: 'Your reminders', ta: 'உங்கள் நினைவூட்டல்கள்', hi: 'आपके रिमाइंडर'),
        style: TextStyle(fontSize: SaarthiType.title, fontWeight: SaarthiType.bold, color: p.ink),
      ),
      const SizedBox(height: SaarthiSpace.sm),
      for (final r in _reminders)
        Padding(
          padding: const EdgeInsets.only(bottom: SaarthiSpace.sm),
          child: DecoratedBox(
            decoration: softCard(p),
            child: ListTile(
              key: Key('med_tab_item_${r.id}'),
              leading: Icon(Icons.alarm_rounded, color: p.primary, size: 32),
              title: Text(r.label, style: TextStyle(fontSize: SaarthiType.title, fontWeight: SaarthiType.bold, color: p.ink)),
              subtitle: Text('${r.times.join(', ')} · ${medPurposeLabel(lang, r.purpose)}',
                  style: TextStyle(fontSize: 16, color: p.inkMuted)),
              trailing: IconButton(
                key: Key('med_tab_remove_${r.id}'),
                icon: const Icon(Icons.delete_outline),
                tooltip: pickLang(lang, en: 'Remove', ta: 'நீக்கு', hi: 'हटाएं'),
                onPressed: () => _remove(r.id),
              ),
            ),
          ),
        ),
    ];
  }
}
