import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/settings_store.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// U16: settings persist (fixes B-06); every consent defaults OFF; Smart sight reaches the phone (B-07).
void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  final calls = <MethodCall>[];

  setUp(() {
    calls.clear();
    SharedPreferences.setMockInitialValues({});
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(
      const MethodChannel('ai.saarthi/host'),
      (c) async {
        calls.add(c);
        return true;
      },
    );
  });

  test('defaults: consents off, normal confirm, 0.85x speech', () async {
    final s = await SettingsStore.load();
    expect(s.smartSight, isFalse);
    expect(s.shareContactNames, isFalse);
    expect(s.alwaysConfirm, isFalse);
    expect(s.speechRate, 0.85);
    expect(s.captionScript, 'native');
    expect(s.orbAlwaysAvailable, isFalse);
  });

  test('natural voice defaults on, is saved and sent to the phone', () async {
    expect((await SettingsStore.load()).naturalVoice, isTrue);
    await SettingsStore.save(const SaarthiSettings(naturalVoice: false));
    expect((await SettingsStore.load()).naturalVoice, isFalse);
    final apply = calls.where((c) => c.method == 'applySettings').last;
    expect((apply.arguments as Map)['naturalVoice'], isFalse);
  });

  test('A07: stop when I speak defaults OFF, is saved and sent to the phone', () async {
    expect((await SettingsStore.load()).stopWhenISpeak, isFalse);
    await SettingsStore.save(const SaarthiSettings(stopWhenISpeak: true));
    expect((await SettingsStore.load()).stopWhenISpeak, isTrue);
    final apply = calls.where((c) => c.method == 'applySettings').last;
    expect((apply.arguments as Map)['stopWhenISpeak'], isTrue);
  });

  test('A09: voice defaults to daughter, is saved and sent to the phone', () async {
    expect((await SettingsStore.load()).voice, 'daughter');
    await SettingsStore.save(const SaarthiSettings(voice: 'son'));
    expect((await SettingsStore.load()).voice, 'son');
    final apply = calls.where((c) => c.method == 'applySettings').last;
    expect((apply.arguments as Map)['voice'], 'son');
  });

  test('A09: an unknown stored voice reads back as daughter', () async {
    SharedPreferences.setMockInitialValues({'settings_voice': 'uncle'});
    expect((await SettingsStore.load()).voice, 'daughter');
  });

  test('orb setting is saved and sent to the phone (U17c)', () async {
    await SettingsStore.save(const SaarthiSettings(orbAlwaysAvailable: true));
    expect((await SettingsStore.load()).orbAlwaysAvailable, isTrue);
    final apply = calls.where((c) => c.method == 'applySettings').last;
    expect((apply.arguments as Map)['orbAlwaysAvailable'], isTrue);
  });

  test('changes are saved and read back', () async {
    final s = (await SettingsStore.load()).copyWith(smartSight: true, speechRate: 0.7, alwaysConfirm: true, captionScript: 'latin');
    await SettingsStore.save(s);
    final again = await SettingsStore.load();
    expect(again.smartSight, isTrue);
    expect(again.speechRate, 0.7);
    expect(again.alwaysConfirm, isTrue);
    expect(again.captionScript, 'latin');
    expect(SettingsStore.current.value.smartSight, isTrue);
  });

  test('saving sends Smart sight and speech rate to the phone', () async {
    await SettingsStore.save(const SaarthiSettings(smartSight: true, speechRate: 1.0));
    final apply = calls.where((c) => c.method == 'applySettings').single;
    expect((apply.arguments as Map)['smartSight'], isTrue);
    expect((apply.arguments as Map)['speechRate'], 1.0);
  });

  test('speech rate is kept in a safe range', () {
    expect(const SaarthiSettings(speechRate: 3).copyWith().clampedRate, 1.2);
    expect(const SaarthiSettings(speechRate: 0.1).clampedRate, 0.6);
  });
}
