import 'package:flutter/material.dart';

import '../../core/app_language.dart';
import '../../core/design_tokens.dart';

/// Language picker: a grid of native-script names (not tabs). Opened from the Home language chip
/// and from Settings. Selecting a language applies it immediately and closes the sheet.
Future<void> showLanguagePicker(BuildContext context) {
  return showModalBottomSheet<void>(
    context: context,
    isScrollControlled: true,
    showDragHandle: true,
    useSafeArea: true,
    builder: (ctx) => const LanguagePickerSheet(),
  );
}

class LanguagePickerSheet extends StatelessWidget {
  const LanguagePickerSheet({super.key});

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    final lang = appLanguage.value;
    return Padding(
      padding: const EdgeInsets.fromLTRB(SaarthiSpace.lg, 0, SaarthiSpace.lg, SaarthiSpace.xl),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            pickLang(lang, en: 'Choose a language', ta: 'மொழியைத் தேர்ந்தெடுக்கவும்', hi: 'भाषा चुनें'),
            style: Theme.of(context).textTheme.titleLarge,
          ),
          const SizedBox(height: SaarthiSpace.xs),
          Text(
            pickLang(lang,
                en: 'Pick the language you are comfortable with.',
                ta: 'உங்களுக்கு வசதியான மொழியைத் தேர்ந்தெடுங்கள்.',
                hi: 'जिस भाषा में आप सहज हैं, उसे चुनें।'),
            style: TextStyle(fontSize: SaarthiType.body, color: p.inkMuted),
          ),
          const SizedBox(height: SaarthiSpace.lg),
          Flexible(
            child: GridView.extent(
              key: const Key('language_picker_grid'),
              shrinkWrap: true,
              maxCrossAxisExtent: 220,
              mainAxisSpacing: SaarthiSpace.md,
              crossAxisSpacing: SaarthiSpace.md,
              childAspectRatio: 1.6,
              children: [for (final l in AppLanguage.values) LanguageTile(language: l, selected: l == lang)],
            ),
          ),
        ],
      ),
    );
  }
}

class LanguageTile extends StatelessWidget {
  const LanguageTile({super.key, required this.language, required this.selected});

  final AppLanguage language;
  final bool selected;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    return Semantics(
      selected: selected,
      button: true,
      child: Material(
        color: selected ? p.card : p.surface,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(SaarthiRadius.control),
          side: BorderSide(color: selected ? p.primary : p.outline, width: selected ? 2 : 1),
        ),
        child: InkWell(
          key: Key('language_tile_${language.code}'),
          borderRadius: BorderRadius.circular(SaarthiRadius.control),
          onTap: () {
            appLanguage.setLanguage(language);
            Navigator.of(context).maybePop();
          },
          child: Padding(
            padding: const EdgeInsets.all(SaarthiSpace.md),
            child: Row(
              children: [
                Expanded(
                  child: Text(
                    language.nativeName,
                    style: TextStyle(fontSize: SaarthiType.title, fontWeight: SaarthiType.bold, color: p.ink),
                  ),
                ),
                if (selected) Icon(Icons.check_circle_rounded, color: p.success, semanticLabel: 'selected'),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
