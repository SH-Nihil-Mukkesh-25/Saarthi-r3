import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_theme.dart';
import 'package:saarthi/core/saarthi_fonts.dart';

/// U3: bundled Noto fonts are registered, used by both themes, and actually *shape* Indic text
/// (conjuncts, ligatures, vowel-sign reordering) instead of just drawing isolated glyphs.
/// ZWNJ (U+200C) forbids a conjunct/ligature, so a correctly shaped cluster must lay out
/// narrower than its forcibly broken form.
const _zwnj = '‌';

Future<void> _loadFonts() async {
  for (final entry in SaarthiFonts.assets.entries) {
    final loader = FontLoader(entry.key);
    for (final path in entry.value) {
      loader.addFont(rootBundle.load(path));
    }
    await loader.load();
  }
}

double _width(String text, String family, {double size = 40}) {
  final p = TextPainter(
    text: TextSpan(
      text: text,
      style: TextStyle(fontFamily: family, fontFamilyFallback: SaarthiFonts.fallback, fontSize: size),
    ),
    textDirection: TextDirection.ltr,
  )..layout();
  return p.width;
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  setUpAll(_loadFonts);

  test('both themes use the bundled family with Tamil and Devanagari fallback', () {
    for (final t in [SaarthiTheme.light, SaarthiTheme.dark]) {
      final style = t.textTheme.bodyLarge!;
      expect(style.fontFamily, SaarthiFonts.latin);
      expect(style.fontFamilyFallback, SaarthiFonts.fallback);
    }
    expect(SaarthiFonts.fallback, [SaarthiFonts.tamil, SaarthiFonts.devanagari]);
  });

  test('Devanagari conjuncts shape (क्ष, त्र, ज्ञ, श्र)', () {
    for (final pair in [['क्', 'ष'], ['त्', 'र'], ['ज्', 'ञ'], ['श्', 'र']]) {
      final joined = _width(pair.join(), SaarthiFonts.devanagari);
      final broken = _width(pair.join(_zwnj), SaarthiFonts.devanagari);
      expect(joined, lessThan(broken), reason: '${pair.join()} should form a conjunct');
    }
  });

  test('Tamil ligatures shape (க்ஷ, ஸ்ரீ)', () {
    for (final pair in [['க்', 'ஷ'], ['ஸ்', 'ரீ']]) {
      final joined = _width(pair.join(), SaarthiFonts.tamil);
      final broken = _width(pair.join(_zwnj), SaarthiFonts.tamil);
      expect(joined, lessThan(broken), reason: '${pair.join()} should form a ligature');
    }
  });

  test('Tamil two-part vowel sign and Hindi i-matra are laid out as one cluster', () {
    // A standalone vowel sign is drawn on a dotted circle; a correctly formed cluster is narrower
    // than consonant + standalone sign. கொ = க + ொ (the sign wraps the consonant); हि has the
    // i-matra reordered before the consonant.
    for (final c in [['க', 'ொ', SaarthiFonts.tamil], ['ह', 'ि', SaarthiFonts.devanagari]]) {
      final cluster = _width(c[0] + c[1], c[2]);
      final apart = _width(c[0], c[2]) + _width(c[1], c[2]);
      expect(cluster, lessThan(apart), reason: '${c[0]}${c[1]} should shape as one cluster');
    }
  });

  testWidgets('mixed-language text lays out without overflow at 2.0 scale', (tester) async {
    const mixed = 'WhatsApp-ல் message அனுப்பு · हिन्दी में Settings खोलें';
    await tester.pumpWidget(MaterialApp(
      theme: SaarthiTheme.light,
      home: const MediaQuery(
        data: MediaQueryData(size: Size(400, 800), textScaler: TextScaler.linear(2.0)),
        child: Scaffold(body: Text(mixed)),
      ),
    ));
    expect(tester.takeException(), isNull);
    final text = tester.widget<Text>(find.text(mixed));
    expect(text.data, mixed);
  });
  test('app-bar titles and button labels also use the bundled fonts (U18b)', () {
    for (final t in [SaarthiTheme.light, SaarthiTheme.dark]) {
      expect(t.appBarTheme.titleTextStyle!.fontFamily, SaarthiFonts.latin);
      expect(t.appBarTheme.titleTextStyle!.fontFamilyFallback, SaarthiFonts.fallback);
      for (final style in [t.filledButtonTheme.style, t.outlinedButtonTheme.style, t.textButtonTheme.style]) {
        final text = style!.textStyle!.resolve({})!;
        expect(text.fontFamily, SaarthiFonts.latin);
        expect(text.fontFamilyFallback, SaarthiFonts.fallback);
      }
    }
  });
}
