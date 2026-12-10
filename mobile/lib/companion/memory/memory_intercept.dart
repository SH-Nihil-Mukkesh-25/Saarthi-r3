import 'memory_bridge.dart';

/// What the chat screen should do after memory looked at an utterance.
class MemoryOutcome {
  const MemoryOutcome._(this.handled, this.rewrite);

  /// Not about memory: send the utterance on as usual.
  static const pass = MemoryOutcome._(false, null);

  /// Memory answered on the phone; nothing is sent to the server.
  static const done = MemoryOutcome._(true, null);

  /// Send this instead (a WhatsApp call guide with the contact's name, no number).
  factory MemoryOutcome.send(String text) => MemoryOutcome._(true, text);

  final bool handled;
  final String? rewrite;
}

/// Memory M1.4/M1.5 on the phone, before anything goes to the server: "call my son" opens the
/// dialer pre-filled (never an automatic call), "WhatsApp call my son" becomes the existing
/// guided WhatsApp call, "forget that" deletes the newest remembered item after a yes.
class MemoryIntercept {
  MemoryIntercept({
    required this.resolve,
    required this.dial,
    required this.lastCreated,
    required this.forget,
    required this.confirm,
    required this.say,
  });

  final Future<MemoryResolution?> Function(String utterance) resolve;
  final Future<bool> Function(String phone) dial;
  final Future<(int, String)?> Function() lastCreated;
  final Future<bool> Function(int id) forget;

  /// Speaks the line for [key] with [vars] and asks yes/no; true only on an explicit yes.
  final Future<bool> Function(String key, Map<String, String> vars) confirm;
  final Future<void> Function(String key, Map<String, String> vars) say;

  static final List<RegExp> _forgetPhrases = [
    RegExp(r"^\s*(please\s+)?forget\s+(that|it|this|what i (just )?said)\b", caseSensitive: false),
    RegExp(r'(அதை|இதை)?\s*மறந்து(விடு|டு|விடுங்க)'),
    RegExp(r'\b(adha|atha|idha)?\s*mara(n)?(dh|th)u?(du|vidu|idu)\b', caseSensitive: false),
    RegExp(r'(वो|यह|ये|इसे|उसे)?\s*भूल\s*जा(ओ|इए)'),
    RegExp(r'\bbh?(oo|u)l\s+ja(o|iye)\b', caseSensitive: false),
  ];

  static bool isForgetRequest(String text) => _forgetPhrases.any((r) => r.hasMatch(text));

  static final RegExp _callWord = RegExp(
    r'\b(call|phone|ring|dial|kupidu|koopidu|lagao)|கூப்பிடு|கால்|போன்|फोन|फ़ोन|कॉल|लगाओ',
    caseSensitive: false,
  );

  /// Cheap check on the Dart side so ordinary questions never wait on the native store.
  static bool mightHandle(String text) => isForgetRequest(text) || _callWord.hasMatch(text);

  Future<MemoryOutcome> handle(String utterance) async {
    if (isForgetRequest(utterance)) return _forgetThat();
    final r = await resolve(utterance);
    if (r == null) return MemoryOutcome.pass;
    if (r.kind == 'ambiguous') {
      await say('memory.ambiguous', {'a': r.name, 'b': r.other ?? ''});
      return MemoryOutcome.done;
    }
    if (r.whatsapp) return MemoryOutcome.send('Make a WhatsApp video call to ${r.name}');
    final phone = r.phone;
    if (r.kind != 'resolved' || phone == null) {
      await say('memory.no_number', {'person': r.name});
      return MemoryOutcome.done;
    }
    if (await dial(phone)) {
      await say('memory.dialing', {'person': r.name});
      return MemoryOutcome.done;
    }
    return MemoryOutcome.pass;
  }

  Future<MemoryOutcome> _forgetThat() async {
    final last = await lastCreated();
    if (last == null) {
      await say('memory.nothing_to_forget', const {});
      return MemoryOutcome.done;
    }
    final (id, name) = last;
    if (await confirm('memory.forget.confirm', {'item': name}) && await forget(id)) {
      await say('memory.forgot', const {});
    }
    return MemoryOutcome.done;
  }
}
