import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/app_theme.dart';
import 'package:saarthi/core/starter_curriculum.dart';
import 'package:saarthi/features/home/starter_curriculum_screen.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// U14: Learn says honestly that the list is a seeded starter set, and a skill counts as practiced
/// only after a verified finish on the phone (fixes B-08).
void main() {
  setUp(() {
    SharedPreferences.setMockInitialValues({});
    appLanguage.value = AppLanguage.en;
  });

  Widget app(Widget w) => MaterialApp(theme: SaarthiTheme.light, home: w);

  testWidgets('shows the seeded starter-set label', (tester) async {
    await tester.pumpWidget(app(StarterCurriculumScreen(onSelectTask: (_) {}, verifiedLoader: () async => {})));
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('learn_seeded_label')), findsOneWidget);
    expect(find.textContaining('Starter set'), findsOneWidget);
  });

  testWidgets('tapping a skill opens it but does not mark it practiced', (tester) async {
    CurriculumTask? opened;
    await tester.pumpWidget(app(StarterCurriculumScreen(
      onSelectTask: (_) {},
      onSelectCurriculumTask: (task, prompt) => opened = task,
      verifiedLoader: () async => {},
    )));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Bigger phone text'));
    await tester.pumpAndSettle();
    expect(opened, isNotNull);
    expect(find.textContaining('0 of 15 practiced'), findsOneWidget);
    expect(await CurriculumMasteryStore.loadCompletedIds(), isEmpty);
  });

  testWidgets('a verified finish marks the skill practiced and is remembered', (tester) async {
    final id = StarterCurriculum.items.first.id;
    await tester.pumpWidget(app(StarterCurriculumScreen(onSelectTask: (_) {}, verifiedLoader: () async => {id})));
    await tester.pumpAndSettle();
    expect(find.textContaining('1 of 15 practiced'), findsOneWidget);
    expect(find.bySemanticsLabel(RegExp('Practiced')), findsWidgets);
    expect(await CurriculumMasteryStore.loadCompletedIds(), {id});
  });

  testWidgets('old tap-based marks are ignored', (tester) async {
    SharedPreferences.setMockInitialValues({'saarthi_curriculum_practiced_ids': ['whatsapp_font']});
    await tester.pumpWidget(app(StarterCurriculumScreen(onSelectTask: (_) {}, verifiedLoader: () async => {})));
    await tester.pumpAndSettle();
    expect(find.textContaining('0 of 15 practiced'), findsOneWidget);
  });
}
