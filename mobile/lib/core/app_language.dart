import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// Supported UI & voice languages — only ONE language is displayed at a time.
enum AppLanguage {
  en('en', 'English', Locale('en', 'IN')),
  ta('ta', 'தமிழ்', Locale('ta', 'IN')),
  hi('hi', 'हिन्दी', Locale('hi', 'IN'));

  const AppLanguage(this.code, this.nativeName, this.locale);

  final String code;
  final String nativeName;
  final Locale locale;

  static AppLanguage fromCode(String? code) {
    return AppLanguage.values.firstWhere(
      (l) => l.code == code,
      orElse: () => AppLanguage.en,
    );
  }
}

/// Global reactive language state across Onboarding, Home, Preferences, and History.
class AppLanguageController extends ValueNotifier<AppLanguage> {
  AppLanguageController() : super(AppLanguage.en);

  static const _prefKey = 'saarthi_language';

  Future<void> loadSaved() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      value = AppLanguage.fromCode(prefs.getString(_prefKey));
    } catch (_) {
      // Ignore storage errors in widget tests
    }
  }

  Future<void> setLanguage(AppLanguage lang) async {
    if (value == lang) return;
    value = lang;
    try {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setString(_prefKey, lang.code);
    } catch (_) {
      // Ignore storage errors in widget tests
    }
  }
}

final AppLanguageController appLanguage = AppLanguageController();

/// Pick the single active string for the currently selected language.
String pickLang(
  AppLanguage lang, {
  required String en,
  required String ta,
  required String hi,
}) {
  return switch (lang) {
    AppLanguage.en => en,
    AppLanguage.ta => ta,
    AppLanguage.hi => hi,
  };
}

/// Reusable language selection (UI makeover): one large row per language with a script glyph,
/// the native name, the English name in brackets and a check when selected.
class LanguageSelectorSection extends StatelessWidget {
  const LanguageSelectorSection({
    super.key,
    required this.selected,
    required this.onChanged,
    this.showTitle = true,
  });

  final AppLanguage selected;
  final ValueChanged<AppLanguage> onChanged;
  final bool showTitle;

  static const _glyph = {AppLanguage.en: 'Aa', AppLanguage.ta: 'அ', AppLanguage.hi: 'अ'};
  static const _english = {AppLanguage.en: null, AppLanguage.ta: '(Tamil)', AppLanguage.hi: '(Hindi)'};

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      mainAxisSize: MainAxisSize.min,
      children: [
        if (showTitle) ...[
          Text(
            pickLang(selected, en: 'Language', ta: 'மொழி', hi: 'भाषा'),
            style: Theme.of(context).textTheme.titleMedium,
          ),
          const SizedBox(height: 12),
        ],
        for (final lang in AppLanguage.values)
          Padding(
            padding: const EdgeInsets.only(bottom: 12),
            child: _LanguageRow(
              glyph: _glyph[lang]!,
              name: lang.nativeName,
              english: _english[lang],
              selected: lang == selected,
              onTap: () => onChanged(lang),
              primary: scheme.primary,
              onPrimary: scheme.onPrimary,
              ink: scheme.onSurface,
              tint: scheme.surfaceContainer,
            ),
          ),
      ],
    );
  }
}

class _LanguageRow extends StatelessWidget {
  const _LanguageRow({
    required this.glyph,
    required this.name,
    required this.english,
    required this.selected,
    required this.onTap,
    required this.primary,
    required this.onPrimary,
    required this.ink,
    required this.tint,
  });

  final String glyph, name;
  final String? english;
  final bool selected;
  final VoidCallback onTap;
  final Color primary, onPrimary, ink, tint;

  @override
  Widget build(BuildContext context) {
    final fg = selected ? onPrimary : ink;
    final accent = selected ? onPrimary : primary;
    return Semantics(
      selected: selected,
      button: true,
      inMutuallyExclusiveGroup: true,
      child: Material(
        color: selected ? primary : tint,
        shape: const StadiumBorder(),
        child: InkWell(
          customBorder: const StadiumBorder(),
          onTap: onTap,
          child: ConstrainedBox(
            constraints: const BoxConstraints(minHeight: 72),
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 10),
              child: Row(
                children: [
                  SizedBox(
                    width: 56,
                    child: ExcludeSemantics(
                      child: Text(glyph,
                          style: TextStyle(fontSize: 32, fontWeight: FontWeight.w700, color: accent, height: 1.1)),
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(name, style: TextStyle(fontSize: 22, fontWeight: FontWeight.w700, color: fg)),
                        if (english != null) Text(english!, style: TextStyle(fontSize: 17, color: fg)),
                      ],
                    ),
                  ),
                  Container(
                    width: 34,
                    height: 34,
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      color: selected ? onPrimary : Colors.transparent,
                      border: Border.all(color: selected ? onPrimary : primary, width: 2.5),
                    ),
                    child: selected ? Icon(Icons.check_rounded, color: primary, size: 24) : null,
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
