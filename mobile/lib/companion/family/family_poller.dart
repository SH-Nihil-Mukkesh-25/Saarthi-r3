import 'dart:async';

import 'package:flutter/foundation.dart';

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
    this.onMedicine,
    this.afterTick,
  });

  final FamilyLinkApi api;
  final SayLine say;

  /// Saves the caregiver's name on the phone (no number: that comes from the dashboard later).
  final Future<void> Function(String name, String? relation) onConnected;
  final Future<void> Function(FamilyTaskOffer offer)? onTaskOffer;
  final Future<void> Function(String number)? onContactNumber;
  final Future<void> Function(FamilyMedicine medicine)? onMedicine;

  /// Runs after every poll (e.g. re-checks accepted lessons for a verified finish).
  final Future<void> Function()? afterTick;

  Timer? _timer;
  bool _busy = false;

  /// Offers run one after another, outside the poll: a lesson can keep its chat open for minutes,
  /// and alerts, numbers and pokes must still arrive meanwhile.
  Future<void> _offers = Future.value();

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
      // "Remind now" from the dashboard (Maga E20): the server hands it over once, so it is
      // spoken here or lost. The label is the family's own words, spoken only on this phone.
      final remind = FamilyPoll.cleanLabel(p.pokeLabel);
      if (remind != null) await say('family.remind_now', {'label': remind});
      final number = p.contactNumber;
      if (number != null && onContactNumber != null) await onContactNumber!(number);
      if (onMedicine != null) {
        for (final m in p.medicines) {
          await onMedicine!(m);
        }
      }
      final task = p.task;
      if (task != null && onTaskOffer != null) _queueOffer(task);
      if (afterTick != null) await afterTick!();
      return p;
    } finally {
      _busy = false;
    }
  }

  void _queueOffer(FamilyTaskOffer task) {
    final offer = onTaskOffer!;
    _offers = _offers.then((_) => offer(task)).catchError((Object e) {
      debugPrint('family task offer failed: $e');
    });
  }
}
