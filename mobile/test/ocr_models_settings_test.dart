import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/ocr_models_copy.dart';
import 'package:saarthi/features/preferences/preferences_screen.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  final hostCalls = <MethodCall>[];

  setUp(() {
    appLanguage.value = AppLanguage.en;
    SharedPreferences.setMockInitialValues({});
    hostCalls.clear();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(
      const MethodChannel('ai.saarthi/host'),
      (call) async {
        hostCalls.add(call);
        if (call.method == 'getOcrModelStatus') {
          return <String, dynamic>{
            'state': 'NOT_DOWNLOADED',
            'downloadedBytes': 0,
            'installedScripts': <String>[],
            'baseUrlConfigured': true,
            'wifiOnly': true,
          };
        }
        if (call.method == 'downloadOcrModels') {
          return <String, dynamic>{
            'state': 'DOWNLOADING',
            'downloadedBytes': 0,
            'installedScripts': <String>[],
            'baseUrlConfigured': true,
            'wifiOnly': true,
          };
        }
        if (call.method == 'deleteOcrModels') {
          return true;
        }
        return null;
      },
    );
  });

  Finder list() => find.byKey(const Key('settings_list'));

  Future<void> scrollTo(WidgetTester tester, Finder target, {double delta = 150}) async {
    await tester.scrollUntilVisible(
      target,
      delta,
      scrollable: find.descendant(of: list(), matching: find.byType(Scrollable)).first,
    );
    await tester.pumpAndSettle();
  }

  testWidgets('OCR model copy covers EN, TA, HI with privacy and size note', (tester) async {
    for (final lang in [AppLanguage.en, AppLanguage.ta, AppLanguage.hi]) {
      expect(OcrModelsCopy.title(lang), isNotEmpty);
      expect(OcrModelsCopy.prompt(lang), contains('10–15 MB'));
      expect(OcrModelsCopy.wifiOnlyLabel(lang), isNotEmpty);
      expect(OcrModelsCopy.downloadButton(lang), isNotEmpty);
      expect(OcrModelsCopy.progress(lang), isNotEmpty);
      expect(OcrModelsCopy.failed(lang), isNotEmpty);
      expect(OcrModelsCopy.deleteButton(lang), isNotEmpty);
    }
    expect(OcrModelsCopy.prompt(AppLanguage.en), contains('never leaves your phone'));
  });

  testWidgets('Local Smart Sight and Cloud Vision switches are separate; Wi-Fi defaults ON', (tester) async {
    await tester.pumpWidget(const MaterialApp(home: PreferencesScreen()));
    await tester.pumpAndSettle();

    await scrollTo(tester, find.byKey(const Key('settings_smart_sight')));
    expect(tester.widget<SwitchListTile>(find.byKey(const Key('settings_smart_sight'))).value, isFalse);

    await scrollTo(tester, find.byKey(const Key('settings_ocr_download')));
    expect(tester.widget<SwitchListTile>(find.byKey(const Key('settings_ocr_wifi_only'))).value, isTrue);
    final btn = tester.widget<ElevatedButton>(find.byKey(const Key('settings_ocr_download')));
    expect(btn.onPressed, isNull);

    await scrollTo(tester, find.byKey(const Key('settings_cloud_vision')));
    expect(tester.widget<SwitchListTile>(find.byKey(const Key('settings_cloud_vision'))).value, isFalse);
  });

  testWidgets('Download, Delete, and Smart Sight revocation invoke bridge methods', (tester) async {
    await tester.pumpWidget(
      MaterialApp(home: PreferencesScreen(onSmartSightConsent: (_) async {})),
    );
    await tester.pumpAndSettle();
    await scrollTo(tester, find.byKey(const Key('settings_smart_sight')));

    // Enable Smart Sight via consent dialog.
    await tester.tap(find.byKey(const Key('settings_smart_sight')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('smart_sight_allow')));
    await tester.pumpAndSettle();

    // Tap Download models.
    await scrollTo(tester, find.byKey(const Key('settings_ocr_download')));
    await tester.tap(find.byKey(const Key('settings_ocr_download')));
    await tester.pumpAndSettle();
    expect(hostCalls.where((c) => c.method == 'downloadOcrModels'), isNotEmpty);

    // Tap Delete models.
    await scrollTo(tester, find.byKey(const Key('settings_ocr_delete')));
    await tester.tap(find.byKey(const Key('settings_ocr_delete')));
    await tester.pumpAndSettle();
    expect(hostCalls.where((c) => c.method == 'deleteOcrModels'), isNotEmpty);

    // Revoking Smart Sight deletes downloaded models as well.
    hostCalls.clear();
    await scrollTo(tester, find.byKey(const Key('settings_smart_sight')), delta: -150);
    await tester.tap(find.byKey(const Key('settings_smart_sight')));
    await tester.pumpAndSettle();
    expect(hostCalls.where((c) => c.method == 'deleteOcrModels'), isNotEmpty);
  });
}
