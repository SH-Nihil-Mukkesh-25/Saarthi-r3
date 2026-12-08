import 'package:flutter/material.dart';

import 'design_tokens.dart';
import 'saarthi_fonts.dart';

/// Legacy colour names kept as aliases onto the light palette so older screens keep compiling.
/// New code uses `SaarthiPalette.of(context)` (light/dark aware). See docs/DESIGN_SYSTEM.md.
class SaarthiColors {
  static const creamBg = Color(0xFFFBF6F0); // = SaarthiPalette.light.bg
  static const cardWarm = Color(0xFFFFFFFF); // = surface
  static const peachSoft = Color(0xFFF5E8DA); // = card
  static const peachBorder = Color(0xFFE7D6C6); // = divider (decorative only)
  static const terracotta = Color(0xFF7A3E12); // = primary
  static const amberGlow = Color(0xFF8A4B0F); // = accentInk (white text on it ≥ 4.5:1)
  static const highlightGold = Color(0xFFF2A93B); // = accent (never text)
  static const inkDark = Color(0xFF2B1B10); // = ink
  static const inkMuted = Color(0xFF6B5444); // = inkMuted
}

class SaarthiTheme {
  static ThemeData get light => _build(SaarthiPalette.light, Brightness.light);
  static ThemeData get dark => _build(SaarthiPalette.dark, Brightness.dark);

  static ThemeData _build(SaarthiPalette p, Brightness b) {
    final scheme = ColorScheme(
      brightness: b,
      primary: p.primary,
      onPrimary: p.onPrimary,
      secondary: p.accentInk,
      onSecondary: b == Brightness.light ? Colors.white : p.onPrimary,
      tertiary: p.accent,
      onTertiary: p.ink,
      error: p.danger,
      onError: b == Brightness.light ? Colors.white : p.onPrimary,
      surface: p.bg,
      onSurface: p.ink,
      onSurfaceVariant: p.inkMuted,
      surfaceContainerLowest: p.surface,
      surfaceContainerLow: p.surface,
      surfaceContainer: p.card,
      surfaceContainerHigh: p.card,
      surfaceContainerHighest: p.card,
      outline: p.outline,
      outlineVariant: p.divider,
    );
    const minButton = Size(SaarthiSize.minTarget, SaarthiSize.primaryButton);
    final buttonShape = RoundedRectangleBorder(borderRadius: BorderRadius.circular(SaarthiRadius.control));
    // U18b: component styles replace (not merge with) the text theme, so each names the bundled
    // family; otherwise app-bar titles and button labels fell back to the phone's own fonts.
    const buttonText = TextStyle(
      fontFamily: SaarthiFonts.latin,
      fontFamilyFallback: SaarthiFonts.fallback,
      fontSize: SaarthiType.label,
      fontWeight: SaarthiType.bold,
    );
    final base = ThemeData(
      useMaterial3: true,
      brightness: b,
      fontFamily: SaarthiFonts.latin,
      fontFamilyFallback: SaarthiFonts.fallback,
      colorScheme: scheme,
      scaffoldBackgroundColor: p.bg,
      materialTapTargetSize: MaterialTapTargetSize.padded,
      appBarTheme: AppBarTheme(
        backgroundColor: p.bg,
        foregroundColor: p.ink,
        elevation: 0,
        scrolledUnderElevation: 0,
        titleTextStyle: TextStyle(
          fontFamily: SaarthiFonts.latin,
          fontFamilyFallback: SaarthiFonts.fallback,
          fontSize: SaarthiType.title,
          fontWeight: SaarthiType.bold,
          color: p.ink,
        ),
      ),
      cardTheme: CardThemeData(
        color: p.surface,
        elevation: 0,
        margin: EdgeInsets.zero,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(SaarthiRadius.card),
          side: BorderSide(color: p.divider),
        ),
      ),
      filledButtonTheme: FilledButtonThemeData(
        style: FilledButton.styleFrom(
          backgroundColor: p.primary,
          foregroundColor: p.onPrimary,
          minimumSize: minButton,
          shape: buttonShape,
          textStyle: buttonText,
        ),
      ),
      outlinedButtonTheme: OutlinedButtonThemeData(
        style: OutlinedButton.styleFrom(
          foregroundColor: p.primary,
          minimumSize: minButton,
          side: BorderSide(color: p.outline, width: 1.5),
          shape: buttonShape,
          textStyle: buttonText,
        ),
      ),
      textButtonTheme: TextButtonThemeData(
        style: TextButton.styleFrom(
          foregroundColor: p.primary,
          minimumSize: const Size(SaarthiSize.minTarget, SaarthiSize.minTarget),
          textStyle: buttonText,
        ),
      ),
      iconButtonTheme: IconButtonThemeData(
        style: IconButton.styleFrom(
          foregroundColor: p.ink,
          minimumSize: const Size(SaarthiSize.minTarget, SaarthiSize.minTarget),
        ),
      ),
      switchTheme: SwitchThemeData(
        trackOutlineColor: WidgetStatePropertyAll(p.outline),
      ),
      dividerTheme: DividerThemeData(color: p.divider),
      textTheme: TextTheme(
        headlineMedium: TextStyle(fontSize: SaarthiType.display, fontWeight: SaarthiType.bold, color: p.ink, height: 1.25),
        titleLarge: TextStyle(fontSize: SaarthiType.title, fontWeight: SaarthiType.bold, color: p.ink, height: 1.3),
        titleMedium: TextStyle(fontSize: SaarthiType.label, fontWeight: SaarthiType.bold, color: p.ink, height: 1.3),
        bodyLarge: TextStyle(fontSize: SaarthiType.body, color: p.ink, height: 1.45),
        bodyMedium: TextStyle(fontSize: SaarthiType.body, color: p.ink, height: 1.45),
        bodySmall: TextStyle(fontSize: SaarthiType.label, color: p.inkMuted, height: 1.3),
        labelLarge: TextStyle(fontSize: SaarthiType.label, fontWeight: SaarthiType.bold, color: p.ink),
      ),
    );
    return base.copyWith(
      textTheme: base.textTheme.apply(fontFamily: SaarthiFonts.latin, fontFamilyFallback: SaarthiFonts.fallback),
      primaryTextTheme:
          base.primaryTextTheme.apply(fontFamily: SaarthiFonts.latin, fontFamilyFallback: SaarthiFonts.fallback),
    );
  }
}
