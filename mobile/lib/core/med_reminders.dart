import 'dart:convert';

import 'package:shared_preferences/shared_preferences.dart';

/// On-device medicine reminder schedule & opt-in family status sharing flag (default OFF).
class LocalMedReminder {
  const LocalMedReminder({
    required this.id,
    required this.label,
    required this.hhmm,
    this.status = 'due',
  });

  final String id;
  final String label;
  final String hhmm;
  final String status;

  bool isDueAt(DateTime now) {
    final parts = hhmm.split(':');
    if (parts.length != 2) return false;
    final h = int.tryParse(parts[0]);
    final m = int.tryParse(parts[1]);
    if (h == null || m == null) return false;
    final scheduledMins = h * 60 + m;
    final nowMins = now.hour * 60 + now.minute;
    return status == 'due' && nowMins >= scheduledMins && nowMins <= scheduledMins + 15;
  }

  Map<String, dynamic> toJson() => {
        'id': id,
        'label': label,
        'hhmm': hhmm,
        'status': status,
      };

  static LocalMedReminder fromJson(Map<String, dynamic> raw) => LocalMedReminder(
        id: (raw['id'] ?? '').toString(),
        label: (raw['label'] ?? 'Medicine').toString(),
        hhmm: (raw['hhmm'] ?? '08:00').toString(),
        status: (raw['status'] ?? 'due').toString(),
      );
}

class MedRemindersStore {
  static const String _remKey = 'saarthi_local_med_reminders';
  static const String _consentKey = 'saarthi_consent_family_status';

  Future<bool> getFamilyConsent() async {
    final prefs = await SharedPreferences.getInstance();
    return prefs.getBool(_consentKey) ?? false;
  }

  Future<void> setFamilyConsent(bool enabled) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setBool(_consentKey, enabled);
  }

  Future<List<LocalMedReminder>> loadReminders() async {
    final prefs = await SharedPreferences.getInstance();
    final raw = prefs.getString(_remKey);
    if (raw == null || raw.isEmpty) return const [];
    final decoded = jsonDecode(raw);
    if (decoded is! List) return const [];
    return decoded
        .whereType<Map<dynamic, dynamic>>()
        .map((m) => LocalMedReminder.fromJson(m.map((k, v) => MapEntry(k.toString(), v))))
        .toList();
  }

  Future<void> _saveReminders(List<LocalMedReminder> items) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_remKey, jsonEncode(items.map((e) => e.toJson()).toList()));
  }

  Future<LocalMedReminder> addReminder(String label, String hhmm) async {
    final list = List<LocalMedReminder>.from(await loadReminders());
    final item = LocalMedReminder(
      id: 'rem_${DateTime.now().microsecondsSinceEpoch}',
      label: label.trim(),
      hhmm: hhmm.trim(),
    );
    list.add(item);
    await _saveReminders(list);
    return item;
  }

  Future<void> markStatus(String id, String status) async {
    final list = await loadReminders();
    final updated = list
        .map(
          (r) => r.id == id
              ? LocalMedReminder(id: r.id, label: r.label, hhmm: r.hhmm, status: status)
              : r,
        )
        .toList();
    await _saveReminders(updated);
  }
}
