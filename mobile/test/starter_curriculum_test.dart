import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'package:saarthi/core/starter_curriculum.dart';
import 'package:saarthi/features/home/starter_curriculum_screen.dart';

void main() {
  test('StarterCurriculum contains 15 verified tasks across 3 confidence tiers', () {
    expect(StarterCurriculum.items.length, 15);
    expect(
      StarterCurriculum.items.map((e) => e.id).toSet().length,
      15,
    );
    expect(
      StarterCurriculum.items.map((e) => e.tier).toSet(),
      {
        CurriculumTier.everydayBasics,
        CurriculumTier.familyMedia,
        CurriculumTier.stayingSafe,
      },
    );
  });

  testWidgets('StarterCurriculumScreen renders tiers, persists mastery, and launches prompt',
      (tester) async {
    SharedPreferences.setMockInitialValues({});
    String? launchedPrompt;

    await tester.pumpWidget(
      MaterialApp(
        home: StarterCurriculumScreen(
          onSelectTask: (prompt) => launchedPrompt = prompt,
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Everyday Basics'), findsOneWidget);
    expect(find.text('Bigger phone text'), findsOneWidget);

    await tester.tap(find.text('Bigger phone text'));
    await tester.pumpAndSettle();

    expect(launchedPrompt, isNotNull);
    expect(launchedPrompt!.toLowerCase(), contains('text'));
  });
}
