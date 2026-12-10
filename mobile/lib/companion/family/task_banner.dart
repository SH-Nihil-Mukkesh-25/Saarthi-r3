import 'dart:async';

import 'package:flutter/widgets.dart';

/// A38: when a family lesson arrives while Saarthi is not in front, a banner shows over other
/// apps; the invite dialog waits until Saarthi is in front (the banner's Open, or any launch).
/// The banner only opens Saarthi: nothing starts by itself, and the senior still says yes or no.
Future<void> waitInFront({
  required bool Function() inFront,
  required Future<void> Function() untilInFront,
  required Future<bool> Function() showBanner,
  required Future<void> Function() hideBanner,
}) async {
  if (inFront()) return;
  await showBanner();
  await untilInFront();
  await hideBanner();
}

/// True while this app is in front.
bool appInFront() => WidgetsBinding.instance.lifecycleState == AppLifecycleState.resumed;

/// Completes the next time this app comes to the front (at once if it already is).
Future<void> untilAppInFront() {
  if (appInFront()) return Future.value();
  final done = Completer<void>();
  late final AppLifecycleListener listener;
  listener = AppLifecycleListener(onResume: () {
    listener.dispose();
    if (!done.isCompleted) done.complete();
  });
  return done.future;
}
