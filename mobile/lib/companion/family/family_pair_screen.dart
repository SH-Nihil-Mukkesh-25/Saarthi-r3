import 'package:flutter/material.dart';
import 'package:qr_flutter/qr_flutter.dart';

import '../../core/app_language.dart';
import '../companion_bridge.dart';
import 'family_link_api.dart';

/// Shows the one-time pairing code as a QR the family scans with the phone camera, plus the
/// digits in large print for typing. Nothing private is in the QR: only the dashboard URL and
/// the 6-digit code, which expires in 24 hours and works once.
class FamilyPairView extends StatelessWidget {
  const FamilyPairView({super.key, required this.pairing});

  final FamilyPairing pairing;

  static String spacedCode(String code) =>
      code.length == 6 ? '${code.substring(0, 3)} ${code.substring(3)}' : code;

  @override
  Widget build(BuildContext context) {
    final lang = appLanguage.value;
    return Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Text(
            pickLang(
              lang,
              en: 'Ask your family to scan this with their phone camera.',
              ta: 'உங்கள் குடும்பத்தினர் தங்கள் ஃபோன் கேமராவால் இதை ஸ்கேன் செய்யச் சொல்லுங்கள்.',
              hi: 'अपने परिवार से कहें कि वे अपने फ़ोन कैमरे से इसे स्कैन करें।',
            ),
            textAlign: TextAlign.center,
            style: Theme.of(context).textTheme.titleLarge,
          ),
          const SizedBox(height: 16),
          Container(
            color: Colors.white,
            padding: const EdgeInsets.all(12),
            child: QrImageView(
              key: const Key('family_pair_qr'),
              data: pairing.url,
              size: 240,
              backgroundColor: Colors.white,
              semanticsLabel: pickLang(lang, en: 'Pairing QR code', ta: 'இணைப்பு QR குறியீடு', hi: 'जोड़ने का QR कोड'),
            ),
          ),
          const SizedBox(height: 16),
          Text(
            spacedCode(pairing.code),
            key: const Key('family_pair_code'),
            style: Theme.of(context).textTheme.displaySmall?.copyWith(fontWeight: FontWeight.w800, letterSpacing: 4),
          ),
          const SizedBox(height: 8),
          Text(
            pickLang(
              lang,
              en: 'Works once. Expires in 24 hours.',
              ta: 'ஒரு முறை மட்டும். 24 மணி நேரத்தில் காலாவதியாகும்.',
              hi: 'केवल एक बार। 24 घंटे में समाप्त।',
            ),
            textAlign: TextAlign.center,
          ),
        ],
      ),
    );
  }
}

/// Creates a pairing on the server (explicit family-sharing consent) and shows the QR.
class FamilyPairScreen extends StatefulWidget {
  const FamilyPairScreen({super.key, required this.api, required this.elderName});

  final FamilyLinkApi api;
  final String elderName;

  @override
  State<FamilyPairScreen> createState() => _FamilyPairScreenState();
}

class _FamilyPairScreenState extends State<FamilyPairScreen> {
  late final Future<FamilyPairing?> _pairing = _create();

  Future<FamilyPairing?> _create() async {
    final p = await widget.api.createPairing(elderName: widget.elderName);
    if (p != null) {
      // Pairing is the senior's explicit choice to share with family.
      await CompanionBridge.setConsent('share_with_family', true);
      await CompanionBridge.setFamilyLink(familyId: p.familyId);
    }
    return p;
  }

  @override
  Widget build(BuildContext context) {
    final lang = appLanguage.value;
    return Scaffold(
      appBar: AppBar(title: Text(pickLang(lang, en: 'Connect family', ta: 'குடும்பத்தை இணை', hi: 'परिवार जोड़ें'))),
      body: Center(
        child: SingleChildScrollView(
          child: FutureBuilder<FamilyPairing?>(
            future: _pairing,
            builder: (context, snap) {
              if (snap.connectionState != ConnectionState.done) {
                return const CircularProgressIndicator();
              }
              final p = snap.data;
              if (p == null) {
                return Padding(
                  padding: const EdgeInsets.all(24),
                  child: Text(
                    pickLang(
                      lang,
                      en: 'Could not reach Saarthi. Check the internet and try again.',
                      ta: 'சாரதியை அடைய முடியவில்லை. இணையத்தை சரிபார்த்து மீண்டும் முயற்சிக்கவும்.',
                      hi: 'सारथी से जुड़ नहीं पाए। इंटरनेट जाँचें और फिर कोशिश करें।',
                    ),
                    textAlign: TextAlign.center,
                  ),
                );
              }
              return FamilyPairView(pairing: p);
            },
          ),
        ),
      ),
    );
  }
}
