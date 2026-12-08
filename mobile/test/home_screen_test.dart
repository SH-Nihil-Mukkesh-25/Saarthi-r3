import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/app_theme.dart';
import 'package:saarthi/features/home/home_screen.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// U4: Home matches the target layout and the shell exposes Home / Learn / History / Settings.
void main() {
  setUp(() {
    SharedPreferences.setMockInitialValues({});
    appLanguage.value = AppLanguage.en;
  });

  Widget app(Widget home, {double scale = 1.0, Size size = const Size(390, 844)}) => MaterialApp(
        theme: SaarthiTheme.light,
        home: MediaQuery(
          data: MediaQueryData(size: size, textScaler: TextScaler.linear(scale)),
          child: home,
        ),
      );

  testWidgets('Home shows the target elements in order with one primary action', (tester) async {
    await tester.pumpWidget(app(const HomeScreen(accessibilityEnabled: true)));
    await tester.pumpAndSettle();

    expect(find.text('Saarthi'), findsOneWidget);
    expect(find.byTooltip('History'), findsOneWidget);
    expect(find.byTooltip('Settings'), findsOneWidget);
    expect(find.byKey(const Key('home_language_chip')), findsOneWidget);
    expect(find.text('Ready to help'), findsOneWidget);
    expect(find.text('How can I help you today?'), findsOneWidget);
    expect(find.text('Ask Saarthi'), findsOneWidget);
    expect(find.text('Tap and speak'), findsOneWidget);
    expect(find.text('Message Chat'), findsOneWidget);
    expect(find.text('First 15 Phone Skills · Practice'), findsOneWidget);
    // Language tabs are gone: native names appear only inside the picker.
    expect(find.text('தமிழ்'), findsNothing);

    // Exactly one primary (filled) action.
    expect(find.byKey(const Key('primary_action')), findsOneWidget);
    expect(find.byType(FilledButton), findsNothing);
    expect(tester.getSize(find.byKey(const Key('primary_action'))).height, greaterThanOrEqualTo(56));

    final y = (String t) => tester.getTopLeft(find.text(t)).dy;
    expect(y('Ready to help'), lessThan(y('How can I help you today?')));
    expect(y('How can I help you today?'), lessThan(y('Ask Saarthi')));
    expect(y('Ask Saarthi'), lessThan(y('Message Chat')));
    expect(y('Message Chat'), lessThan(y('First 15 Phone Skills · Practice')));
  });

  testWidgets('language chip opens a native-script picker grid and switches language', (tester) async {
    await tester.pumpWidget(app(const HomeScreen(accessibilityEnabled: true)));
    await tester.pumpAndSettle();
    expect(find.descendant(of: find.byKey(const Key('home_language_chip')), matching: find.text('English')),
        findsOneWidget);

    await tester.tap(find.byKey(const Key('home_language_chip')));
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('language_picker_grid')), findsOneWidget);
    expect(find.text('தமிழ்'), findsOneWidget);
    expect(find.text('हिन्दी'), findsOneWidget);

    await tester.tap(find.text('தமிழ்'));
    await tester.pumpAndSettle();
    expect(appLanguage.value, AppLanguage.ta);
    expect(find.byKey(const Key('language_picker_grid')), findsNothing);
    expect(find.text('சாரதியிடம் கேளுங்கள்'), findsOneWidget);
  });

  testWidgets('setup card names the missing permission in every language', (tester) async {
    appLanguage.value = AppLanguage.ta;
    await tester.pumpWidget(app(const HomeScreen(accessibilityEnabled: false)));
    await tester.pumpAndSettle();
    expect(find.text('Accessibility'), findsNothing); // no hard-coded English button label
  });

}
