import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/companion/family/task_banner.dart';

/// A38: a family lesson that arrives while Saarthi is not in front shows a banner over other
/// apps; the invite itself appears only once Saarthi is in front. Nothing starts by itself.
void main() {
  test('in front: no banner, the invite shows at once', () async {
    final log = <String>[];
    await waitInFront(
      inFront: () => true,
      untilInFront: () async => log.add('wait'),
      showBanner: () async {
        log.add('show');
        return true;
      },
      hideBanner: () async => log.add('hide'),
    );
    expect(log, isEmpty);
  });

  test('in the background: banner, then wait for Saarthi in front, then hide', () async {
    final log = <String>[];
    final front = Completer<void>();
    final done = waitInFront(
      inFront: () => false,
      untilInFront: () => front.future,
      showBanner: () async {
        log.add('show');
        return true;
      },
      hideBanner: () async => log.add('hide'),
    );
    await Future<void>.delayed(Duration.zero);
    expect(log, ['show']);
    front.complete();
    await done;
    expect(log, ['show', 'hide']);
  });

  test('no overlay permission: still waits for Saarthi in front, never fails', () async {
    final log = <String>[];
    await waitInFront(
      inFront: () => false,
      untilInFront: () async => log.add('wait'),
      showBanner: () async => false,
      hideBanner: () async => log.add('hide'),
    );
    expect(log, ['wait', 'hide']);
  });
}
