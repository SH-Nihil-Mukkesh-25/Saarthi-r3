import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/app_theme.dart';
import 'package:saarthi/core/backend_api.dart';
import 'package:saarthi/core/settings_store.dart';
import 'package:saarthi/features/confirm/confirm_screen.dart';
import 'package:saarthi/features/conversation/chat_screen.dart';

GuidancePlan plan({
  String? app = 'com.whatsapp',
  bool grounded = true,
  bool live = false,
  bool serverConfirm = false,
  double? confidence,
  String? goal = 'Send a WhatsApp message',
  int steps = 3,
  bool launch = true,
}) =>
    GuidancePlan(
      replyText: 'ok',
      appPackage: app,
      steps: List.generate(steps, (i) => GuidanceStepItem(caption: 'Tap $i', speechText: 'Tap $i', labels: ['T$i'])),
      isGroundedPlan: grounded,
      isLiveAgent: live,
      serverConfirmRequested: serverConfirm,
      confidence: confidence,
      goal: goal,
      launchTargetOnStart: launch,
    );

class _FakeApi extends SaarthiBackendApi {
  _FakeApi(this.next);
  final GuidancePlan next;
  @override
  Future<GuidancePlan> sendUtterance(String message, AppLanguage lang) async => next;
  @override
  Future<void> prewarmSession(AppLanguage lang) async {}
}

void main() {
  group('ConfirmScreen', () {
    Widget app(Widget child) => MaterialApp(theme: SaarthiTheme.light, home: child);

    testWidgets('shows the understood task with Yes and Change request', (tester) async {
      ConfirmResult? result;
      await tester.pumpWidget(app(Builder(
        builder: (context) => Scaffold(
          body: TextButton(
            onPressed: () async => result = await Navigator.of(context).push(
              MaterialPageRoute(
                builder: (_) => const ConfirmScreen(lang: AppLanguage.en, taskText: 'Send a WhatsApp message'),
              ),
            ),
            child: const Text('go'),
          ),
        ),
      )));
      await tester.tap(find.text('go'));
      await tester.pumpAndSettle();
      expect(find.text('I understood this:'), findsOneWidget);
      expect(find.text('Send a WhatsApp message'), findsOneWidget);
      expect(find.byKey(const Key('confirm_yes')), findsOneWidget);
      expect(find.byKey(const Key('confirm_change')), findsOneWidget);
      expect(tester.getSize(find.byKey(const Key('confirm_yes'))).height, greaterThanOrEqualTo(56));
      await tester.tap(find.byKey(const Key('confirm_yes')));
      await tester.pumpAndSettle();
      expect(result, ConfirmResult.yes);
    });

    testWidgets('voice "no" (Tamil) returns change', (tester) async {
      ConfirmResult? result;
      await tester.pumpWidget(app(Builder(
        builder: (context) => Scaffold(
          body: TextButton(
            onPressed: () async => result = await Navigator.of(context).push(
              MaterialPageRoute(
                builder: (_) => ConfirmScreen(
                  lang: AppLanguage.ta,
                  taskText: 'WhatsApp செய்தி அனுப்பு',
                  listenForAnswer: () async => 'இல்லை',
                ),
              ),
            ),
            child: const Text('go'),
          ),
        ),
      )));
      await tester.tap(find.text('go'));
      await tester.pumpAndSettle();
      expect(result, ConfirmResult.change);
    });
  });

  group('Chat gate', () {
    const host = MethodChannel('ai.saarthi/host');
    final calls = <String>[];
    setUp(() {
      calls.clear();
      appLanguage.value = AppLanguage.en;
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger.setMockMethodCallHandler(host, (c) async {
        calls.add(c.method);
        if (c.method == 'handleVoiceCommand') return false;
        return true;
      });
    });

    testWidgets('ambiguous plan opens Confirm before guidance; Yes starts guidance', (tester) async {
      await tester.pumpWidget(MaterialApp(
        theme: SaarthiTheme.light,
        home: ChatScreen(backendApi: _FakeApi(plan(app: null, goal: 'Open the app'))),
      ));
      await tester.enterText(find.byType(TextField), 'open it');
      await tester.testTextInput.receiveAction(TextInputAction.send);
      await tester.pumpAndSettle();
      expect(find.byType(ConfirmScreen), findsOneWidget);
      expect(calls, isNot(contains('startGuidance')));
      await tester.tap(find.byKey(const Key('confirm_yes')));
      await tester.pumpAndSettle();
      expect(calls, contains('startGuidance'));
    });

    testWidgets('Confirm removes the "Preparing" banner so Yes / No are not covered (device J1)', (tester) async {
      await tester.pumpWidget(MaterialApp(
        theme: SaarthiTheme.light,
        home: ChatScreen(backendApi: _FakeApi(plan(app: null, goal: 'Open the app'))),
      ));
      await tester.enterText(find.byType(TextField), 'open it');
      await tester.testTextInput.receiveAction(TextInputAction.send);
      await tester.pumpAndSettle();
      expect(find.byType(ConfirmScreen), findsOneWidget);
      expect(calls, contains('hidePreparingGuide'));
    });

    testWidgets('grounded low-risk plan skips Confirm', (tester) async {
      await tester.pumpWidget(MaterialApp(
        theme: SaarthiTheme.light,
        home: ChatScreen(backendApi: _FakeApi(plan())),
      ));
      await tester.enterText(find.byType(TextField), 'send a whatsapp message');
      await tester.testTextInput.receiveAction(TextInputAction.send);
      await tester.pumpAndSettle();
      expect(find.byType(ConfirmScreen), findsNothing);
      expect(calls, contains('startGuidance'));
    });

    testWidgets('saved "Always check with me" setting asks even for a clear plan (U16c)', (tester) async {
      SettingsStore.current.value = const SaarthiSettings(alwaysConfirm: true);
      addTearDown(() => SettingsStore.current.value = const SaarthiSettings());
      await tester.pumpWidget(MaterialApp(
        theme: SaarthiTheme.light,
        home: ChatScreen(backendApi: _FakeApi(plan())),
      ));
      await tester.enterText(find.byType(TextField), 'send a whatsapp message');
      await tester.testTextInput.receiveAction(TextInputAction.send);
      await tester.pumpAndSettle();
      expect(find.byType(ConfirmScreen), findsOneWidget);
      expect(calls, isNot(contains('startGuidance')));
    });
  });
}
