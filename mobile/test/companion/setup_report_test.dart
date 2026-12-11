import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/companion/family/family_link_api.dart';
import 'package:saarthi/companion/family/setup_report.dart';

void main() {
  var now = DateTime.utc(2026, 12, 11, 10);
  late Map<String, bool> state;
  late List<Map<String, bool>> sent;
  late bool accept;

  SetupReporter reporter() => SetupReporter(
        clock: () => now,
        read: () async => state,
        send: (s) async {
          sent.add(s);
          return accept;
        },
      );

  setUp(() {
    now = DateTime.utc(2026, 12, 11, 10);
    state = {'accessibility': true, 'mic': true};
    sent = [];
    accept = true;
  });

  test('sends all five steps, missing ones as false', () async {
    expect(await reporter().tick(), isTrue);
    expect(sent.single, {
      'accessibility': true,
      'overlay': false,
      'mic': true,
      'notifications': false,
      'voice_test': false,
    });
  });

  test('does not resend an unchanged state, but sends a change at once', () async {
    final r = reporter();
    await r.tick();
    now = now.add(const Duration(minutes: 1));
    expect(await r.tick(), isFalse);
    state = {...state, 'overlay': true};
    expect(await r.tick(), isTrue);
    expect(sent, hasLength(2));
  });

  test('resends an unchanged state after 30 minutes, for a new pairing', () async {
    final r = reporter();
    await r.tick();
    now = now.add(const Duration(minutes: 31));
    expect(await r.tick(), isTrue);
  });

  test('after a failed send it waits five minutes before trying again', () async {
    accept = false;
    final r = reporter();
    expect(await r.tick(), isFalse);
    now = now.add(const Duration(minutes: 2));
    expect(await r.tick(), isFalse);
    expect(sent, hasLength(1));
    accept = true;
    now = now.add(const Duration(minutes: 4));
    expect(await r.tick(), isTrue);
    expect(sent, hasLength(2));
  });

  test('FamilyLinkApi posts the steps to the phone setup route', () async {
    String? method, path;
    Map<String, dynamic>? body;
    final api = FamilyLinkApi(
      call: (m, p, b) async {
        method = m;
        path = p;
        body = b;
        return const DeviceReply(200, {'saved': true});
      },
      baseUrl: () async => 'https://x',
    );
    expect(await api.reportSetup({'mic': true}), isTrue);
    expect(method, 'POST');
    expect(path, '/v1/family/phone/setup');
    expect(body, {
      'steps': {'mic': true}
    });
  });
}
