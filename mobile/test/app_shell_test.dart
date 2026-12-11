import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/app_theme.dart';
import 'package:saarthi/features/shell/app_shell.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// U4: bottom-navigation shell (Home, Learn, History, Settings).
void main() {
  setUp(() {
    SharedPreferences.setMockInitialValues({});
    appLanguage.value = AppLanguage.en;
    // Host channel stub: History reads the phone's task log (U15).
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(
      const MethodChannel('ai.saarthi/host'),
      (call) async => call.method == 'getTaskOutcomes' ? <dynamic>[] : null,
    );
  });

  Widget app(Widget home, {double scale = 1.0, Size size = const Size(390, 844)}) => MaterialApp(
        theme: SaarthiTheme.light,
        home: MediaQuery(
          data: MediaQueryData(size: size, textScaler: TextScaler.linear(scale)),
          child: home,
        ),
      );

  testWidgets('shell has Home, Medicines, History, Settings and switches tabs', (tester) async {
    await tester.pumpWidget(app(const AppShell(accessibilityEnabled: true)));
    await tester.pumpAndSettle();
    final nav = find.byType(NavigationBar);
    expect(nav, findsOneWidget);
    for (final label in ['Home', 'Medicines', 'History', 'Settings']) {
      expect(find.descendant(of: nav, matching: find.text(label)), findsOneWidget);
    }
    await tester.tap(find.descendant(of: nav, matching: find.text('History')));
    await tester.pumpAndSettle();
    expect(find.textContaining('No tasks yet'), findsOneWidget);
    await tester.tap(find.descendant(of: nav, matching: find.text('Medicines')));
    await tester.pumpAndSettle();
    expect(find.text('Read a medicine label'), findsOneWidget);
    expect(find.text('Learn'), findsNothing);
  });

  testWidgets('Home fits a small phone at 2.0 text scale without overflow', (tester) async {
    await tester.pumpWidget(app(const AppShell(accessibilityEnabled: true), scale: 2.0, size: const Size(360, 640)));
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
    expect(find.byType(NavigationBar), findsOneWidget);
  });
}
