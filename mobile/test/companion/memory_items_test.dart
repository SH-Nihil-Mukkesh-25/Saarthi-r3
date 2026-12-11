import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/companion/companion_bridge.dart';
import 'package:saarthi/companion/memory/memory_bridge.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  final calls = <MethodCall>[];

  setUp(() {
    calls.clear();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(
      CompanionBridge.channel,
      (call) async {
        calls.add(call);
        switch (call.method) {
          case 'memory.saveItem':
            return 7;
          case 'memory.items':
            return [
              {'id': 7, 'type': 'place', 'name': 'Temple', 'attrs': {'address': 'Mylapore'}},
              {'id': 'bad'},
            ];
        }
        return null;
      },
    );
  });

  test('saveItem sends type, name, attrs and source', () async {
    expect(await MemoryBridge.saveItem(type: 'place', name: 'Temple', attrs: {'address': 'Mylapore'}), 7);
    expect(calls.single.arguments, {
      'type': 'place',
      'name': 'Temple',
      'attrs': {'address': 'Mylapore'},
      'source': 'senior_voice',
    });
  });

  test('items keeps well-formed rows only', () async {
    final items = await MemoryBridge.items('place');
    expect(items, hasLength(1));
    expect(items.single.name, 'Temple');
    expect(items.single.attrs, {'address': 'Mylapore'});
  });
}
