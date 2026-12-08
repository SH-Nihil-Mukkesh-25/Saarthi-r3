import 'dart:convert';
import 'dart:io';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:saarthi/core/app_theme.dart';
import 'package:saarthi/core/design_tokens.dart';

double _lum(Color c) {
  double f(double v) => v <= 0.03928 ? v / 12.92 : math.pow((v + 0.055) / 1.055, 2.4).toDouble();
  return 0.2126 * f(c.r) + 0.7152 * f(c.g) + 0.0722 * f(c.b);
}

double contrast(Color a, Color b) {
  final la = _lum(a), lb = _lum(b);
  return (math.max(la, lb) + 0.05) / (math.min(la, lb) + 0.05);
}

String _hex(Color c) => c.toARGB32().toRadixString(16).padLeft(8, '0').substring(2).toUpperCase();

void main() {
  final spec = jsonDecode(File('design_tokens.json').readAsStringSync()) as Map<String, dynamic>;

  for (final mode in ['light', 'dark']) {
    final palette = mode == 'light' ? SaarthiPalette.light : SaarthiPalette.dark;

    test('$mode palette matches design_tokens.json', () {
      final expected = spec[mode] as Map<String, dynamic>;
      expect(palette.asMap().map((k, v) => MapEntry(k, _hex(v))), expected);
    });

    test('$mode palette meets the contrast contract', () {
      final colors = palette.asMap();
      for (final pair in spec['contrast'] as List) {
        final ratio = contrast(colors[pair[0]]!, colors[pair[1]]!);
        expect(ratio, greaterThanOrEqualTo((pair[2] as num).toDouble()),
            reason: '$mode ${pair[0]} on ${pair[1]} = ${ratio.toStringAsFixed(2)}');
      }
    });
  }

  test('type, size and overlay tokens match spec', () {
    expect(SaarthiType.display, spec['type']['display']);
    expect(SaarthiType.title, spec['type']['title']);
    expect(SaarthiType.body, spec['type']['body']);
    expect(SaarthiType.label, spec['type']['label']);
    expect(SaarthiType.body, greaterThanOrEqualTo(18));
    expect(SaarthiSize.minTarget, spec['size']['minTarget']);
    expect(SaarthiSize.primaryButton, spec['size']['primaryButton']);
    expect(SaarthiRadius.control, spec['radius']['control']);
    expect(SaarthiRadius.card, spec['radius']['card']);
    expect(OverlayTokens.defaults.scrimOpacity, spec['overlay']['scrimOpacity']);
    expect(OverlayTokens.defaults.idleOfferMs, spec['overlay']['idleOfferMs']);
    expect(OverlayTokens.defaults.calloutMaxWords, spec['overlay']['calloutMaxWords']);
  });

  test('overlay scrim opacity is clamped to the safe maximum', () {
    expect(const OverlayTokens(scrimOpacity: 0.95).effectiveScrimOpacity, 0.6);
    expect(const OverlayTokens(scrimOpacity: -1).effectiveScrimOpacity, 0.0);
  });

  test('themes exist for light and dark and use the palette', () {
    expect(SaarthiTheme.light.brightness, Brightness.light);
    expect(SaarthiTheme.dark.brightness, Brightness.dark);
    expect(SaarthiTheme.light.scaffoldBackgroundColor, SaarthiPalette.light.bg);
    expect(SaarthiTheme.dark.scaffoldBackgroundColor, SaarthiPalette.dark.bg);
    expect(SaarthiTheme.light.colorScheme.primary, SaarthiPalette.light.primary);
  });

  testWidgets('primary button is at least 56dp and honours text scale', (tester) async {
    await tester.pumpWidget(MaterialApp(
      theme: SaarthiTheme.light,
      home: MediaQuery(
        data: const MediaQueryData(textScaler: TextScaler.linear(2.0)),
        child: Scaffold(body: Center(child: FilledButton(onPressed: () {}, child: const Text('Go')))),
      ),
    ));
    final size = tester.getSize(find.byType(FilledButton));
    expect(size.height, greaterThanOrEqualTo(56));
    final text = tester.widget<RichText>(find.descendant(of: find.byType(FilledButton), matching: find.byType(RichText)));
    expect(text.textScaler, const TextScaler.linear(2.0));
  });
}
