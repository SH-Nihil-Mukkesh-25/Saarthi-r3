import 'package:flutter/material.dart';
import '../../core/app_language.dart';
import '../../core/design_tokens.dart';
import '../../core/saarthi_bridge.dart';

/// Phase 13: Plain-language, large-text, read-aloud consent screen (EN / TA / HI).
class ConsentScreen extends StatefulWidget {
  const ConsentScreen({
    super.key,
    required this.onAccepted,
    this.initialTraceConsent = false,
    this.initialVisualFallback = false,
  });

  final void Function({
    required bool consentTrace,
    required bool visualFallback,
  }) onAccepted;
  final bool initialTraceConsent;
  final bool initialVisualFallback;

  @override
  State<ConsentScreen> createState() => _ConsentScreenState();
}

class _ConsentScreenState extends State<ConsentScreen> {
  late bool _consentTrace = widget.initialTraceConsent;
  late bool _visualFallback = widget.initialVisualFallback;

  String _title(AppLanguage lang) => pickLang(
        lang,
        en: 'Your Privacy & Safety',
        ta: 'உங்கள் தனியுரிமை & பாதுகாப்பு',
        hi: 'आपकी गोपनीयता और सुरक्षा',
      );

  String _summaryBody(AppLanguage lang) => pickLang(
        lang,
        en: 'Saarthi reads screen button names to draw a golden box and guide you. '
            'Phone numbers, OTPs, bank details, and passwords are hidden on your phone before anything goes to our cloud.',
        ta: 'திரையில் உள்ள பொத்தான்களைப் படித்து தங்கப் பெட்டி காட்ட சாரதி உதவுகிறது. '
            'போன் எண், OTP, வங்கி விவரங்கள், கடவுச்சொல் ஆகியவை உங்கள் போனிலேயே மறைக்கப்படும்.',
        hi: 'सारथी आपको सुनहरा बॉक्स दिखाकर सिखाने के लिए स्क्रीन के बटन पढ़ता है। '
            'फ़ोन नंबर, OTP, बैंक और पासवर्ड आपके फ़ोन पर ही छुपा दिए जाते हैं।',
      );

  String _traceLabel(AppLanguage lang) => pickLang(
        lang,
        en: 'Help improve guides (optional, off by default)',
        ta: 'வழிகாட்டியை மேம்படுத்த உதவு (விருப்பம், இயல்பாக அணைவு)',
        hi: 'गाइड बेहतर बनाने में मदद करें (वैकल्पिक, डिफ़ॉल्ट बंद)',
      );

  String _visionLabel(AppLanguage lang) => pickLang(
        lang,
        en: 'Smart sight: let Saarthi look at your screen on this phone for hard apps (optional, off by default)',
        ta: 'ஸ்மார்ட் பார்வை: கடினமான ஆப்களுக்கு சாரதி இந்த ஃபோனிலேயே திரையைப் பார்க்கட்டும் (விருப்பம், இயல்பாக அணைவு)',
        hi: 'स्मार्ट दृष्टि: कठिन ऐप्स के लिए सारथी को इसी फ़ोन पर स्क्रीन देखने दें (वैकल्पिक, डिफ़ॉल्ट बंद)',
      );

  String _readAloudLabel(AppLanguage lang) => pickLang(
        lang,
        en: 'Read Aloud',
        ta: 'உரக்கப் படி',
        hi: 'ज़ोर से पढ़ें',
      );

  String _agreeLabel(AppLanguage lang) => pickLang(
        lang,
        en: 'I Understand & Agree',
        ta: 'புரிந்தது, சம்மதிக்கிறேன்',
        hi: 'मैं समझ गया और सहमत हूँ',
      );

  void _speakConsent(AppLanguage lang) {
    final full = '${_title(lang)}. ${_summaryBody(lang)}';
    SaarthiBridge.speak(full, lang.code);
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<AppLanguage>(
      valueListenable: appLanguage,
      builder: (context, lang, _) {
        // U19: theme colours (the fixed cream background made dark-mode text unreadable).
        final p = SaarthiPalette.of(context);
        return Scaffold(
          appBar: AppBar(title: Text(_title(lang))),
          body: SafeArea(
            child: ListView(
              padding: const EdgeInsets.all(20),
              children: [
                Text(
                  _summaryBody(lang),
                  style: TextStyle(
                    fontSize: SaarthiType.body,
                    height: 1.45,
                    color: p.ink,
                  ),
                ),
                const SizedBox(height: 16),
                OutlinedButton.icon(
                  key: const Key('consent_read_aloud_btn'),
                  onPressed: () => _speakConsent(lang),
                  icon: const Icon(Icons.volume_up_rounded),
                  label: Text(
                    _readAloudLabel(lang),
                    style: const TextStyle(fontSize: SaarthiType.label),
                  ),
                ),
                const SizedBox(height: 20),
                SwitchListTile(
                  key: const Key('consent_trace_switch'),
                  value: _consentTrace,
                  onChanged: (v) => setState(() => _consentTrace = v),
                  title: Text(_traceLabel(lang), style: TextStyle(fontSize: SaarthiType.body, color: p.ink)),
                ),
                SwitchListTile(
                  key: const Key('consent_vision_switch'),
                  value: _visualFallback,
                  onChanged: (v) => setState(() => _visualFallback = v),
                  title: Text(_visionLabel(lang), style: TextStyle(fontSize: SaarthiType.body, color: p.ink)),
                ),
                const SizedBox(height: 24),
                SizedBox(
                  height: 56,
                  child: FilledButton(
                    key: const Key('consent_agree_btn'),
                    onPressed: () => widget.onAccepted(
                      consentTrace: _consentTrace,
                      visualFallback: _visualFallback,
                    ),
                    child: Text(
                      _agreeLabel(lang),
                      style: const TextStyle(fontSize: SaarthiType.label, fontWeight: SaarthiType.bold),
                    ),
                  ),
                ),
              ],
            ),
          ),
        );
      },
    );
  }
}
