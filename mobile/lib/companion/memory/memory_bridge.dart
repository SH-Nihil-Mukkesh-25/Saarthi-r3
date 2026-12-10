import 'package:flutter/services.dart';

import '../companion_bridge.dart';

/// What "call my son" resolved to on the phone. [kind] is resolved, no_number or ambiguous.
class MemoryResolution {
  const MemoryResolution({
    required this.kind,
    required this.name,
    this.phone,
    this.other,
    this.whatsapp = false,
  });

  final String kind;
  final String name;
  final String? phone;
  final String? other;
  final bool whatsapp;

  static MemoryResolution? fromMap(Map<dynamic, dynamic>? m) {
    final kind = m?['kind'];
    final name = m?['name'];
    if (kind is! String || name is! String) return null;
    return MemoryResolution(
      kind: kind,
      name: name,
      phone: m?['phone'] as String?,
      other: m?['other'] as String?,
      whatsapp: m?['whatsapp'] == true,
    );
  }
}

/// Dart side of the `memory.*` channel methods. Memory lives on the phone only: nothing here
/// talks to the server. Every call reports "nothing" on a platform error.
class MemoryBridge {
  MemoryBridge._();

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

  /// Saved only when memory_save is ON (checked on the phone). Returns the entity id or null.
  static Future<int?> savePerson({
    required String name,
    String? relation,
    String? phone,
    String source = 'family',
  }) =>
      _call<int>('memory.savePerson', {
        'name': name,
        'relation': relation,
        'phone': phone,
        'source': source,
      });

  /// Attaches the number the family sent (relayed once by the server) to the paired family
  /// member. Returns their name, or null when memory_save is OFF or no family is paired.
  static Future<String?> saveFamilyNumber(String phone) =>
      _call<String>('memory.saveFamilyNumber', {'phone': phone});

  static Future<MemoryResolution?> resolve(String utterance) async =>
      MemoryResolution.fromMap(await _call<Map<dynamic, dynamic>>('memory.resolve', {'utterance': utterance}));

  /// Opens the dialer with the number filled in; the senior presses call.
  static Future<bool> dial(String phone) async => await _call<bool>('memory.dial', {'phone': phone}) == true;

  /// The newest remembered item as (id, name), for "forget that".
  static Future<(int, String)?> lastCreated() async {
    final m = await _call<Map<dynamic, dynamic>>('memory.lastCreated');
    final id = m?['id'];
    final name = m?['name'];
    if (id is! int || name is! String) return null;
    return (id, name);
  }

  static Future<bool> forget(int id) async => await _call<bool>('memory.forget', {'id': id}) == true;
}
