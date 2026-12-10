import 'dart:convert';

import 'package:shared_preferences/shared_preferences.dart';

import '../companion/med/med_bridge.dart';

/// Medicine reminders now live in the phone's native reminder engine (alarms, card, Taken/Later,
/// family events). This facade keeps the Settings screen simple and moves the old Dart-only list
/// into the engine once.
///
/// The old `saarthi_consent_family_status` flag is retired: it never gated anything, so it is
/// deleted and not copied into ConsentStore (copying it would switch on real sharing without the
/// vetted disclosure). Family sharing is the native `share_with_family` consent.
class MedRemindersStore {
  MedRemindersStore({
    Future<int?> Function(List<Map<String, Object?>> items)? migrateNative,
    Future<List<MedReminderInfo>> Function()? listNative,
  })  : _migrateNative = migrateNative ?? MedBridge.migrate,
        _listNative = listNative ?? MedBridge.list;

  static const String legacyRemindersKey = 'saarthi_local_med_reminders';
  static const String legacyFamilyFlagKey = 'saarthi_consent_family_status';

  final Future<int?> Function(List<Map<String, Object?>> items) _migrateNative;
  final Future<List<MedReminderInfo>> Function() _listNative;

  /// Moves old reminders into the engine and deletes the old keys. Safe to run on every start:
  /// with nothing left to move it does nothing, and the engine skips ids it already has. If the
  /// phone side is not reachable the old list stays for the next try. Returns how many moved.
  Future<int> migrate() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.remove(legacyFamilyFlagKey);
    final raw = prefs.getString(legacyRemindersKey);
    if (raw == null || raw.isEmpty) return 0;
    final items = _decode(raw);
    final moved = items.isEmpty ? 0 : await _migrateNative(items);
    if (moved == null) return 0;
    await prefs.remove(legacyRemindersKey);
    return moved;
  }

  Future<List<MedReminderInfo>> load() => _listNative();

  static List<Map<String, Object?>> _decode(String raw) {
    try {
      final decoded = jsonDecode(raw);
      if (decoded is! List) return const [];
      return decoded
          .whereType<Map<dynamic, dynamic>>()
          .map((m) => {'id': m['id']?.toString(), 'label': m['label']?.toString(), 'hhmm': m['hhmm']?.toString()})
          .toList();
    } on FormatException {
      return const [];
    }
  }
}
