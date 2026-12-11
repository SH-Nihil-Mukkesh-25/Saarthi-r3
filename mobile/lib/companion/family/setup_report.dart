// Adapted from Maga (github.com/SiddarthAA/maga), MIT License, (c) 2026 Siddartha Aralakuppe Yogesha.
import 'package:permission_handler/permission_handler.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../../core/saarthi_bridge.dart';

/// SharedPreferences key set when she answers "Yes, clearly" in the voice test.
const kVoiceTestDoneKey = 'onboarding.voice_test_ok';

/// Maga port E19: tells the family which setup steps this phone has done, so the website can
/// show ticks. Five yes/no values only (Maga's onboarding steps); nothing about apps or screens.
/// Sent when they change, and again every [resendEvery] so a new pairing gets them too.
/// After a failed send (not paired, offline) it waits [retryAfter] before trying again.
class SetupReporter {
  SetupReporter({
    required this.read,
    required this.send,
    DateTime Function()? clock,
    this.resendEvery = const Duration(minutes: 30),
    this.retryAfter = const Duration(minutes: 5),
  }) : _clock = clock ?? DateTime.now;

  static const keys = ['accessibility', 'overlay', 'mic', 'notifications', 'voice_test'];

  final Future<Map<String, bool>> Function() read;
  final Future<bool> Function(Map<String, bool> steps) send;
  final Duration resendEvery;
  final Duration retryAfter;
  final DateTime Function() _clock;

  Map<String, bool>? _sent;
  DateTime? _sentAt;
  DateTime? _failedAt;

  /// One check; returns true when a report was sent and accepted.
  Future<bool> tick() async {
    final now = _clock();
    if (_failedAt != null && now.difference(_failedAt!) < retryAfter) return false;
    final steps = {for (final k in keys) k: (await read())[k] ?? false};
    final fresh = _sentAt != null && now.difference(_sentAt!) < resendEvery;
    if (fresh && _same(steps, _sent)) return false;
    final ok = await send(steps);
    if (ok) {
      _sent = steps;
      _sentAt = now;
      _failedAt = null;
    } else {
      _failedAt = now;
    }
    return ok;
  }

  static bool _same(Map<String, bool> a, Map<String, bool>? b) =>
      b != null && keys.every((k) => a[k] == b[k]);
}

/// The phone's real setup state: the same checks onboarding uses.
Future<Map<String, bool>> readSetupSteps() async {
  Map<String, bool> bridge = const {};
  try {
    bridge = await SaarthiBridge.getPermissionsStatus();
  } catch (_) {}
  Future<bool> granted(Permission p) async {
    try {
      return await p.isGranted;
    } catch (_) {
      return false;
    }
  }

  var voice = false;
  try {
    voice = (await SharedPreferences.getInstance()).getBool(kVoiceTestDoneKey) ?? false;
  } catch (_) {}
  return {
    'accessibility': bridge['accessibility'] ?? false,
    'overlay': bridge['overlay'] ?? false,
    'mic': await granted(Permission.microphone),
    'notifications': await granted(Permission.notification),
    'voice_test': voice,
  };
}
