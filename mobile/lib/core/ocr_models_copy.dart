import 'app_language.dart';

/// EN / TA / HI copy for on-device PP-OCRv5 model management (P11).
/// Tamil and Hindi translations carry `// NEEDS NATIVE REVIEW`.
class OcrModelsCopy {
  const OcrModelsCopy._();

  static String title(AppLanguage lang) => pickLang(
        lang,
        en: 'On-device screen reading models',
        ta: 'சாதனத்திலேயே திரை வாசிப்பு மாதிரிகள்', // NEEDS NATIVE REVIEW
        hi: 'फ़ोन पर ही स्क्रीन पढ़ने के मॉडल', // NEEDS NATIVE REVIEW
      );

  static String prompt(AppLanguage lang) => pickLang(
        lang,
        en: 'Optional offline text reading (~10–15 MB per language). Choose Wi-Fi-only or any connection. Your screen never leaves your phone.',
        ta: 'விருப்பமான ஆஃப்லைன் உரை வாசிப்பு (ஒரு மொழிக்கு சுமார் 10–15 MB). வை-ஃபை மட்டும் அல்லது எந்த இணைப்பையும் தேர்ந்தெடுக்கலாம். உங்கள் திரை உங்கள் ஃபோனை விட்டு வெளியேறாது.', // NEEDS NATIVE REVIEW
        hi: 'वैकल्पिक ऑफ़लाइन टेक्स्ट रीडिंग (लगभग 10–15 MB प्रति भाषा)। केवल वाई-फ़ाई या कोई भी कनेक्शन चुनें। आपकी स्क्रीन कभी आपके फ़ोन से बाहर नहीं जाती।', // NEEDS NATIVE REVIEW
      );

  static String wifiOnlyLabel(AppLanguage lang) => pickLang(
        lang,
        en: 'Download on Wi-Fi only',
        ta: 'வை-ஃபையில் மட்டும் பதிவிறக்கு', // NEEDS NATIVE REVIEW
        hi: 'केवल वाई-फ़ाई पर डाउनलोड करें', // NEEDS NATIVE REVIEW
      );

  static String downloadButton(AppLanguage lang) => pickLang(
        lang,
        en: 'Download reading models',
        ta: 'வாசிப்பு மாதிரிகளைப் பதிவிறக்கு', // NEEDS NATIVE REVIEW
        hi: 'रीडिंग मॉडल डाउनलोड करें', // NEEDS NATIVE REVIEW
      );

  static String progress(AppLanguage lang) => pickLang(
        lang,
        en: 'Downloading on-device reading models…',
        ta: 'சாதன வாசிப்பு மாதிரிகள் பதிவிறக்கப்படுகின்றன…', // NEEDS NATIVE REVIEW
        hi: 'ऑन-डिवाइस रीडिंग मॉडल डाउनलोड हो रहे हैं…', // NEEDS NATIVE REVIEW
      );

  static String failed(AppLanguage lang) => pickLang(
        lang,
        en: 'Download failed. Guidance still works without text recognition.',
        ta: 'பதிவிறக்கம் தோல்வியுற்றது. உரை அங்கீகாரம் இல்லாமல் வழிகாட்டல் தொடரும்.', // NEEDS NATIVE REVIEW
        hi: 'डाउनलोड विफल रहा। बिना टेक्स्ट पहचान के मार्गदर्शन जारी रहेगा।', // NEEDS NATIVE REVIEW
      );

  static String unconfigured(AppLanguage lang) => pickLang(
        lang,
        en: 'Model download host not configured yet.',
        ta: 'மாதிரி பதிவிறக்க முகவரி இன்னும் அமைக்கப்படவில்லை.', // NEEDS NATIVE REVIEW
        hi: 'मॉडल डाउनलोड होस्ट अभी सेट नहीं है।', // NEEDS NATIVE REVIEW
      );

  static String notDownloaded(AppLanguage lang) => pickLang(
        lang,
        en: 'Not downloaded yet.',
        ta: 'இன்னும் பதிவிறக்கப்படவில்லை.', // NEEDS NATIVE REVIEW
        hi: 'अभी डाउनलोड नहीं किया गया।', // NEEDS NATIVE REVIEW
      );

  static String ready(AppLanguage lang, double mb) {
    final formatted = mb.toStringAsFixed(1);
    return pickLang(
      lang,
      en: 'Ready offline ($formatted MB stored on device).',
      ta: 'ஆஃப்லைனில் தயார் ($formatted MB சாதனத்தில் சேமிக்கப்பட்டது).', // NEEDS NATIVE REVIEW
      hi: 'ऑफ़लाइन तैयार (फ़ोन में $formatted MB)।', // NEEDS NATIVE REVIEW
    );
  }

  static String deleteButton(AppLanguage lang) => pickLang(
        lang,
        en: 'Delete downloaded models',
        ta: 'பதிவிறக்கிய மாதிரிகளை நீக்கு', // NEEDS NATIVE REVIEW
        hi: 'डाउनलोड किए गए मॉडल हटाएँ', // NEEDS NATIVE REVIEW
      );

  static String deletedNotice(AppLanguage lang) => pickLang(
        lang,
        en: 'Downloaded reading models removed from this phone.',
        ta: 'பதிவிறக்கிய வாசிப்பு மாதிரிகள் இந்த ஃபோனிலிருந்து நீக்கப்பட்டன.', // NEEDS NATIVE REVIEW
        hi: 'डाउनलोड किए गए रीडिंग मॉडल इस फ़ोन से हटा दिए गए।', // NEEDS NATIVE REVIEW
      );
}
