import 'package:flutter/services.dart';

import '../companion_bridge.dart';

/// One saved medicine reminder as the phone's native reminder engine keeps it.
class MedReminderInfo {
  const MedReminderInfo({
    required this.id,
    required this.label,
    required this.times,
    this.purpose,
    this.source = 'local',
    this.active = true,
  });

  final String id;
  final String label;
  final String? purpose;
  final List<String> times;
  final String source;
  final bool active;

  static MedReminderInfo? fromMap(Object? raw) {
    if (raw is! Map) return null;
    final id = raw['id'];
    final label = raw['label'];
    if (id is! String || label is! String) return null;
    return MedReminderInfo(
      id: id,
      label: label,
      purpose: raw['purpose'] as String?,
      times: (raw['times'] as List? ?? const []).whereType<String>().toList(),
      source: raw['source'] as String? ?? 'local',
      active: raw['active'] != false,
    );
  }
}

/// What the phone decided about one thing the senior said (see native MedQuestionRouter).
class MedRouteResult {
  const MedRouteResult({required this.kind, this.text, this.ruleId, this.offerFamily = false, this.family});

  /// 'red_flag', 'answer', 'decline', 'taken' (the phone already closed the dose) or 'none'.
  final String kind;
  final String? text;
  final String? ruleId;
  final bool offerFamily;
  final String? family;

  static const none = MedRouteResult(kind: 'none');

  static MedRouteResult fromMap(Object? raw) {
    if (raw is! Map) return none;
    return MedRouteResult(
      kind: raw['kind'] as String? ?? 'none',
      text: raw['text'] as String?,
      ruleId: raw['ruleId'] as String?,
      offerFamily: raw['offerFamily'] == true,
      family: raw['family'] as String?,
    );
  }
}

/// Dart side of the `med.*` methods on MethodChannel('saarthi/companion'). The reminder engine,
/// red-flag rules and answers all run natively on the phone. Errors read as "nothing happened".
class MedBridge {
  MedBridge._();

  static MethodChannel get _channel => CompanionBridge.channel;

  static Future<T?> _call<T>(String method, [Map<String, Object?> args = const {}]) async {
    try {
      return await _channel.invokeMethod<T>(method, args);
    } on PlatformException {
      return null;
    } on MissingPluginException {
      return null;
    }
  }

  static Future<List<MedReminderInfo>> list() async {
    final raw = await _call<Map<dynamic, dynamic>>('med.list');
    final items = raw?['reminders'];
    if (items is! List) return const [];
    return items.map(MedReminderInfo.fromMap).whereType<MedReminderInfo>().toList();
  }

  /// Returns the saved id, or null when the phone refused it (bad label, time or purpose).
  static Future<String?> upsert({
    String? id,
    required String label,
    required List<String> times,
    String? purpose,
    List<int>? days,
    String source = 'local',
  }) async {
    final raw = await _call<Map<dynamic, dynamic>>('med.upsert', {
      'id': id,
      'label': label,
      'times': times,
      'purpose': purpose,
      if (days != null) 'days': days,
      'source': source,
    });
    return raw?['ok'] == true ? raw!['id'] as String? : null;
  }

  static Future<bool> remove(String id) async => await _call<bool>('med.remove', {'id': id}) == true;

  /// Moves old Dart-only reminders into the phone's engine; returns how many were added.
  static Future<int?> migrate(List<Map<String, Object?>> items) => _call<int>('med.migrate', {'items': items});

  static Future<MedRouteResult> route(String text, String lang) async =>
      MedRouteResult.fromMap(await _call<Map<dynamic, dynamic>>('med.route', {'text': text, 'lang': lang}));

  /// [action] is 'ambulance', 'family' or 'no'. Returns the line to say, if any.
  static Future<String?> redFlagAction(String action, String lang) async {
    final raw = await _call<Map<dynamic, dynamic>>('med.redFlagAction', {'action': action, 'lang': lang});
    return raw?['text'] as String?;
  }

  static Future<bool> dialFamily() async => await _call<bool>('med.dialFamily') == true;

  /// Asks the phone to send queued family events now (it retries on its own too).
  static Future<void> flush() async => _call<bool>('med.flush');

  /// False when Android may deliver reminders late (no "Alarms & reminders" access).
  static Future<bool> exactAlarmsAllowed() async => await _call<bool>('med.exactAlarms') != false;

  /// Opens the "Alarms & reminders" switch for this app.
  static Future<bool> askExactAlarms() async => await _call<bool>('med.askExactAlarms') == true;
}
