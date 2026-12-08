/// Bundled fonts (U3). Families are registered in pubspec.yaml; the Kotlin overlay loads the same
/// files from flutter_assets (overlay/SaarthiFonts.kt). Add a family here when a language is added.
class SaarthiFonts {
  static const latin = 'NotoSans';
  static const tamil = 'NotoSansTamil';
  static const devanagari = 'NotoSansDevanagari';

  /// Per-glyph fallback after [latin]: mixed text like "WhatsApp-ல் message" shapes each run
  /// with the right script font.
  static const fallback = [tamil, devanagari];

  /// Asset paths per family (Regular, Bold), used by tests and documentation.
  static const assets = {
    latin: ['assets/fonts/NotoSans-Regular.ttf', 'assets/fonts/NotoSans-Bold.ttf'],
    tamil: ['assets/fonts/NotoSansTamil-Regular.ttf', 'assets/fonts/NotoSansTamil-Bold.ttf'],
    devanagari: [
      'assets/fonts/NotoSansDevanagari-Regular.ttf',
      'assets/fonts/NotoSansDevanagari-Bold.ttf',
    ],
  };
}
