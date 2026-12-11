import 'package:flutter/material.dart';

import '../core/app_language.dart';
import 'companion_bridge.dart';

/// Scam Shield consents (S7): "Warn me about scam messages" and "Tell my family about warnings",
/// plus emergency sharing (Phase 6): tell the family when the senior asks for emergency help.
/// Both start OFF. Turning one on shows the vetted disclosure line first and saves only on yes.
/// Turning one off is immediate; the phone then deletes what that feature kept.
/// TA/HI labels here NEED NATIVE REVIEW.
class ScamShieldSettingsTiles extends StatefulWidget {
  const ScamShieldSettingsTiles({super.key, required this.lang});

  final AppLanguage lang;

  @override
  State<ScamShieldSettingsTiles> createState() => _ScamShieldSettingsTilesState();
}

class _ScamShieldSettingsTilesState extends State<ScamShieldSettingsTiles> {
  Map<String, bool> _consents = const {};

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final all = await CompanionBridge.getConsents();
    if (mounted) setState(() => _consents = all);
  }

  Future<void> _toggle(String key, bool on) async {
    if (on && !await confirmConsentDisclosure(context, widget.lang, key)) return;
    await CompanionBridge.setConsent(key, on);
    await _load();
  }

  @override
  Widget build(BuildContext context) {
    final lang = widget.lang;
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        SwitchListTile(
          key: const Key('consent_scam_read_messages'),
          secondary: const Icon(Icons.shield_outlined),
          title: Text(pickLang(lang,
              en: 'Warn me about scam messages',
              ta: 'மோசடி செய்திகள் பற்றி எச்சரி',
              hi: 'धोखाधड़ी वाले संदेशों की चेतावनी दें')),
          subtitle: Text(pickLang(lang,
              en: 'Checks new WhatsApp and SMS messages on this phone.',
              ta: 'இந்த போனில் வரும் புதிய WhatsApp, SMS செய்திகளை சரிபார்க்கும்.',
              hi: 'इस फ़ोन पर आए नए WhatsApp और SMS संदेश जाँचता है।')),
          value: _consents['scam_read_messages'] ?? false,
          onChanged: (v) => _toggle('scam_read_messages', v),
        ),
        SwitchListTile(
          key: const Key('consent_share_with_family'),
          secondary: const Icon(Icons.family_restroom_outlined),
          title: Text(pickLang(lang,
              en: 'Tell my family about warnings',
              ta: 'எச்சரிக்கைகளை என் குடும்பத்தினருக்கு சொல்',
              hi: 'चेतावनियों के बारे में मेरे परिवार को बताएं')),
          subtitle: Text(pickLang(lang,
              en: 'They see short alerts only, never your messages.',
              ta: 'அவர்கள் சிறு அறிவிப்புகளை மட்டுமே பார்ப்பார்கள், உங்கள் செய்திகளை அல்ல.',
              hi: 'उन्हें सिर्फ़ छोटी सूचनाएँ दिखती हैं, आपके संदेश नहीं।')),
          value: _consents['share_with_family'] ?? false,
          onChanged: (v) => _toggle('share_with_family', v),
        ),
        SwitchListTile(
          key: const Key('consent_emergency_sharing'),
          secondary: const Icon(Icons.emergency_outlined),
          title: Text(pickLang(lang,
              en: 'Tell my family if I ask for emergency help',
              ta: 'அவசர உதவி கேட்டால் என் குடும்பத்தினருக்கு சொல்',
              hi: 'आपात मदद माँगूँ तो मेरे परिवार को बताएं')),
          subtitle: Text(pickLang(lang,
              en: 'Only that you asked for help. Never what you said.',
              ta: 'நீங்கள் உதவி கேட்டீர்கள் என்பது மட்டும். நீங்கள் சொன்னது அல்ல.',
              hi: 'सिर्फ़ यह कि आपने मदद माँगी। आपने क्या कहा, वह नहीं।')),
          value: _consents['emergency_sharing'] ?? false,
          onChanged: (v) => _toggle('emergency_sharing', v),
        ),
        // Maga port M1 (Tier B). TA/HI NEED NATIVE REVIEW.
        SwitchListTile(
          key: const Key('consent_memory_family_share'),
          secondary: const Icon(Icons.psychology_outlined),
          title: Text(pickLang(lang,
              en: 'Show my family what Saarthi remembers',
              ta: 'சாரதி நினைவில் வைத்திருப்பதை என் குடும்பத்தினருக்கு காட்டு',
              hi: 'सारथी जो याद रखता है, वह मेरे परिवार को दिखाएं')),
          subtitle: Text(pickLang(lang,
              en: 'Names, medicines and places you saved. Never what you said.',
              ta: 'நீங்கள் சேமித்த பெயர்கள், மருந்துகள், இடங்கள். நீங்கள் சொன்னது அல்ல.',
              hi: 'आपके सहेजे नाम, दवाइयाँ और जगहें। आपने क्या कहा, वह नहीं।')),
          value: _consents['memory_family_share'] ?? false,
          onChanged: (v) => _toggle('memory_family_share', v),
        ),
      ],
    );
  }
}

/// Shows the vetted disclosure for consent [key]; true only after an explicit yes.
Future<bool> confirmConsentDisclosure(BuildContext context, AppLanguage lang, String key) async {
  final text = await CompanionBridge.getDisclosure(key, lang.code);
  if (text == null || !context.mounted) return false;
  final yes = await showDialog<bool>(context: context, builder: (_) => _DisclosureDialog(lang: lang, text: text));
  return yes == true;
}

class _DisclosureDialog extends StatelessWidget {
  const _DisclosureDialog({required this.lang, required this.text});

  final AppLanguage lang;
  final String text;

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      content: SingleChildScrollView(child: Text(text)),
      actions: [
        TextButton(
          key: const Key('consent_not_now'),
          onPressed: () => Navigator.of(context).pop(false),
          child: Text(pickLang(lang, en: 'Not now', ta: 'இப்போது வேண்டாம்', hi: 'अभी नहीं')),
        ),
        FilledButton(
          key: const Key('consent_allow'),
          onPressed: () => Navigator.of(context).pop(true),
          child: Text(pickLang(lang, en: 'Yes, turn on', ta: 'ஆம், இயக்கு', hi: 'हाँ, चालू करें')),
        ),
      ],
    );
  }
}
