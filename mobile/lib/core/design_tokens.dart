import 'package:flutter/material.dart';

/// Design tokens — see docs/DESIGN_SYSTEM.md. Mirrors mobile/design_tokens.json and the Kotlin
/// overlay copy (overlay/SaarthiTokens.kt); test/design_tokens_test.dart keeps them in sync.
@immutable
class SaarthiPalette {
  const SaarthiPalette({
    required this.bg,
    required this.surface,
    required this.card,
    required this.ink,
    required this.inkMuted,
    required this.primary,
    required this.onPrimary,
    required this.accent,
    required this.accentInk,
    required this.success,
    required this.successBg,
    required this.danger,
    required this.outline,
    required this.divider,
  });

  final Color bg, surface, card, ink, inkMuted, primary, onPrimary;
  final Color accent, accentInk, success, successBg, danger, outline, divider;

  static const light = SaarthiPalette(
    bg: Color(0xFFFBF6F0),
    surface: Color(0xFFFFFFFF),
    card: Color(0xFFF5E8DA),
    ink: Color(0xFF2B1B10),
    inkMuted: Color(0xFF6B5444),
    primary: Color(0xFF7A3E12),
    onPrimary: Color(0xFFFFFFFF),
    accent: Color(0xFFF2A93B),
    accentInk: Color(0xFF8A4B0F),
    success: Color(0xFF1E6B34),
    successBg: Color(0xFFE6F4EA),
    danger: Color(0xFF9E2A1C),
    outline: Color(0xFF8C7262),
    divider: Color(0xFFE7D6C6),
  );

  static const dark = SaarthiPalette(
    bg: Color(0xFF1E1611),
    surface: Color(0xFF2A201A),
    card: Color(0xFF33271F),
    ink: Color(0xFFF7EDE4),
    inkMuted: Color(0xFFCDBBAE),
    primary: Color(0xFFF0B27A),
    onPrimary: Color(0xFF2B1B10),
    accent: Color(0xFFF6B651),
    accentInk: Color(0xFFF6B651),
    success: Color(0xFF7FD39A),
    successBg: Color(0xFF1F3A28),
    danger: Color(0xFFFF9C8C),
    outline: Color(0xFFA08878),
    divider: Color(0xFF3E3129),
  );

  static SaarthiPalette of(BuildContext context) =>
      Theme.of(context).brightness == Brightness.dark ? dark : light;

  Map<String, Color> asMap() => {
        'bg': bg,
        'surface': surface,
        'card': card,
        'ink': ink,
        'inkMuted': inkMuted,
        'primary': primary,
        'onPrimary': onPrimary,
        'accent': accent,
        'accentInk': accentInk,
        'success': success,
        'successBg': successBg,
        'danger': danger,
        'outline': outline,
        'divider': divider,
      };
}

/// Four sizes, two weights (400 / 700). Sizes are sp and always scale with the system font scale.
class SaarthiType {
  static const double display = 28;
  static const double title = 22;
  static const double body = 18;
  static const double label = 18;
  static const FontWeight regular = FontWeight.w400;
  static const FontWeight bold = FontWeight.w700;
}

class SaarthiSpace {
  static const double xs = 4, sm = 8, md = 12, lg = 16, xl = 24, xxl = 32, xxxl = 48;
}

class SaarthiRadius {
  static const double control = 16, card = 24, sheet = 28, chip = 999;
}

class SaarthiSize {
  static const double minTarget = 48;
  static const double primaryButton = 56;
}

class SaarthiMotion {
  static const fast = Duration(milliseconds: 150);
  static const base = Duration(milliseconds: 250);
  static const slow = Duration(milliseconds: 400);
  static const pulse = Duration(milliseconds: 1200);

  /// True when the user asked the system to remove or reduce animations.
  static bool reduced(BuildContext context) => MediaQuery.maybeDisableAnimationsOf(context) ?? false;
}

/// Soft shadow tinted with ink (never pure black).
List<BoxShadow> saarthiShadow(SaarthiPalette p) => [
      BoxShadow(color: p.ink.withValues(alpha: 0.08), blurRadius: 24, offset: const Offset(0, 8)),
    ];

/// Configurable overlay tokens (shared values with Kotlin `OverlayTokens`).
@immutable
class OverlayTokens {
  const OverlayTokens({
    this.scrimOpacity = 0.45,
    this.ringThicknessDp = 4,
    this.ringOutlineDp = 2,
    this.ringCornerRadiusDp = 12,
    this.spotlightPaddingDp = 8,
    this.ringGlowBlurDp = 12,
    this.calloutMaxWords = 12,
    this.idleOfferMs = 15000,
  });

  static const double scrimOpacityMax = 0.6;
  static const defaults = OverlayTokens();

  final double scrimOpacity;
  final double ringThicknessDp;
  final double ringOutlineDp;
  final double ringCornerRadiusDp;
  final double spotlightPaddingDp;
  final double ringGlowBlurDp;
  final int calloutMaxWords;
  final int idleOfferMs;

  double get effectiveScrimOpacity => scrimOpacity.clamp(0.0, scrimOpacityMax);
}
