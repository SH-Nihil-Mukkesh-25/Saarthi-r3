import 'package:flutter/material.dart';

import '../../core/app_language.dart';
import '../../core/design_tokens.dart';
import '../../core/language_status.dart';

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
    return SingleChildScrollView(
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
          // Wrap (not a fixed-aspect grid) so tiles grow with large text instead of overflowing.
          LayoutBuilder(builder: (context, c) {
            const gap = SaarthiSpace.md;
            final cols = (c.maxWidth / 220).ceil().clamp(1, 4);
            final w = (c.maxWidth - gap * (cols - 1)) / cols;
            return Wrap(
              key: const Key('language_picker_grid'),
              spacing: gap,
              runSpacing: gap,
              children: [
                for (final l in AppLanguage.values)
                  SizedBox(width: w, child: LanguageTile(language: l, selected: l == lang)),
              ],
            );
          }),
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
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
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
                const SizedBox(height: SaarthiSpace.xs),
                _StatusLabel(language: language),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// Evidence-based status (U7): icon + text, never colour alone.
class _StatusLabel extends StatelessWidget {
  const _StatusLabel({required this.language});

  final AppLanguage language;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    final status = statusOf(language);
    final color = switch (status) {
      LanguageStatus.verified => p.success,
      LanguageStatus.beta => p.accentInk,
      LanguageStatus.experimental => p.inkMuted,
    };
    return Row(
      key: Key('language_status_${language.code}'),
      mainAxisSize: MainAxisSize.min,
      children: [
        Icon(languageStatusIcon(status), size: 20, color: color),
        const SizedBox(width: SaarthiSpace.xs),
        Flexible(
          child: Text(
            languageStatusLabel(status, appLanguage.value),
            style: TextStyle(fontSize: SaarthiType.body, color: color, fontWeight: SaarthiType.bold),
          ),
        ),
      ],
    );
  }
}
