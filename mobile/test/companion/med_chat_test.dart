import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:saarthi/companion/companion_bridge.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/backend_api.dart';
import 'package:saarthi/features/conversation/chat_screen.dart';

/// Phase 6: what the senior says about a red flag or a medicine never reaches the backend.
void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const hostChannel = MethodChannel('ai.saarthi/host');
  final companionCalls = <MethodCall>[];
  final backendBodies = <String>[];
  String? spoken;
  var sentFrom = 0;

  /// Any backend request made after the senior pressed send (startup health/register/session excluded).
  bool backendHeard() => backendBodies.length > sentFrom || backendBodies.any((b) => spoken != null && b.contains(spoken!));
  late Map<String, Object?> route;

  setUp(() {
    SharedPreferences.setMockInitialValues({});
    appLanguage.value = AppLanguage.en;
    companionCalls.clear();
    backendBodies.clear();
    spoken = null;
    final messenger = TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(hostChannel, (call) async => true);
    messenger.setMockMethodCallHandler(CompanionBridge.channel, (call) async {
      companionCalls.add(call);
      switch (call.method) {
        case 'med.route':
          return route;
        case 'med.redFlagAction':
          final action = (call.arguments as Map)['action'];
          return {'dialed': action != 'no', 'text': action == 'no' ? 'Okay. Call 108 if worse.' : 'Press the green button.'};
        case 'getLine':
          final args = call.arguments as Map;
          final vars = (args['vars'] as Map?) ?? const {};
          return {
            'redflag.button.ambulance': 'Call 108',
            'redflag.button.family': 'Call ${vars['family']}',
            'redflag.button.no': 'No, I am okay',
            'med.button.no': 'No, thanks',
          }[args['key']];
      }
      return null;
    });
  });

  tearDown(() {
    final messenger = TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(hostChannel, null);
    messenger.setMockMethodCallHandler(CompanionBridge.channel, null);
  });

  SaarthiBackendApi countingApi() => SaarthiBackendApi(
        client: MockClient((request) async {
          backendBodies.add('${request.url} ${request.body}');
          if (request.url.path.endsWith('/health/live')) return http.Response('{"status":"ok"}', 200);
          if (request.url.path.endsWith('/devices/register')) return http.Response('{"device_token":"t"}', 201);
          if (request.url.path.endsWith('/v1/sessions')) return http.Response('{"session_id":"s1"}', 201);
          return http.Response('{}', 500);
        }),
      );

  Future<void> say(WidgetTester tester, String text) async {
    await tester.pumpWidget(MaterialApp(home: ChatScreen(backendApi: countingApi(), connectivityChecker: () async => true)));
    await tester.pumpAndSettle();
    spoken = text;
    sentFrom = backendBodies.length;
    await tester.enterText(find.byType(TextField), text);
    await tester.tap(find.byIcon(Icons.send));
    await tester.pumpAndSettle();
  }

  testWidgets('red flag: confirmation first, dial only on tap, nothing sent to the backend', (tester) async {
    route = {'kind': 'red_flag', 'text': 'This sounds serious. Call for help?', 'ruleId': 'chest_pain', 'offerFamily': false, 'family': 'Karthik'};
    await say(tester, 'I have chest pain');

    // A35: a full-screen card, not a small dialog.
    expect(find.byKey(const Key('redflag_card')), findsOneWidget);
    expect(find.byType(AlertDialog), findsNothing);
    expect(find.text('Call 108'), findsOneWidget);
    expect(find.text('Call Karthik'), findsOneWidget);
    expect(companionCalls.where((c) => c.method == 'med.redFlagAction'), isEmpty, reason: 'no dialling before a tap');

    await tester.tap(find.byKey(const Key('redflag_ambulance')));
    await tester.pumpAndSettle();

    final action = companionCalls.singleWhere((c) => c.method == 'med.redFlagAction');
    expect((action.arguments as Map)['action'], 'ambulance');
    expect(find.text('Press the green button.'), findsOneWidget);
    expect(backendHeard(), isFalse);
  });

  testWidgets('red flag "no" only answers', (tester) async {
    route = {'kind': 'red_flag', 'text': 'This sounds serious. Call for help?', 'ruleId': 'breathing', 'offerFamily': false, 'family': null};
    await say(tester, "I can't breathe");
    expect(find.byKey(const Key('redflag_family')), findsNothing, reason: 'no family number saved');
    await tester.tap(find.byKey(const Key('redflag_no')));
    await tester.pumpAndSettle();
    expect((companionCalls.singleWhere((c) => c.method == 'med.redFlagAction').arguments as Map)['action'], 'no');
    expect(backendHeard(), isFalse);
  });

  testWidgets('A35: the red flag card cannot be closed with back; only a button answers', (tester) async {
    route = {'kind': 'red_flag', 'text': 'This sounds serious. Call for help?', 'ruleId': 'chest_pain', 'offerFamily': false, 'family': null};
    await say(tester, 'I have chest pain');
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('redflag_card')), findsOneWidget);
    await tester.tap(find.byKey(const Key('redflag_no')));
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('redflag_card')), findsNothing);
  });

  testWidgets('label answer stays on the phone', (tester) async {
    route = {'kind': 'answer', 'text': 'It is time for small white tablet, the 08:00 dose.', 'offerFamily': false};
    await say(tester, 'Which tablet now?');
    expect(find.text('It is time for small white tablet, the 08:00 dose.'), findsOneWidget);
    expect(backendHeard(), isFalse);
  });

  testWidgets('medical question is declined with a family call offer', (tester) async {
    route = {'kind': 'decline', 'text': "I can't answer medical questions. Shall I call Karthik?", 'offerFamily': true, 'family': 'Karthik'};
    await say(tester, 'Can I take two tablets?');
    expect(find.byKey(const Key('med_decline_dialog')), findsOneWidget);
    await tester.tap(find.byKey(const Key('med_decline_no')));
    await tester.pumpAndSettle();
    expect(companionCalls.where((c) => c.method == 'med.dialFamily'), isEmpty);
    expect(backendHeard(), isFalse);
  });

  testWidgets('everything else still goes to the backend', (tester) async {
    route = {'kind': 'none'};
    await say(tester, 'How do I make a video call?');
    expect(backendHeard(), isTrue);
  });
}
