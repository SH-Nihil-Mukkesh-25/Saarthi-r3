import 'package:flutter/foundation.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'app_language.dart';
import 'saarthi_bridge.dart';

/// Visual intelligence Phase 3: Cloud Vision consent. Separate from Smart sight (on-device only).
/// OFF by default. Granting needs an explicit "I agree" on [CloudVisionDisclosure] text of a known version.
@immutable
class CloudVisionConsentState {
  const CloudVisionConsentState({this.granted = false, this.disclosureVersion});

  final bool granted;
  final String? disclosureVersion;
}

/// Sends the choice to the server; returns the server master switch (null when unreachable).
typedef CloudVisionConsentSender = Future<bool?> Function(bool granted, String disclosureVersion);

class CloudVisionConsentStore {
  static const _granted = 'cloud_vision_consent';
  static const _version = 'cloud_vision_disclosure_version';
  static const _serverEnabled = 'cloud_vision_server_enabled';

  static final ValueNotifier<CloudVisionConsentState> current = ValueNotifier(const CloudVisionConsentState());

  static Future<CloudVisionConsentState> load() async {
    var s = const CloudVisionConsentState();
    try {
      final p = await SharedPreferences.getInstance();
      final granted = p.getBool(_granted) ?? false;
      final version = p.getString(_version);
      s = CloudVisionConsentState(granted: granted && version != null, disclosureVersion: granted ? version : null);
    } catch (_) {}
    current.value = s;
    return s;
  }

  /// Saves on the phone, tells native code, and tells the server (if [send] is given).
  /// Revoking takes effect on the phone first, even if the server cannot be reached.
  static Future<void> set({required bool granted, CloudVisionConsentSender? send}) async {
    final version = granted ? CloudVisionDisclosure.version : null;
    current.value = CloudVisionConsentState(granted: granted, disclosureVersion: version);
    bool serverEnabled = false;
    try {
      final p = await SharedPreferences.getInstance();
      await p.setBool(_granted, granted);
      if (version == null) {
        await p.remove(_version);
      } else {
        await p.setString(_version, version);
      }
      serverEnabled = p.getBool(_serverEnabled) ?? false;
    } catch (_) {}
    // Phone side first: a revoke must stop uploads even when offline.
    await SaarthiBridge.applyCloudVisionConsent(granted: granted, disclosureVersion: version, serverEnabled: serverEnabled);
    if (send == null) return;
    final reported = await send(granted, CloudVisionDisclosure.version);
    if (reported == null) return;
    try {
      final p = await SharedPreferences.getInstance();
      await p.setBool(_serverEnabled, reported);
    } catch (_) {}
    await SaarthiBridge.applyCloudVisionConsent(granted: granted, disclosureVersion: version, serverEnabled: reported);
  }
}

/// The exact text the user agrees to. Changing the text must change [version].
class CloudVisionDisclosure {
  static const version = '2026-12-09';

  static String title(AppLanguage lang) => pickLang(
        lang,
        en: 'Allow Cloud Vision?',
        ta: 'கிளவுட் பார்வையை அனுமதிக்கவா?',
        hi: 'क्लाउड विज़न की अनुमति दें?',
      );

  static String body(AppLanguage lang) => pickLang(
        lang,
        en: 'What it does: when Saarthi cannot find the next button on your phone by itself, it can send part of your screen to an online AI to help pick the right button. You still tap everything yourself.\n\n'
            'What leaves your phone: a small, blurred picture of part of the screen, with numbered boxes, and button names Saarthi already read. Saarthi blurs all the words it finds on the phone before sending.\n\n'
            'Who processes it: Saarthi\'s server, which asks Groq (model Qwen 3.8 27B). Saarthi does not store the picture.\n\n'
            'Limits: blurring is automatic and can miss things. Protected screens (many bank, payment and password screens) are never captured. If Saarthi cannot blur a screen safely, nothing is sent. Do not use it on screens with private information.\n\n'
            'This is separate from Smart sight, which stays on your phone. You can turn Cloud Vision off here at any time.',
        ta: 'இது என்ன செய்கிறது: அடுத்த பொத்தானை சாரதியால் தானே கண்டுபிடிக்க முடியாதபோது, சரியான பொத்தானைத் தேர்ந்தெடுக்க உங்கள் திரையின் ஒரு பகுதியை ஆன்லைன் AI-க்கு அனுப்பலாம். எல்லாவற்றையும் நீங்களே தட்டுவீர்கள்.\n\n'
            'உங்கள் ஃபோனிலிருந்து என்ன போகும்: திரையின் ஒரு பகுதியின் சிறிய, மங்கலான படம், எண்ணிட்ட பெட்டிகளுடன், மற்றும் சாரதி ஏற்கனவே படித்த பொத்தான் பெயர்கள். அனுப்பும் முன் ஃபோனில் கண்டுபிடித்த எல்லா எழுத்துகளையும் சாரதி மங்கலாக்கும்.\n\n'
            'யார் கையாள்கிறார்கள்: சாரதியின் சர்வர், அது Groq-இடம் (மாடல் Qwen 3.8 27B) கேட்கும். சாரதி படத்தைச் சேமிக்காது.\n\n'
            'வரம்புகள்: மங்கலாக்குதல் தானியங்கியானது, சிலவற்றைத் தவறவிடலாம். பாதுகாக்கப்பட்ட திரைகள் (பல வங்கி, பணம் செலுத்தும், கடவுச்சொல் திரைகள்) ஒருபோதும் படம் எடுக்கப்படாது. ஒரு திரையைப் பாதுகாப்பாக மங்கலாக்க முடியாவிட்டால், எதுவும் அனுப்பப்படாது. தனிப்பட்ட தகவல் உள்ள திரைகளில் பயன்படுத்த வேண்டாம்.\n\n'
            'இது ஸ்மார்ட் பார்வையிலிருந்து தனி; ஸ்மார்ட் பார்வை உங்கள் ஃபோனிலேயே இருக்கும். எப்போது வேண்டுமானாலும் இங்கே கிளவுட் பார்வையை அணைக்கலாம்.',
        hi: 'यह क्या करता है: जब सारथी खुद अगला बटन नहीं ढूँढ पाता, तो सही बटन चुनने में मदद के लिए वह आपकी स्क्रीन का एक हिस्सा ऑनलाइन AI को भेज सकता है। टैप आप खुद ही करेंगे।\n\n'
            'आपके फ़ोन से क्या जाता है: स्क्रीन के एक हिस्से की छोटी, धुंधली तस्वीर, नंबर वाले बॉक्स के साथ, और वे बटन नाम जो सारथी पहले ही पढ़ चुका है। भेजने से पहले सारथी फ़ोन पर मिले सभी शब्दों को धुंधला कर देता है।\n\n'
            'इसे कौन प्रोसेस करता है: सारथी का सर्वर, जो Groq (मॉडल Qwen 3.8 27B) से पूछता है। सारथी तस्वीर सेव नहीं करता।\n\n'
            'सीमाएँ: धुंधला करना अपने-आप होता है और कुछ छूट सकता है। सुरक्षित स्क्रीन (कई बैंक, भुगतान और पासवर्ड स्क्रीन) कभी कैप्चर नहीं होतीं। अगर सारथी किसी स्क्रीन को सुरक्षित रूप से धुंधला नहीं कर पाता, तो कुछ नहीं भेजा जाता। निजी जानकारी वाली स्क्रीन पर इसका उपयोग न करें।\n\n'
            'यह स्मार्ट दृष्टि से अलग है, जो आपके फ़ोन पर ही रहती है। आप क्लाउड विज़न को यहाँ कभी भी बंद कर सकते हैं।',
      );

  static String agree(AppLanguage lang) => pickLang(lang, en: 'I agree, turn on', ta: 'ஒப்புக்கொள்கிறேன், இயக்கு', hi: 'मैं सहमत हूँ, चालू करें');

  static String notNow(AppLanguage lang) => pickLang(lang, en: 'Not now', ta: 'இப்போது வேண்டாம்', hi: 'अभी नहीं');
}
