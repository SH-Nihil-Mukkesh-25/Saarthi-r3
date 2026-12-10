import 'package:flutter/material.dart';

import '../../core/app_language.dart';

/// What the add-medicine form returns. [time] is "HH:MM", 24-hour.
class MedDraft {
  const MedDraft({required this.label, required this.time, this.purpose});

  final String label;
  final String time;
  final String? purpose;
}

/// Purposes the phone understands (native Purpose.wire). Labels: TA/HI NEED NATIVE REVIEW.
const List<String> medPurposes = ['bp', 'sugar', 'thyroid', 'heart', 'pain', 'other'];

String medPurposeLabel(AppLanguage lang, String? wire) => switch (wire) {
      'bp' => pickLang(lang, en: 'Blood pressure', ta: 'இரத்த அழுத்தம்', hi: 'ब्लड प्रेशर'),
      'sugar' => pickLang(lang, en: 'Sugar', ta: 'சர்க்கரை', hi: 'शुगर'),
      'thyroid' => pickLang(lang, en: 'Thyroid', ta: 'தைராய்டு', hi: 'थायरॉइड'),
      'heart' => pickLang(lang, en: 'Heart', ta: 'இதயம்', hi: 'दिल'),
      'pain' => pickLang(lang, en: 'Pain', ta: 'வலி', hi: 'दर्द'),
      'other' => pickLang(lang, en: 'Other', ta: 'மற்றவை', hi: 'अन्य'),
      _ => pickLang(lang, en: 'Not set', ta: 'சொல்லவில்லை', hi: 'नहीं बताया'),
    };

String _two(int n) => n.toString().padLeft(2, '0');

/// Family or senior adds a medicine: a short label as written on the strip, what it is for,
/// and the time. Nothing here leaves the phone; the label is never sent for a local reminder.
Future<MedDraft?> showAddMedicineDialog(BuildContext context, AppLanguage lang) =>
    showDialog<MedDraft>(context: context, builder: (_) => _AddMedicineDialog(lang: lang));

class _AddMedicineDialog extends StatefulWidget {
  const _AddMedicineDialog({required this.lang});

  final AppLanguage lang;

  @override
  State<_AddMedicineDialog> createState() => _AddMedicineDialogState();
}

class _AddMedicineDialogState extends State<_AddMedicineDialog> {
  final TextEditingController _label = TextEditingController();
  String? _purpose;
  TimeOfDay _time = const TimeOfDay(hour: 8, minute: 0);

  @override
  void dispose() {
    _label.dispose();
    super.dispose();
  }

  String get _hhmm => '${_two(_time.hour)}:${_two(_time.minute)}';

  @override
  Widget build(BuildContext context) {
    final lang = widget.lang;
    final ok = _label.text.trim().isNotEmpty;
    return AlertDialog(
      key: const Key('med_add_dialog'),
      title: Text(pickLang(lang, en: 'Add medicine', ta: 'மருந்து சேர்', hi: 'दवा जोड़ें')),
      content: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            TextField(
              key: const Key('med_add_label'),
              controller: _label,
              maxLength: 40,
              decoration: InputDecoration(
                labelText: pickLang(lang, en: 'Name or look (e.g. small white tablet)', ta: 'பெயர் அல்லது அடையாளம் (எ.கா. சிறிய வெள்ளை மாத்திரை)', hi: 'नाम या पहचान (जैसे छोटी सफ़ेद गोली)'),
              ),
              onChanged: (_) => setState(() {}),
            ),
            DropdownButtonFormField<String?>(
              key: const Key('med_add_purpose'),
              initialValue: _purpose,
              decoration: InputDecoration(labelText: pickLang(lang, en: 'What it is for', ta: 'எதற்கு', hi: 'किस लिए')),
              items: [
                DropdownMenuItem<String?>(value: null, child: Text(medPurposeLabel(lang, null))),
                for (final p in medPurposes) DropdownMenuItem<String?>(value: p, child: Text(medPurposeLabel(lang, p))),
              ],
              onChanged: (v) => setState(() => _purpose = v),
            ),
            const SizedBox(height: 12),
            OutlinedButton.icon(
              key: const Key('med_add_time'),
              icon: const Icon(Icons.schedule),
              label: Text(_hhmm, style: const TextStyle(fontSize: 22)),
              onPressed: () async {
                final picked = await showTimePicker(context: context, initialTime: _time);
                if (picked != null) setState(() => _time = picked);
              },
            ),
          ],
        ),
      ),
      actions: [
        TextButton(
          key: const Key('med_add_cancel'),
          onPressed: () => Navigator.of(context).pop(),
          child: Text(pickLang(lang, en: 'Cancel', ta: 'ரத்து', hi: 'रद्द करें')),
        ),
        FilledButton(
          key: const Key('med_add_save'),
          onPressed: ok ? () => Navigator.of(context).pop(MedDraft(label: _label.text.trim(), time: _hhmm, purpose: _purpose)) : null,
          child: Text(pickLang(lang, en: 'Save', ta: 'சேமி', hi: 'सेव करें')),
        ),
      ],
    );
  }
}
