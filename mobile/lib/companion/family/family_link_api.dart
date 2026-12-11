/// Phone side of Family Link: pairing, the poke/poll channel and family task answers.
///
/// The family never controls this phone. Everything the family sends arrives through [poll] and
/// is only offered to the senior; nothing here starts a guide on its own.
library;

/// A device-authenticated call result: HTTP status and the decoded JSON body (or null).
class DeviceReply {
  const DeviceReply(this.status, this.json);
  final int status;
  final Map<String, dynamic>? json;
  bool get ok => status >= 200 && status < 300;
}

/// Sends [method] [path] with the device token; null when the server cannot be reached.
typedef DeviceCall = Future<DeviceReply?> Function(
  String method,
  String path,
  Map<String, dynamic>? body,
);

class FamilyPairing {
  const FamilyPairing({required this.familyId, required this.code, required this.url});
  final String familyId;
  final String code;
  final String url;
}

/// A family request waiting for the senior's answer.
class FamilyTaskOffer {
  const FamilyTaskOffer({
    required this.taskId,
    required this.skillId,
    required this.caregiverName,
  });
  final String taskId;
  final String skillId;
  final String caregiverName;
}

/// A medicine reminder the family added on the website (Maga port E04). Saved on the phone as a
/// FAMILY reminder, which rings only while medicine_from_family is ON.
class FamilyMedicine {
  const FamilyMedicine({required this.id, required this.label, required this.times, this.days, this.purpose});

  final String id;
  final String label;
  final List<String> times;
  final List<int>? days;
  final String? purpose;

  static final RegExp _id = RegExp(r'^fam_[a-z0-9]{4,24}$');
  static final RegExp _hhmm = RegExp(r'^([01]\d|2[0-3]):[0-5]\d$');

  /// Null for anything malformed: the phone re-checks what the server already checked.
  static FamilyMedicine? fromJson(Object? raw) {
    if (raw is! Map) return null;
    final id = raw['id'];
    final label = FamilyPoll.cleanLabel(raw['label'] as String?);
    final times = (raw['times'] as List?)?.whereType<String>().toList() ?? const <String>[];
    if (id is! String || !_id.hasMatch(id) || label == null) return null;
    if (times.isEmpty || times.any((t) => !_hhmm.hasMatch(t))) return null;
    final days = (raw['days'] as List?)?.whereType<int>().where((d) => d >= 1 && d <= 7).toList();
    return FamilyMedicine(id: id, label: label, times: times, days: days, purpose: raw['purpose'] as String?);
  }
}

/// One poll result. Every field is optional; most polls carry nothing.
class FamilyPoll {
  const FamilyPoll({
    this.pokeLabel,
    this.connectedName,
    this.connectedRelation,
    this.task,
    this.contactNumber,
    this.medicines = const [],
  });

  final String? pokeLabel;

  /// Set once, right after the family finished pairing on the dashboard.
  final String? connectedName;
  final String? connectedRelation;
  final FamilyTaskOffer? task;

  /// Delivered once and then deleted on the server (Memory M1.3).
  final String? contactNumber;

  /// Reminders the family added; handed over once (Maga port E04).
  final List<FamilyMedicine> medicines;

  static const empty = FamilyPoll();

  static const int labelMax = 64;
  static final RegExp _control = RegExp(r'[\u0000-\u001F\u007F]');
  static final RegExp _spaces = RegExp(r'\s+');

  /// A family-typed label made safe to speak: control characters removed, spaces collapsed,
  /// at most [labelMax] characters. Null when nothing is left.
  static String? cleanLabel(String? raw) {
    if (raw == null) return null;
    final t = raw.replaceAll(_control, ' ').replaceAll(_spaces, ' ').trim();
    if (t.isEmpty) return null;
    return t.length > labelMax ? t.substring(0, labelMax).trim() : t;
  }

  static FamilyPoll fromJson(Map<String, dynamic> j) {
    final t = j['task'];
    FamilyTaskOffer? task;
    if (t is Map) {
      final taskId = t['task_id'];
      final skillId = t['skill_id'];
      if (taskId is String && skillId is String) {
        task = FamilyTaskOffer(
          taskId: taskId,
          skillId: skillId,
          caregiverName: (t['caregiver_name'] as String?) ?? '',
        );
      }
    }
    final c = j['connected'];
    return FamilyPoll(
      pokeLabel: j['pending'] == true ? j['label'] as String? : null,
      connectedName: c is Map ? c['name'] as String? : null,
      connectedRelation: c is Map ? c['relation'] as String? : null,
      task: task,
      contactNumber: j['contact_number'] as String?,
      medicines:
          (j['medicines'] as List?)?.map(FamilyMedicine.fromJson).whereType<FamilyMedicine>().toList() ?? const [],
    );
  }
}

class FamilyLinkApi {
  FamilyLinkApi({required DeviceCall call, required Future<String?> Function() baseUrl})
      : _call = call,
        _baseUrl = baseUrl;

  final DeviceCall _call;
  final Future<String?> Function() _baseUrl;

  static final RegExp _code = RegExp(r'^\d{6}$');

  /// The URL the family's phone camera opens: the dashboard with the one-time code.
  static String pairUrl(String base, String code) {
    if (!_code.hasMatch(code)) throw ArgumentError.value(code, 'code', 'must be 6 digits');
    final trimmed = base.trim().replaceAll(RegExp(r'/+$'), '');
    return '$trimmed/family/pair?code=$code';
  }

  Future<FamilyPairing?> createPairing({required String elderName}) async {
    final reply = await _call('POST', '/v1/family/pair/create', {
      'elder_name': elderName,
      'consent_family_status': true,
    });
    final j = reply?.json;
    if (reply == null || !reply.ok || j == null) return null;
    final code = j['pairing_code'];
    final id = j['family_id'];
    final base = await _baseUrl();
    if (code is! String || id is! String || base == null || !_code.hasMatch(code)) return null;
    return FamilyPairing(familyId: id, code: code, url: pairUrl(base, code));
  }

  Future<FamilyPoll> poll() async {
    final reply = await _call('GET', '/v1/family/poke/poll', null);
    final j = reply?.json;
    if (reply == null || !reply.ok || j == null) return FamilyPoll.empty;
    return FamilyPoll.fromJson(j);
  }

  /// [answer] is `accepted`, `declined` or `done`. `done` is sent only after a verified finish.
  Future<bool> answerTask(String taskId, String answer) async {
    final reply = await _call('POST', '/v1/family/phone/tasks/$taskId/answer', {'answer': answer});
    return reply?.ok ?? false;
  }

  /// Maga port E19: the five setup steps, for the family's onboarding ticks.
  Future<bool> reportSetup(Map<String, bool> steps) async {
    final reply = await _call('POST', '/v1/family/phone/setup', {'steps': steps});
    return reply?.ok ?? false;
  }

  Future<bool> revoke() async {
    final reply = await _call('POST', '/v1/family/pair/revoke', null);
    return reply?.ok ?? false;
  }
}
