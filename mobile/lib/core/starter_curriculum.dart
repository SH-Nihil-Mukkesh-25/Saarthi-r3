import 'package:shared_preferences/shared_preferences.dart';

import 'app_language.dart';

enum CurriculumTier { everydayBasics, familyMedia, stayingSafe }

class CurriculumTask {
  const CurriculumTask({
    required this.id,
    required this.tier,
    required this.appLabel,
    required this.titleEn,
    required this.titleTa,
    required this.titleHi,
    required this.promptEn,
    required this.promptTa,
    required this.promptHi,
    required this.safePractice,
  });

  final String id;
  final CurriculumTier tier;
  final String appLabel;
  final String titleEn;
  final String titleTa;
  final String titleHi;
  final String promptEn;
  final String promptTa;
  final String promptHi;
  final bool safePractice;

  String titleFor(AppLanguage lang) =>
      pickLang(lang, en: titleEn, ta: titleTa, hi: titleHi);

  String promptFor(AppLanguage lang) =>
      pickLang(lang, en: promptEn, ta: promptTa, hi: promptHi);
}

class StarterCurriculum {
  static String tierTitle(CurriculumTier tier, AppLanguage lang) => switch (tier) {
        CurriculumTier.everydayBasics => pickLang(
            lang,
            en: 'Everyday Basics',
            ta: 'அன்றாட அடிப்படைகள்',
            hi: 'रोज़मर्रा की बुनियादी बातें',
          ),
        CurriculumTier.familyMedia => pickLang(
            lang,
            en: 'Family, Calls & Media',
            ta: 'குடும்பம், அழைப்புகள் & வீடியோ',
            hi: 'परिवार, कॉल और मीडिया',
          ),
        CurriculumTier.stayingSafe => pickLang(
            lang,
            en: 'Staying Safe',
            ta: 'பாதுகாப்பாக இருத்தல்',
            hi: 'सुरक्षित रहना',
          ),
      };

  static const List<CurriculumTask> items = [
    CurriculumTask(
      id: 'sys.font_size',
      tier: CurriculumTier.everydayBasics,
      appLabel: 'Settings',
      titleEn: 'Bigger phone text',
      titleTa: 'எழுத்துக்களைப் பெரிதாக்கு',
      titleHi: 'फ़ोन का टेक्स्ट बड़ा करें',
      promptEn: 'Make my phone text bigger',
      promptTa: 'என் ஃபோன் எழுத்தை பெரிதாக்கவும்',
      promptHi: 'मेरे फ़ोन का टेक्स्ट बड़ा करें',
      safePractice: true,
    ),
    CurriculumTask(
      id: 'sys.brightness',
      tier: CurriculumTier.everydayBasics,
      appLabel: 'Settings',
      titleEn: 'Brighter screen',
      titleTa: 'திரை வெளிச்சத்தைக் கூட்டு',
      titleHi: 'स्क्रीन की चमक बढ़ाएँ',
      promptEn: 'Make screen brighter',
      promptTa: 'திரை வெளிச்சம் கூட்டவும்',
      promptHi: 'स्क्रीन की चमक बढ़ाएँ',
      safePractice: true,
    ),
    CurriculumTask(
      id: 'sys.torch',
      tier: CurriculumTier.everydayBasics,
      appLabel: 'Quick Settings',
      titleEn: 'Turn on flashlight',
      titleTa: 'டார்ச் லைட் போடு',
      titleHi: 'टॉर्च लाइट चालू करें',
      promptEn: 'Turn on phone flashlight',
      promptTa: 'டார்ச் லைட் இயக்கவும்',
      promptHi: 'फ़ोन की टॉर्च चालू करें',
      safePractice: true,
    ),
    CurriculumTask(
      id: 'sys.wifi_connect',
      tier: CurriculumTier.everydayBasics,
      appLabel: 'Settings',
      titleEn: 'Connect to Wi-Fi',
      titleTa: 'Wi-Fi இணைக்கவும்',
      titleHi: 'Wi-Fi से जुड़ें',
      promptEn: 'Connect to Wi-Fi',
      promptTa: 'Wi-Fi-ல் இணைக்கவும்',
      promptHi: 'Wi-Fi से कनेक्ट करें',
      safePractice: true,
    ),
    CurriculumTask(
      id: 'sys.volume_ring',
      tier: CurriculumTier.everydayBasics,
      appLabel: 'Settings',
      titleEn: 'Louder ringtone',
      titleTa: 'ரிங்டோன் சத்தத்தைக் கூட்டு',
      titleHi: 'रिंगटोन की आवाज़ बढ़ाएँ',
      promptEn: 'Make phone ringtone louder',
      promptTa: 'போன் ரிங்டோன் சத்தத்தை அதிகரிக்கவும்',
      promptHi: 'रिंगटोन की आवाज़ तेज़ करें',
      safePractice: true,
    ),
    CurriculumTask(
      id: 'clock.set_alarm',
      tier: CurriculumTier.everydayBasics,
      appLabel: 'Clock',
      titleEn: 'Set morning alarm',
      titleTa: 'காலை அலாரம் வை',
      titleHi: 'सुबह का अलार्म लगाएँ',
      promptEn: 'Set an alarm for 7 AM',
      promptTa: 'காலை 7 மணிக்கு அலாரம் வைக்கவும்',
      promptHi: 'सुबह 7 बजे का अलार्म लगाएँ',
      safePractice: false,
    ),
    CurriculumTask(
      id: 'contacts.save_number',
      tier: CurriculumTier.familyMedia,
      appLabel: 'Contacts',
      titleEn: 'Save a new number',
      titleTa: 'புதிய எண் சேமிக்கவும்',
      titleHi: 'नया नंबर सेव करें',
      promptEn: 'Save a new contact number',
      promptTa: 'புதிய தொடர்பு எண்ணைச் சேமிக்கவும்',
      promptHi: 'नया संपर्क नंबर सेव करें',
      safePractice: false,
    ),
    CurriculumTask(
      id: 'phone.call_contact',
      tier: CurriculumTier.familyMedia,
      appLabel: 'Phone',
      titleEn: 'Call a family member',
      titleTa: 'குடும்பத்திற்கு அழைப்பு',
      titleHi: 'परिवार को कॉल करें',
      promptEn: 'Call a saved contact',
      promptTa: 'சேமித்த எண்ணுக்கு கால் செய்யவும்',
      promptHi: 'सेव किए नंबर पर कॉल करें',
      safePractice: false,
    ),
    CurriculumTask(
      id: 'wa.font_size',
      tier: CurriculumTier.familyMedia,
      appLabel: 'WhatsApp',
      titleEn: 'Bigger WhatsApp text',
      titleTa: 'WhatsApp எழுத்துப் பெரிதாக்கு',
      titleHi: 'WhatsApp का टेक्स्ट बड़ा करें',
      promptEn: 'Make WhatsApp font size large',
      promptTa: 'WhatsApp எழுத்தை பெரிதாக்கவும்',
      promptHi: 'WhatsApp का फ़ॉन्ट बड़ा करें',
      safePractice: true,
    ),
    CurriculumTask(
      id: 'wa.voice_message',
      tier: CurriculumTier.familyMedia,
      appLabel: 'WhatsApp',
      titleEn: 'Send voice message',
      titleTa: 'குரல் செய்தி அனுப்பு',
      titleHi: 'आवाज़ संदेश भेजें',
      promptEn: 'Send a voice message on WhatsApp',
      promptTa: 'WhatsApp-ல் குரல் செய்தி அனுப்பவும்',
      promptHi: 'WhatsApp पर वॉइस मैसेज भेजें',
      safePractice: false,
    ),
    CurriculumTask(
      id: 'wa.video_call',
      tier: CurriculumTier.familyMedia,
      appLabel: 'WhatsApp',
      titleEn: 'WhatsApp video call',
      titleTa: 'WhatsApp வீடியோ கால்',
      titleHi: 'WhatsApp वीडियो कॉल',
      promptEn: 'Make a WhatsApp video call',
      promptTa: 'WhatsApp-ல் வீடியோ கால் செய்யவும்',
      promptHi: 'WhatsApp पर वीडियो कॉल करें',
      safePractice: false,
    ),
    CurriculumTask(
      id: 'photos.share_to_whatsapp',
      tier: CurriculumTier.familyMedia,
      appLabel: 'Photos',
      titleEn: 'Share photo to WhatsApp',
      titleTa: 'படத்தை WhatsApp-ல் அனுப்பு',
      titleHi: 'फ़ोटो WhatsApp पर भेजें',
      promptEn: 'Share a photo from Gallery to WhatsApp',
      promptTa: 'கேலரியில் இருந்து புகைப்படம் WhatsApp-ல் அனுப்பவும்',
      promptHi: 'गैलरी से फ़ोटो WhatsApp पर भेजें',
      safePractice: false,
    ),
    CurriculumTask(
      id: 'yt.captions',
      tier: CurriculumTier.familyMedia,
      appLabel: 'YouTube',
      titleEn: 'Turn on YouTube captions',
      titleTa: 'YouTube எழுத்து விளக்கம்',
      titleHi: 'YouTube कैप्शन चालू करें',
      promptEn: 'Turn on captions on YouTube',
      promptTa: 'YouTube வீடியோவில் captions இயக்கவும்',
      promptHi: 'YouTube वीडियो में कैप्शन चालू करें',
      safePractice: true,
    ),
    CurriculumTask(
      id: 'wa.block_contact',
      tier: CurriculumTier.stayingSafe,
      appLabel: 'WhatsApp',
      titleEn: 'Block suspicious caller',
      titleTa: 'சந்தேக எண்ணை Block செய்',
      titleHi: 'संदिग्ध नंबर ब्लॉक करें',
      promptEn: 'Block an unknown contact on WhatsApp',
      promptTa: 'WhatsApp-ல் தெரியாத எண்ணை Block செய்யவும்',
      promptHi: 'WhatsApp पर अनजान नंबर ब्लॉक करें',
      safePractice: false,
    ),
    CurriculumTask(
      id: 'sys.app_notifications_off',
      tier: CurriculumTier.stayingSafe,
      appLabel: 'Settings',
      titleEn: 'Stop noisy notifications',
      titleTa: 'தொந்தரவு அறிவிப்புகளை நிறுத்து',
      titleHi: 'परेशान करने वाले नोटिफिकेशन बंद करें',
      promptEn: 'Turn off notifications for an app',
      promptTa: 'ஒரு செயலியின் notification-ஐ நிறுத்தவும்',
      promptHi: 'किसी ऐप के नोटिफिकेशन बंद करें',
      safePractice: true,
    ),
  ];

  static List<CurriculumTask> byTier(CurriculumTier tier) =>
      items.where((e) => e.tier == tier).toList(growable: false);
}

/// Skills practiced = finished with a verified result on the phone (U14, fixes B-08).
/// The old key recorded mere taps, so it is ignored.
class CurriculumMasteryStore {
  static const _key = 'saarthi_curriculum_verified_ids';

  static Future<Set<String>> loadCompletedIds() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      return (prefs.getStringList(_key) ?? const []).toSet();
    } catch (_) {
      return <String>{};
    }
  }

  /// Adds ids that the phone's task log reports as VERIFIED; returns the full practiced set.
  static Future<Set<String>> addVerified(Set<String> ids) async {
    try {
      final prefs = await SharedPreferences.getInstance();
      final current = (prefs.getStringList(_key) ?? const []).toSet()..addAll(ids);
      await prefs.setStringList(_key, current.toList());
      return current;
    } catch (_) {
      return ids;
    }
  }
}
