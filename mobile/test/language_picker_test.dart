import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/app_theme.dart';
import 'package:saarthi/features/language/language_picker.dart';

/// U4/U7: language picker is a grid of native-script names; selecting applies and closes.
void main() {
  setUp(() => appLanguage.value = AppLanguage.en);

  testWidgets('picker shows native names in a grid and applies the choice', (tester) async {
    await tester.pumpWidget(MaterialApp(
      theme: SaarthiTheme.light,
      home: Builder(
        builder: (context) => Scaffold(
          body: TextButton(onPressed: () => showLanguagePicker(context), child: const Text('open')),
        ),
      ),
    ));
    await tester.tap(find.text('open'));
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('language_picker_grid')), findsOneWidget);
    for (final l in AppLanguage.values) {
      expect(find.text(l.nativeName), findsOneWidget);
      expect(tester.getSize(find.byKey(Key('language_tile_${l.code}'))).height, greaterThanOrEqualTo(48));
    }
    await tester.tap(find.text('हिन्दी'));
    await tester.pumpAndSettle();
    expect(appLanguage.value, AppLanguage.hi);
    expect(find.byKey(const Key('language_picker_grid')), findsNothing);
  });
}
