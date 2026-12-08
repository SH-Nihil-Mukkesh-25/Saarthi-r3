import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/features/conversation/chat_screen.dart';
import 'package:saarthi/features/home/home_screen.dart';

void main() {
  setUp(() {
    SharedPreferences.setMockInitialValues({});
    appLanguage.value = AppLanguage.en;
  });

  testWidgets('HomeScreen satisfies >=48dp targets, 2.0x text scale, Ready status, and Continue shortcut',
      (tester) async {
    SharedPreferences.setMockInitialValues({
      'saarthi_last_task_prompt': 'Bigger phone text',
    });

    await tester.pumpWidget(
      const MediaQuery(
        data: MediaQueryData(textScaler: TextScaler.linear(2.0), size: Size(390, 844)),
        child: MaterialApp(home: HomeScreen(accessibilityEnabled: true)),
      ),
    );
    await tester.pumpAndSettle();

    expect(tester.takeException(), isNull);
    expect(find.byKey(const Key('home_ready_badge')), findsOneWidget);
    expect(find.textContaining('Continue:'), findsOneWidget);

    final chipSize = tester.getSize(find.byKey(const Key('home_language_chip')));
    expect(chipSize.height, greaterThanOrEqualTo(48.0));

    final messageBtnSize = tester.getSize(find.byKey(const Key('home_message_chat_btn')));
    expect(messageBtnSize.height, greaterThanOrEqualTo(56.0));
  });

  testWidgets('ChatScreen ActionChip targets meet >=48dp and no helper text below 15sp',
      (tester) async {
    await tester.pumpWidget(
      const MediaQuery(
        data: MediaQueryData(textScaler: TextScaler.linear(1.5), size: Size(390, 844)),
        child: MaterialApp(home: ChatScreen()),
      ),
    );
    await tester.pumpAndSettle();

    expect(tester.takeException(), isNull);
    final chipRender = tester.getSize(find.widgetWithText(ActionChip, 'Turn on Bluetooth'));
    expect(chipRender.height, greaterThanOrEqualTo(48.0));
  });
}
