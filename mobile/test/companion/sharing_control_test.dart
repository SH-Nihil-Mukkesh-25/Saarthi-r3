import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/companion/companion_bridge.dart';
import 'package:saarthi/companion/family/sharing_control.dart';

void main() {
  group('isStopSharingRequest', () {
    for (final t in [
      'stop sharing with my family',
      'Saarthi, please stop sharing everything with family',
      "don't share with my family",
      'குடும்பத்துடன் பகிர்வதை நிறுத்து',
      'परिवार के साथ साझा करना बंद करो',
    ]) {
      test('matches: $t', () => expect(SharingControl.isStopSharingRequest(t), isTrue));
    }
    for (final t in ['share a photo with my family', 'stop the alarm', 'call my son']) {
      test('ignores: $t', () => expect(SharingControl.isStopSharingRequest(t), isFalse));
    }
  });

  SharingControl control(List<String> log, {required bool yes, bool serverOk = true}) => SharingControl(
        confirm: () async {
          log.add('confirm');
          return yes;
        },
        setConsentOff: (source) async => log.add('consent_off:$source'),
        revokeServer: () async {
          log.add('revoke');
          return serverOk;
        },
        clearLocal: () async => log.add('clear'),
        say: (key) async => log.add('say:$key'),
      );

  test('no means nothing changes', () async {
    final log = <String>[];
    expect(await control(log, yes: false).stopSharing(source: 'voice'), isNull);
    expect(log, ['confirm']);
  });

  test('yes turns consent off first, then purges the server, then forgets locally', () async {
    final log = <String>[];
    expect(await control(log, yes: true).stopSharing(source: 'voice'), isTrue);
    expect(log, ['confirm', 'consent_off:voice', 'revoke', 'clear', 'say:family.share.stopped']);
  });

  test('server unreachable still stops sharing on the phone', () async {
    final log = <String>[];
    expect(await control(log, yes: true, serverOk: false).stopSharing(source: 'settings'), isFalse);
    expect(log, contains('consent_off:settings'));
    expect(log, contains('clear'));
  });

  testWidgets('confirmation dialog speaks the vetted line and needs an explicit yes', (tester) async {
    final spoken = <String>[];
    bool? answer;
    await tester.pumpWidget(MaterialApp(
      home: Builder(
        builder: (ctx) => TextButton(
          onPressed: () async => answer = await confirmStopSharingDialog(ctx, (k) async => spoken.add(k)),
          child: const Text('go'),
        ),
      ),
    ));
    await tester.tap(find.text('go'));
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('stop_sharing_dialog')), findsOneWidget);
    expect(spoken, ['family.share.stop.confirm']);
    await tester.tap(find.byKey(const Key('stop_sharing_yes')));
    await tester.pumpAndSettle();
    expect(answer, isTrue);
  });

  testWidgets('stop sharing turns share_with_family, emergency_sharing and memory_family_share OFF on the phone', (tester) async {
    final calls = <MethodCall>[];
    final messenger = TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(CompanionBridge.channel, (call) async {
      calls.add(call);
      return true;
    });
    addTearDown(() => messenger.setMockMethodCallHandler(CompanionBridge.channel, null));
    late BuildContext context;
    await tester.pumpWidget(MaterialApp(home: Builder(builder: (ctx) {
      context = ctx;
      return const SizedBox();
    })));
    await liveSharingControl(context).setConsentOff('voice');
    final offs = calls.where((c) => c.method == 'setConsent').map((c) => c.arguments as Map).toList();
    expect(offs.map((a) => a['key']), ['share_with_family', 'emergency_sharing', 'memory_family_share']);
    expect(offs.every((a) => a['on'] == false && a['source'] == 'voice'), isTrue);
  });
}