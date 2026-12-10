import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/companion/memory/memory_bridge.dart';
import 'package:saarthi/companion/memory/memory_intercept.dart';

void main() {
  late List<String> said;
  late List<String> dialed;
  late List<int> forgotten;
  late bool answerYes;

  MemoryIntercept build({
    MemoryResolution? resolution,
    (int, String)? last,
    bool dialOk = true,
  }) {
    return MemoryIntercept(
      resolve: (_) async => resolution,
      dial: (p) async {
        dialed.add(p);
        return dialOk;
      },
      lastCreated: () async => last,
      forget: (id) async {
        forgotten.add(id);
        return true;
      },
      confirm: (key, vars) async {
        said.add('$key:${vars.values.join(',')}');
        return answerYes;
      },
      say: (key, vars) async => said.add('$key:${vars.values.join(',')}'),
    );
  }

  setUp(() {
    said = [];
    dialed = [];
    forgotten = [];
    answerYes = true;
  });

  test('call my son opens the dialer and says so, never sent on', () async {
    final out = await build(
      resolution: const MemoryResolution(kind: 'resolved', name: 'Ravi', phone: '+919876543210'),
    ).handle('call my son');
    expect(out.handled, isTrue);
    expect(out.rewrite, isNull);
    expect(dialed, ['+919876543210']);
    expect(said, ['memory.dialing:Ravi']);
  });

  test('WhatsApp call becomes the guided call with the name only', () async {
    final out = await build(
      resolution: const MemoryResolution(kind: 'resolved', name: 'Ravi', phone: '+919876543210', whatsapp: true),
    ).handle('WhatsApp call my son');
    expect(out.rewrite, 'Make a WhatsApp video call to Ravi');
    expect(out.rewrite, isNot(contains('98765')));
    expect(dialed, isEmpty);
  });

  test('two matches ask which one', () async {
    final out = await build(
      resolution: const MemoryResolution(kind: 'ambiguous', name: 'Ravi', other: 'Kumar'),
    ).handle('call my son');
    expect(out.handled, isTrue);
    expect(said, ['memory.ambiguous:Ravi,Kumar']);
    expect(dialed, isEmpty);
  });

  test('no number says so', () async {
    await build(resolution: const MemoryResolution(kind: 'no_number', name: 'Ravi')).handle('call my son');
    expect(said, ['memory.no_number:Ravi']);
  });

  test('anything else passes through', () async {
    final out = await build().handle('how do I send a photo');
    expect(out.handled, isFalse);
  });

  test('forget that asks first and deletes only on yes', () async {
    await build(last: (7, 'Ravi')).handle('forget that');
    expect(said, ['memory.forget.confirm:Ravi', 'memory.forgot:']);
    expect(forgotten, [7]);

    said.clear();
    forgotten.clear();
    answerYes = false;
    await build(last: (7, 'Ravi')).handle('forget that');
    expect(forgotten, isEmpty);
    expect(said, ['memory.forget.confirm:Ravi']);
  });

  test('forget that with nothing remembered', () async {
    await build().handle('forget it');
    expect(said, ['memory.nothing_to_forget:']);
  });

  test('only call and forget requests reach the native store', () {
    for (final s in ['call my son', 'magan-ukku call pannu', 'बेटे को फोन करो', 'forget that']) {
      expect(MemoryIntercept.mightHandle(s), isTrue, reason: s);
    }
    for (final s in ['WhatsApp font size', 'Open Instagram', 'how do I send a photo']) {
      expect(MemoryIntercept.mightHandle(s), isFalse, reason: s);
    }
  });

  test('forget phrases in three languages', () {
    for (final s in ['forget that', 'Please forget what I said', 'அதை மறந்துவிடு', 'adha marandhudu', 'भूल जाओ', 'bhool jao']) {
      expect(MemoryIntercept.isForgetRequest(s), isTrue, reason: s);
    }
    for (final s in ['I forget my password', 'how do I call']) {
      expect(MemoryIntercept.isForgetRequest(s), isFalse, reason: s);
    }
  });
}
