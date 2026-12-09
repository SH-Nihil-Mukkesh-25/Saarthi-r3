import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_language.dart';
import 'package:saarthi/core/app_theme.dart';
import 'package:saarthi/core/saarthi_bridge.dart';
import 'package:saarthi/features/listening/listening_view.dart';

/// U5: Listening screen — mic orb, pulsing rings, live waveform, provider-neutral text, Cancel.
void main() {
  Widget app(Widget child, {bool reduceMotion = false}) => MaterialApp(
        theme: SaarthiTheme.light,
        home: MediaQuery(
          data: MediaQueryData(size: const Size(390, 844), disableAnimations: reduceMotion),
          child: Scaffold(body: child),
        ),
      );

  testWidgets('shows listening state, hint, cancel and finish; no provider names', (tester) async {
    final level = ValueNotifier<double>(0);
    var cancelled = 0, done = 0;
    await tester.pumpWidget(app(ListeningView(
      lang: AppLanguage.en,
      level: level,
      transcribing: false,
      onCancel: () => cancelled++,
      onDone: () => done++,
    )));
    await tester.pump(const Duration(milliseconds: 100));

    expect(find.text('Listening…'), findsOneWidget);
    expect(find.text('Say it in your language…'), findsOneWidget);
    expect(find.byKey(const Key('listening_orb')), findsOneWidget);
    expect(find.byKey(const Key('listening_waveform')), findsOneWidget);
    expect(find.textContaining('Wispr'), findsNothing);
    expect(find.textContaining('Groq'), findsNothing);
    expect(find.textContaining('Whisper'), findsNothing);

    await tester.tap(find.byKey(const Key('listening_cancel')));
    await tester.tap(find.byKey(const Key('voice_done_button')));
    expect(cancelled, 1);
    expect(done, 1);
    expect(tester.getSize(find.byKey(const Key('listening_cancel'))).height, greaterThanOrEqualTo(56));
  });

  testWidgets('waveform follows the live mic level', (tester) async {
    final level = ValueNotifier<double>(0);
    await tester.pumpWidget(app(ListeningView(
      lang: AppLanguage.en, level: level, transcribing: false, onCancel: () {}, onDone: () {})));
    for (final v in [0.1, 0.8, 0.4]) {
      level.value = v;
      await tester.pump(const Duration(milliseconds: 50));
    }
    final paint = tester.widget<CustomPaint>(find.byKey(const Key('listening_waveform')));
    final painter = paint.painter! as WaveformPainter;
    expect(painter.levels.last, closeTo(0.4, 0.001));
    expect(painter.levels, contains(0.8));
  });

  testWidgets('live caption replaces the prompt while the user speaks', (tester) async {
    final partial = ValueNotifier<String>('');
    await tester.pumpWidget(app(ListeningView(
      lang: AppLanguage.en, level: ValueNotifier(0), partial: partial, transcribing: false,
      onCancel: () {}, onDone: () {})));
    expect(find.text('Say it in your language…'), findsOneWidget);
    partial.value = 'open whatsapp';
    await tester.pump();
    expect(find.byKey(const Key('listening_partial')), findsOneWidget);
    expect(find.text('“open whatsapp”'), findsOneWidget);
    expect(find.text('Say it in your language…'), findsNothing);
  });

  testWidgets('transcribing shows Understanding and Tamil is localised', (tester) async {
    await tester.pumpWidget(app(ListeningView(
      lang: AppLanguage.ta, level: ValueNotifier(0), transcribing: true, onCancel: () {}, onDone: () {})));
    await tester.pump(const Duration(milliseconds: 100));
    expect(find.text('புரிந்துகொள்கிறேன்…'), findsOneWidget);
    expect(find.byKey(const Key('voice_done_button')), findsNothing);
  });

  testWidgets('reduce motion: no running animation (settles)', (tester) async {
    await tester.pumpWidget(app(
      ListeningView(lang: AppLanguage.en, level: ValueNotifier(0.5), transcribing: false, onCancel: () {}, onDone: () {}),
      reduceMotion: true,
    ));
    await tester.pumpAndSettle(); // would time out if the ring pulse kept repeating
    expect(find.text('Listening…'), findsOneWidget);
  });

  testWidgets('native onVoiceLevel messages update SaarthiBridge.voiceLevel', (tester) async {
    SaarthiBridge.ensureIncomingHandler();
    final codec = const StandardMethodCodec();
    await tester.binding.defaultBinaryMessenger.handlePlatformMessage(
      'ai.saarthi/host',
      codec.encodeMethodCall(const MethodCall('onVoiceLevel', 0.6)),
      (_) {},
    );
    expect(SaarthiBridge.voiceLevel.value, closeTo(0.6, 0.0001));
  });
}
