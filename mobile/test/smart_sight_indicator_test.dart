import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/settings_store.dart';
import 'package:saarthi/features/home/home_screen.dart';

/// U16c: when Smart sight is on, Home shows it plainly. When off, nothing is shown.
void main() {
  setUp(() => appLanguage.value = AppLanguage.en);
  tearDown(() => SettingsStore.current.value = const SaarthiSettings());

  testWidgets('no Smart sight chip by default', (tester) async {
    await tester.pumpWidget(const MaterialApp(home: HomeScreen(accessibilityEnabled: true)));
    expect(find.byKey(const Key('home_smart_sight_chip')), findsNothing);
  });

  testWidgets('chip appears as soon as Smart sight is turned on', (tester) async {
    await tester.pumpWidget(const MaterialApp(home: HomeScreen(accessibilityEnabled: true)));
    SettingsStore.current.value = const SaarthiSettings(smartSight: true);
    await tester.pump();
    expect(find.byKey(const Key('home_smart_sight_chip')), findsOneWidget);
    expect(find.text('Smart sight on'), findsOneWidget);
  });
}
