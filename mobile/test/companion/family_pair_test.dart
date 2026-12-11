import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:qr_flutter/qr_flutter.dart';
import 'package:saarthi/companion/family/family_link_api.dart';
import 'package:saarthi/companion/family/family_pair_screen.dart';
import 'package:saarthi/companion/family/family_poller.dart';

void main() {
  group('FamilyLinkApi.pairUrl', () {
    test('builds the dashboard pair URL with the 6-digit code only', () {
      expect(
        FamilyLinkApi.pairUrl('http://192.168.1.20:8000', '482913'),
        'http://192.168.1.20:8000/family/pair?code=482913',
      );
    });

    test('drops a trailing slash on the base', () {
      expect(
        FamilyLinkApi.pairUrl('https://demo.example.org/', '100200'),
        'https://demo.example.org/family/pair?code=100200',
      );
    });

    test('rejects a code that is not 6 digits', () {
      expect(() => FamilyLinkApi.pairUrl('https://x.org', '12a456'), throwsArgumentError);
    });
  });

  group('FamilyLinkApi.createPairing', () {
    test('parses the server reply and sends explicit consent', () async {
      Map<String, dynamic>? sent;
      final api = FamilyLinkApi(
        call: (method, path, body) async {
          sent = body;
          expect(method, 'POST');
          expect(path, '/v1/family/pair/create');
          return const DeviceReply(201, {
            'family_id': 'fam_abc',
            'pairing_code': '482913',
            'pair_uri': 'saarthi://pair?code=482913&id=fam_abc',
            'expires_at': '2026-12-11T10:00:00+00:00',
          });
        },
        baseUrl: () async => 'http://10.0.0.5:8000',
      );
      final p = await api.createPairing(elderName: 'Meena');
      expect(sent, {'elder_name': 'Meena', 'consent_family_status': true});
      expect(p, isNotNull);
      expect(p!.code, '482913');
      expect(p.familyId, 'fam_abc');
      expect(p.url, 'http://10.0.0.5:8000/family/pair?code=482913');
    });

    test('returns null when the server refuses', () async {
      final api = FamilyLinkApi(
        call: (_, __, ___) async => const DeviceReply(403, {'detail': 'no'}),
        baseUrl: () async => 'http://10.0.0.5:8000',
      );
      expect(await api.createPairing(elderName: 'Meena'), isNull);
    });
  });

  testWidgets('pair view renders a QR of the URL and the code in large digits', (tester) async {
    const pairing = FamilyPairing(
      familyId: 'fam_abc',
      code: '482913',
      url: 'http://10.0.0.5:8000/family/pair?code=482913',
    );
    await tester.pumpWidget(const MaterialApp(home: Scaffold(body: FamilyPairView(pairing: pairing))));
    final qr = tester.widget<QrImageView>(find.byKey(const Key('family_pair_qr')));
    expect(qr, isNotNull);
    expect(find.text('482 913'), findsOneWidget);
  });

  group('FamilyPoller', () {
    FamilyLinkApi apiReturning(Map<String, dynamic> j) => FamilyLinkApi(
          call: (_, __, ___) async => DeviceReply(200, j),
          baseUrl: () async => 'http://x',
        );

    test('an open lesson does not stop the next poll from delivering the number', () async {
      var polls = 0;
      final replies = [
        {
          'pending': false,
          'task': {'task_id': 't1', 'skill_id': 'sys.torch', 'caregiver_name': 'Ravi'}
        },
        {'pending': false, 'contact_number': '+919876543210'},
      ];
      final api = FamilyLinkApi(
        call: (_, __, ___) async => DeviceReply(200, replies[polls++]),
        baseUrl: () async => 'http://x',
      );
      final lessonOpen = Completer<void>();
      String? number;
      final poller = FamilyPoller(
        api: api,
        say: (_, __) async => true,
        onConnected: (_, __) async {},
        onTaskOffer: (_) => lessonOpen.future,
        onContactNumber: (n) async => number = n,
      );
      await poller.tick().timeout(const Duration(seconds: 1));
      await poller.tick().timeout(const Duration(seconds: 1));
      expect(polls, 2);
      expect(number, '+919876543210');
      lessonOpen.complete();
    });

    test('family medicines are handed to onMedicine; malformed ones are dropped', () async {
      final api = apiReturning({
        'pending': false,
        'medicines': [
          {
            'id': 'fam_ab12cd',
            'label': 'Metformin',
            'times': ['08:00', '21:00'],
            'purpose': 'sugar',
            'days': [1, 9]
          },
          {
            'id': '../x',
            'label': 'Bad',
            'times': ['08:00']
          },
          {
            'id': 'fam_zz99zz',
            'label': 'Late',
            'times': ['25:00']
          },
        ],
      });
      final got = <FamilyMedicine>[];
      final poller = FamilyPoller(
        api: api,
        say: (_, __) async => true,
        onConnected: (_, __) async {},
        onMedicine: (m) async => got.add(m),
      );
      await poller.tick();
      expect(got.map((m) => m.id), ['fam_ab12cd']);
      expect(got.single.times, ['08:00', '21:00']);
      expect(got.single.days, [1]);
      expect(got.single.purpose, 'sugar');
    });

    test('a second task waits until the first offer is finished', () async {
      var polls = 0;
      final api = FamilyLinkApi(
        call: (_, __, ___) async {
          polls++;
          return DeviceReply(200, {
            'pending': false,
            'task': {'task_id': 't$polls', 'skill_id': 'sys.torch', 'caregiver_name': 'Ravi'},
          });
        },
        baseUrl: () async => 'http://x',
      );
      final started = <String>[];
      final first = Completer<void>();
      final poller = FamilyPoller(
        api: api,
        say: (_, __) async => true,
        onConnected: (_, __) async {},
        onTaskOffer: (o) {
          started.add(o.taskId);
          return o.taskId == 't1' ? first.future : Future.value();
        },
      );
      await poller.tick();
      await poller.tick();
      expect(started, ['t1']);
      first.complete();
      await Future<void>.delayed(Duration.zero);
      expect(started, ['t1', 't2']);
    });

    test('connected notice saves the name and speaks the template with that name', () async {
      final said = <String>[];
      String? saved;
      final poller = FamilyPoller(
        api: apiReturning({
          'pending': false,
          'label': null,
          'connected': {'name': 'Kavya', 'relation': 'daughter'},
        }),
        say: (key, vars) async {
          said.add('$key:${vars['family']}');
          return true;
        },
        onConnected: (name, relation) async => saved = '$name/$relation',
      );
      await poller.tick();
      expect(saved, 'Kavya/daughter');
      expect(said, ['family.connected:Kavya']);
    });

    test('remind now from the family is spoken with the cleaned label (E20)', () async {
      final said = <String>[];
      final poller = FamilyPoller(
        api: apiReturning({'pending': true, 'label': '  BP\u0007 tablet \n  after food  '}),
        say: (key, vars) async {
          said.add('$key:${vars['label']}');
          return true;
        },
        onConnected: (_, __) async {},
      );
      await poller.tick();
      expect(said, ['family.remind_now:BP tablet after food']);
    });

    test('a blank remind-now label says nothing', () async {
      final said = <String>[];
      final poller = FamilyPoller(
        api: apiReturning({'pending': true, 'label': ' \n '}),
        say: (key, vars) async {
          said.add(key);
          return true;
        },
        onConnected: (_, __) async {},
      );
      await poller.tick();
      expect(said, isEmpty);
    });

    test('an empty poll says nothing', () async {
      final said = <String>[];
      final poller = FamilyPoller(
        api: apiReturning({'pending': false, 'label': null}),
        say: (key, vars) async {
          said.add(key);
          return true;
        },
        onConnected: (_, __) async {},
      );
      await poller.tick();
      expect(said, isEmpty);
    });
  });
}
