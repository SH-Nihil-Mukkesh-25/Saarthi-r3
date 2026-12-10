import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/companion/companion_bridge.dart';
import 'package:saarthi/companion/med/med_bridge.dart';
import 'package:saarthi/companion/med/med_intercept.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  group('MedIntercept.mightHandle', () {
    test('lets every positive red-flag phrase through to the native rules', () {
      final lines = File('android/app/src/test/resources/redflag/positive.txt')
          .readAsLinesSync()
          .map((l) => l.trim())
          .where((l) => l.isNotEmpty && !l.startsWith('#'))
          .map((l) => l.substring(l.indexOf('|') + 1))
          .toList();
      expect(lines.length, greaterThanOrEqualTo(30));
      for (final l in lines) {
        expect(MedIntercept.mightHandle(l), isTrue, reason: l);
      }
    });

    test('lets medicine questions through, including Hindi spelling variants', () {
      for (final q in [
        'Which tablet should I take now?',
        'What is Thyronorm for?',
        'இந்த மருந்து எதுக்கு?',
        'अभी कौन सी दवा लेनी है?',
        'ज़हर खा लिया',
        'उसने जहर खा लिया',
        'साँस नहीं आ रही',
        'dolo saapdalama fever ku',
      ]) {
        expect(MedIntercept.mightHandle(q), isTrue, reason: q);
      }
    });

    test('lets "I took it" through in every language, even without a medicine word', () {
      for (final s in ['I took it', 'I have taken it', 'சாப்பிட்டேன்', 'போட்டுட்டேன்', 'saapten', 'ले ली', 'खा लिया', 'le li', 'kha liya']) {
        expect(MedIntercept.mightHandle(s), isTrue, reason: s);
      }
    });

    test('everyday guide requests skip the native check', () {
      for (final s in ['show me again', 'Open WhatsApp settings', 'Instagram private account', 'Play bhajan songs', 'வாட்ஸ்அப் திற']) {
        expect(MedIntercept.mightHandle(s), isFalse, reason: s);
      }
    });
  });

  group('MedIntercept', () {
    late List<String> log;

    MedIntercept intercept(MedRouteResult r, {String choice = 'no', bool callFamily = false}) {
      log = [];
      return MedIntercept(
        route: (text, lang) async => r,
        chooseRedFlag: (res) async {
          log.add('choose:${res.family}');
          return choice;
        },
        redFlagAction: (action, lang) async {
          log.add('action:$action');
          return action == 'no' ? 'dismissed line' : 'dialer line';
        },
        confirmCallFamily: (res) async {
          log.add('confirm');
          return callFamily;
        },
        dialFamily: () async {
          log.add('dial_family');
          return true;
        },
        say: (line) async => log.add('say:$line'),
      );
    }

    test('red flag asks first and only dials on a tap', () async {
      const r = MedRouteResult(kind: 'red_flag', text: 'This sounds serious.', ruleId: 'chest_pain', family: 'Karthik');
      final yes = await intercept(r, choice: 'ambulance').handle('chest pain', 'en');
      expect(yes.handled, isTrue);
      expect(log, ['choose:Karthik', 'action:ambulance', 'say:dialer line']);
      expect(yes.replies, ['This sounds serious.', 'dialer line']);

      final no = await intercept(r, choice: 'no').handle('chest pain', 'en');
      expect(no.handled, isTrue);
      expect(log, ['choose:Karthik', 'action:no', 'say:dismissed line']);
    });

    test('label answer is spoken and kept on the phone', () async {
      final out = await intercept(const MedRouteResult(kind: 'answer', text: 'It is time for small white tablet.')).handle('which tablet now', 'en');
      expect(out.handled, isTrue);
      expect(log, ['say:It is time for small white tablet.']);
    });

    test('taken is spoken and kept on the phone', () async {
      final out = await intercept(const MedRouteResult(kind: 'taken', text: 'Good. I marked small white tablet as taken.')).handle('I took it', 'en');
      expect(out.handled, isTrue);
      expect(out.replies, ['Good. I marked small white tablet as taken.']);
      expect(log, ['say:Good. I marked small white tablet as taken.']);
    });

    test('decline offers the family call and dials only on yes', () async {
      const r = MedRouteResult(kind: 'decline', text: 'I cannot answer. Shall I call Karthik?', offerFamily: true, family: 'Karthik');
      await intercept(r, callFamily: true).handle('can I take two', 'en');
      expect(log, ['confirm', 'dial_family']);
      await intercept(r).handle('can I take two', 'en');
      expect(log, ['confirm']);
      await intercept(const MedRouteResult(kind: 'decline', text: 'Ask your doctor.')).handle('can I take two', 'en');
      expect(log, ['say:Ask your doctor.']);
    });

    test('anything else goes on to the normal flow', () async {
      final out = await intercept(MedRouteResult.none).handle('play songs', 'en');
      expect(out.handled, isFalse);
      expect(log, isEmpty);
    });
  });

  group('MedBridge channel', () {
    final calls = <MethodCall>[];

    setUp(() {
      calls.clear();
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(CompanionBridge.channel, (call) async {
        calls.add(call);
        switch (call.method) {
          case 'med.route':
            return {'kind': 'answer', 'text': 'line', 'ruleId': null, 'offerFamily': false, 'family': null};
          case 'med.list':
            return {
              'reminders': [
                {'id': 'm_1', 'label': 'white tablet', 'purpose': 'bp', 'times': ['08:00'], 'days': [1, 2], 'source': 'family', 'active': true},
                {'broken': true},
              ],
              'doses': [],
            };
          case 'med.upsert':
            return {'ok': true, 'id': 'm_2'};
          case 'med.migrate':
            return 1;
        }
        return null;
      });
    });

    tearDown(() {
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(CompanionBridge.channel, null);
    });

    test('route, list, upsert and migrate map plain values', () async {
      final r = await MedBridge.route('which tablet', 'ta');
      expect(r.kind, 'answer');
      expect(calls.last.arguments, {'text': 'which tablet', 'lang': 'ta'});

      final list = await MedBridge.list();
      expect(list.single.label, 'white tablet');
      expect(list.single.times, ['08:00']);

      expect(await MedBridge.upsert(label: 'x', times: ['08:00'], purpose: 'bp'), 'm_2');
      expect(await MedBridge.migrate([{'id': 'rem_1', 'label': 'x', 'hhmm': '08:00'}]), 1);
    });

    test('a missing native side reads as nothing happened', () async {
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(CompanionBridge.channel, null);
      expect((await MedBridge.route('x', 'en')).kind, 'none');
      expect(await MedBridge.list(), isEmpty);
      expect(await MedBridge.dialFamily(), isFalse);
    });
  });
}
