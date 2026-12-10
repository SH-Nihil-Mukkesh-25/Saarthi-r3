import 'dart:async';

import 'family_link_api.dart';

/// Speaks a vetted template line: returns false when the line could not be found.
typedef SayLine = Future<bool> Function(String key, Map<String, String> vars);

/// Polls the family channel while the app is open and turns each item into something the senior
/// hears or is asked. It never starts a guide by itself: a family task is only offered
/// ([onTaskOffer]); the senior's yes is handled by the caller.
class FamilyPoller {
  FamilyPoller({
    required this.api,
    required this.say,
    required this.onConnected,
    this.onTaskOffer,
    this.onContactNumber,
    this.afterTick,
  });

  final FamilyLinkApi api;
  final SayLine say;

  /// Saves the caregiver's name on the phone (no number: that comes from the dashboard later).
  final Future<void> Function(String name, String? relation) onConnected;
  final Future<void> Function(FamilyTaskOffer offer)? onTaskOffer;
  final Future<void> Function(String number)? onContactNumber;

  /// Runs after every poll (e.g. re-checks accepted lessons for a verified finish).
  final Future<void> Function()? afterTick;

  Timer? _timer;
  bool _busy = false;

  static const Duration defaultInterval = Duration(seconds: 15);

  void start({Duration every = defaultInterval}) {
    _timer?.cancel();
    _timer = Timer.periodic(every, (_) => unawaited(tick()));
  }

  void stop() {
    _timer?.cancel();
    _timer = null;
  }

  /// One poll. Overlapping ticks are skipped.
  Future<FamilyPoll> tick() async {
    if (_busy) return FamilyPoll.empty;
    _busy = true;
    try {
      final p = await api.poll();
      final name = p.connectedName;
      if (name != null && name.isNotEmpty) {
        await onConnected(name, p.connectedRelation);
        await say('family.connected', {'family': name});
      }
      final number = p.contactNumber;
      if (number != null && onContactNumber != null) await onContactNumber!(number);
      final task = p.task;
      if (task != null && onTaskOffer != null) await onTaskOffer!(task);
      if (afterTick != null) await afterTick!();
      return p;
    } finally {
      _busy = false;
    }
  }
}
