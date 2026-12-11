import 'package:flutter/material.dart';

import '../../companion/family/family_pair_screen.dart';
import '../../companion/family/sharing_control.dart';
import '../../companion/companion_bridge.dart';
import '../../companion/med/med_add_dialog.dart';
import '../../companion/med/med_bridge.dart';
import '../../companion/scam_shield_settings.dart';
import '../../core/app_language.dart';
import '../../core/backend_api.dart';
import '../../core/cloud_vision_consent.dart';
import '../../core/design_tokens.dart';
import '../../core/med_reminders.dart';
import '../../core/ocr_models_copy.dart';
import '../../core/saarthi_bridge.dart';
import '../../core/settings_store.dart';

/// Tells the server about the Smart sight consent (defaults to the live backend).
typedef SmartSightConsentSender = Future<void> Function(bool on);

/// Settings (U16). Everything is saved on the phone (B-06). Every consent starts OFF.
/// Smart sight has its own consent step. Server tools sit under "Advanced" (B-20).
class PreferencesScreen extends StatefulWidget {
  const PreferencesScreen({super.key, this.onSmartSightConsent, this.onCloudVisionConsent});

  final SmartSightConsentSender? onSmartSightConsent;

  /// Phase 3: sends the Cloud Vision choice to the server (defaults to the live backend).
  final CloudVisionConsentSender? onCloudVisionConsent;

  @override
  State<PreferencesScreen> createState() => _PreferencesScreenState();
}

class _PreferencesScreenState extends State<PreferencesScreen> {
  final TextEditingController _serverController = TextEditingController();
  SaarthiSettings _settings = SettingsStore.current.value;
  CloudVisionConsentState _cloudVision = CloudVisionConsentStore.current.value;
  bool _familyStatusConsent = false;
  final MedRemindersStore _medStore = MedRemindersStore();
  List<MedReminderInfo> _reminders = const [];
  OcrModelStatus _ocrStatus = OcrModelStatus.initial();
  String? _ocrNotice;
  String? _serverStatus;
  ConnectionDiagnostics? _diagnostics;
  bool _testingConnection = false;

  @override
  void initState() {
    super.initState();
    SettingsStore.load().then((s) {
      if (mounted) setState(() => _settings = s);
    });
    CloudVisionConsentStore.load().then((c) {
      if (mounted) setState(() => _cloudVision = c);
    });
    SaarthiBackendApi.shared.loadCustomBaseUrl().then((saved) {
      if (!mounted) return;
      if (saved != null) {
        _serverController.text = saved;
      }
    });
    _loadFamilyState();
    _refreshOcrStatus();
  }

  Future<void> _refreshOcrStatus() async {
    final s = await SaarthiBridge.getOcrModelStatus(language: appLanguage.value.code);
    if (!mounted) return;
    setState(() => _ocrStatus = s);
  }

  Future<void> _downloadOcrModels(AppLanguage lang) async {
    setState(() => _ocrNotice = null);
    final s = await SaarthiBridge.downloadOcrModels(language: lang.code);
    if (!mounted) return;
    setState(() => _ocrStatus = s);
  }

  Future<void> _deleteOcrModels(AppLanguage lang) async {
    await SaarthiBridge.deleteOcrModels();
    final s = await SaarthiBridge.getOcrModelStatus(language: lang.code);
    if (!mounted) return;
    setState(() {
      _ocrStatus = s;
      _ocrNotice = OcrModelsCopy.deletedNotice(lang);
    });
  }

  Future<void> _setOcrWifiOnly(bool wifiOnly) async {
    setState(() => _ocrStatus = _ocrStatus.copyWith(wifiOnly: wifiOnly));
    await SaarthiBridge.setOcrWifiOnly(wifiOnly);
  }

  Future<void> _loadFamilyState() async {
    final consent = (await CompanionBridge.getConsents())['share_with_family'] ?? false;
    final items = await _medStore.load();
    if (!mounted) return;
    setState(() {
      _familyStatusConsent = consent;
      _reminders = items;
    });
  }

  /// Without "Alarms & reminders" Android may ring a medicine reminder up to an hour late
  /// (real-user test 2026-12-11). Asks once per saved medicine; the switch is the user's.
  Future<void> _askExactAlarmsIfNeeded(AppLanguage lang) async {
    if (await MedBridge.exactAlarmsAllowed() || !mounted) return;
    final open = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text(pickLang(lang, en: 'Ring on time?', ta: 'சரியான நேரத்தில் ஒலிக்கவா?', hi: 'सही समय पर बजे?')),
        content: Text(pickLang(lang,
            en: 'Turn on "Alarms & reminders" for Saarthi so the medicine reminder rings on the minute.',
            ta: 'மருந்து நினைவூட்டல் சரியான நிமிடத்தில் ஒலிக்க, Saarthi-க்கு "Alarms & reminders" இயக்கவும்.',
            hi: 'दवा का रिमाइंडर ठीक समय पर बजे, इसके लिए Saarthi के लिए "Alarms & reminders" चालू करें।')),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: Text(pickLang(lang, en: 'Not now', ta: 'இப்போது இல்லை', hi: 'अभी नहीं')),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(ctx, true),
            child: Text(pickLang(lang, en: 'Open setting', ta: 'அமைப்பைத் திற', hi: 'सेटिंग खोलें')),
          ),
        ],
      ),
    );
    if (open == true) await MedBridge.askExactAlarms();
  }

  @override
  void dispose() {
    _serverController.dispose();
    super.dispose();
  }

  Future<void> _update(SaarthiSettings next) async {
    setState(() => _settings = next);
    await SettingsStore.save(next);
  }

  Future<void> _sendConsent(bool on) async {
    final send = widget.onSmartSightConsent;
    if (send != null) {
      await send(on);
      return;
    }
    try {
      await SaarthiBackendApi.shared.updateConsentPreferences(
        lang: appLanguage.value,
        consentTrace: false,
        visualFallback: on,
      );
    } catch (_) {
      // Offline: the phone still keeps the choice; the server learns it next time.
    }
  }

  Future<void> _setSmartSight(AppLanguage lang, bool on) async {
    if (on) {
      final allowed = await showDialog<bool>(
        context: context,
        builder: (_) => _SmartSightConsentDialog(lang: lang),
      );
      if (allowed != true || !mounted) return;
    }
    await _update(_settings.copyWith(smartSight: on));
    await _sendConsent(on);
    if (!on) {
      await SaarthiBridge.deleteOcrModels();
    }
    await _refreshOcrStatus();
  }

  /// Phase 3: Cloud Vision has its own explicit consent. Turning it off takes effect at once.
  Future<void> _setCloudVision(AppLanguage lang, bool on) async {
    if (on) {
      final agreed = await showDialog<bool>(
        context: context,
        builder: (_) => _CloudVisionConsentDialog(lang: lang),
      );
      if (agreed != true || !mounted) return;
    }
    setState(() => _cloudVision = CloudVisionConsentState(granted: on, disclosureVersion: on ? CloudVisionDisclosure.version : null));
    await CloudVisionConsentStore.set(
      granted: on,
      send: widget.onCloudVisionConsent ??
          (granted, version) => SaarthiBackendApi.shared.updateCloudVisionConsent(
                lang: appLanguage.value,
                granted: granted,
                disclosureVersion: version,
              ),
    );
  }

  Future<void> _saveServerUrl(AppLanguage lang) async {
    await SaarthiBackendApi.shared.setCustomBaseUrl(_serverController.text);
    await _runConnectionDiagnostics(lang);
  }

  Future<void> _runConnectionDiagnostics(AppLanguage lang) async {
    setState(() => _testingConnection = true);
    final diag = await SaarthiBackendApi.shared.diagnoseConnections(lang);
    if (!mounted) return;
    setState(() {
      _testingConnection = false;
      _diagnostics = diag;
      if (diag.activeBase != null) {
        final modeLabel = switch (diag.status) {
          BackendStatus.connected => 'Connected',
          BackendStatus.degraded => 'Connected (quick guide mode — AI degraded)',
          BackendStatus.rateLimited => 'Connected (rate limited)',
          BackendStatus.unreachable => 'Unreachable',
        };
        _serverStatus = '$modeLabel: ${diag.activeBase}';
      } else {
        _serverStatus = pickLang(
          lang,
          en: 'Server unreachable on all candidates',
          ta: 'எந்த முகவரியிலும் சர்வர் கிடைக்கவில்லை',
          hi: 'किसी भी पते पर सर्वर उपलब्ध नहीं है',
        );
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<AppLanguage>(
      valueListenable: appLanguage,
      builder: (context, lang, _) {
        final p = SaarthiPalette.of(context);
        final rate = _settings.clampedRate;
        return Scaffold(
          appBar: AppBar(
            title: Text(pickLang(lang, en: 'Settings', ta: 'அமைப்புகள்', hi: 'सेटिंग्स')),
          ),
          body: ListView(
            key: const Key('settings_list'),
            padding: const EdgeInsets.all(SaarthiSpace.lg),
            children: [
              Card(
                child: Padding(
                  padding: const EdgeInsets.all(SaarthiSpace.lg),
                  child: LanguageSelectorSection(
                    selected: lang,
                    onChanged: (selected) => appLanguage.setLanguage(selected),
                  ),
                ),
              ),
              _SectionTitle(pickLang(lang, en: 'Voice and reading', ta: 'குரல் மற்றும் வாசிப்பு', hi: 'आवाज़ और पढ़ना')),
              ListTile(
                key: const Key('settings_speech_rate'),
                title: Text(
                  pickLang(
                    lang,
                    en: 'How fast Saarthi speaks',
                    ta: 'சாரதி பேசும் வேகம்',
                    hi: 'सारथी कितनी तेज़ बोले',
                  ),
                ),
                subtitle: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Slider(
                      value: rate,
                      min: SaarthiSettings.minRate,
                      max: SaarthiSettings.maxRate,
                      divisions: 6,
                      label: '${rate.toStringAsFixed(2)}x',
                      semanticFormatterCallback: (v) => '${v.toStringAsFixed(2)}x',
                      onChanged: (v) => setState(() => _settings = _settings.copyWith(speechRate: v)),
                      onChangeEnd: (v) => _update(_settings.copyWith(speechRate: v)),
                    ),
                    // U18: the ends sit under the slider so long words never squeeze it.
                    Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: [
                        Flexible(child: Text(pickLang(lang, en: 'Slower', ta: 'மெதுவாக', hi: 'धीमा'))),
                        Flexible(
                          child: Text(pickLang(lang, en: 'Faster', ta: 'வேகமாக', hi: 'तेज़'), textAlign: TextAlign.end),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
              ListTile(
                title: Text(
                  pickLang(lang, en: 'Caption script', ta: 'எழுத்து முறை', hi: 'कैप्शन लिपि'),
                ),
                trailing: DropdownButton<String>(
                  value: _settings.captionScript,
                  items: [
                    DropdownMenuItem(
                      value: 'native',
                      child: Text(lang.nativeName),
                    ),
                    const DropdownMenuItem(value: 'latin', child: Text('Romanized')),
                    const DropdownMenuItem(value: 'english', child: Text('English')),
                  ],
                  onChanged: (v) => _update(_settings.copyWith(captionScript: v ?? 'native')),
                ),
              ),
              SwitchListTile(
                key: const Key('settings_always_confirm'),
                title: Text(
                  pickLang(
                    lang,
                    en: 'Always check with me before guiding',
                    ta: 'வழிகாட்டும் முன் எப்போதும் என்னிடம் கேள்',
                    hi: 'मार्गदर्शन से पहले हमेशा मुझसे पूछें',
                  ),
                ),
                subtitle: Text(
                  pickLang(
                    lang,
                    en: 'Off: Saarthi asks only when it is not sure.',
                    ta: 'அணைத்தால்: உறுதியில்லாத போது மட்டும் கேட்கும்.',
                    hi: 'बंद: सारथी तभी पूछेगा जब उसे पक्का न हो।',
                  ),
                ),
                value: _settings.alwaysConfirm,
                onChanged: (v) => _update(_settings.copyWith(alwaysConfirm: v)),
              ),
              ScamShieldSettingsTiles(lang: lang),
              SwitchListTile(
                key: const Key('settings_natural_voice'),
                secondary: Icon(Icons.record_voice_over_outlined, color: p.inkMuted),
                title: Text(
                  pickLang(lang, en: 'Natural voice', ta: 'இயல்பான குரல்', hi: 'स्वाभाविक आवाज़'),
                ),
                subtitle: Text(
                  pickLang(
                    lang,
                    en: 'On: a clearer, human-like voice. The words Saarthi speaks are sent to our server and a voice service (Sarvam or ElevenLabs). Off, or without internet: the phone voice.',
                    ta: 'இயக்கினால்: தெளிவான, மனிதர் போன்ற குரல். சாரதி பேசும் வார்த்தைகள் எங்கள் சேவையகத்துக்கும் குரல் சேவைக்கும் (Sarvam அல்லது ElevenLabs) அனுப்பப்படும். அணைத்தால் அல்லது இணையம் இல்லையெனில்: தொலைபேசியின் குரல்.',
                    hi: 'चालू: साफ़, इंसान जैसी आवाज़। सारथी जो शब्द बोलता है वे हमारे सर्वर और आवाज़ सेवा (Sarvam या ElevenLabs) को भेजे जाते हैं। बंद, या इंटरनेट न हो तो: फ़ोन की आवाज़।',
                  ),
                ),
                value: _settings.naturalVoice,
                onChanged: (v) => _update(_settings.copyWith(naturalVoice: v)),
              ),
              SwitchListTile(
                key: const Key('settings_stop_when_i_speak'),
                secondary: Icon(Icons.front_hand_outlined, color: p.inkMuted),
                title: Text(
                  pickLang(lang, en: 'Stop when I speak', ta: 'நான் பேசும்போது நிறுத்து', hi: 'मेरे बोलने पर रुकें'),
                ),
                subtitle: Text(
                  pickLang(
                    lang,
                    en: 'While Saarthi talks, the microphone listens only to notice your voice, then Saarthi stops. Nothing is recorded or sent.',
                    ta: 'சாரதி பேசும்போது, உங்கள் குரலைக் கவனிக்க மட்டுமே மைக் கேட்கும்; பிறகு சாரதி நிறுத்தும். எதுவும் பதிவு செய்யப்படவோ அனுப்பப்படவோ இல்லை.',
                    hi: 'सारथी के बोलते समय माइक सिर्फ़ आपकी आवाज़ पहचानने के लिए सुनता है, फिर सारथी रुक जाता है। कुछ भी रिकॉर्ड या भेजा नहीं जाता।',
                  ),
                ),
                value: _settings.stopWhenISpeak,
                onChanged: (v) => _update(_settings.copyWith(stopWhenISpeak: v)),
              ),
              ListTile(
                key: const Key('settings_voice'),
                leading: Icon(Icons.face_outlined, color: p.inkMuted),
                title: Text(pickLang(lang, en: "Saarthi's voice", ta: 'சாரதியின் குரல்', hi: 'सारथी की आवाज़')),
                subtitle: Padding(
                  padding: const EdgeInsets.only(top: 8),
                  child: SegmentedButton<String>(
                    segments: [
                      ButtonSegment(
                        value: 'daughter',
                        label: Text(pickLang(lang, en: 'Daughter', ta: 'மகள்', hi: 'बेटी')),
                      ),
                      ButtonSegment(
                        value: 'son',
                        label: Text(pickLang(lang, en: 'Son', ta: 'மகன்', hi: 'बेटा')),
                      ),
                    ],
                    selected: {_settings.voice},
                    onSelectionChanged: (v) => _update(_settings.copyWith(voice: v.first)),
                  ),
                ),
              ),
              SwitchListTile(
                key: const Key('settings_orb_always'),
                secondary: Icon(Icons.bubble_chart_outlined, color: p.inkMuted),
                title: Text(
                  pickLang(
                    lang,
                    en: 'Saarthi bubble in other apps',
                    ta: 'மற்ற செயலிகளில் சாரதி குமிழ்',
                    hi: 'दूसरे ऐप में सारथी बबल',
                  ),
                ),
                subtitle: Text(
                  pickLang(
                    lang,
                    en: 'Off: the bubble shows only when a guide is paused. On: it waits at the edge of other apps; tap it to open Saarthi.',
                    ta: 'அணைத்தால்: வழிகாட்டல் இடைநிறுத்தப்படும்போது மட்டும் தெரியும். இயக்கினால்: மற்ற செயலிகளின் ஓரத்தில் இருக்கும்; தட்டினால் சாரதி திறக்கும்.',
                    hi: 'बंद: बबल केवल तब दिखेगा जब मार्गदर्शन रुका हो। चालू: यह दूसरे ऐप के किनारे रहेगा; टैप करने पर सारथी खुलेगा।',
                  ),
                ),
                value: _settings.orbAlwaysAvailable,
                onChanged: (v) => _update(_settings.copyWith(orbAlwaysAvailable: v)),
              ),
              _SectionTitle(pickLang(lang, en: 'Privacy', ta: 'தனியுரிமை', hi: 'गोपनीयता')),
              SwitchListTile(
                key: const Key('settings_smart_sight'),
                secondary: Icon(Icons.visibility_outlined, color: p.inkMuted),
                title: Text(pickLang(lang, en: 'Smart sight', ta: 'ஸ்மார்ட் பார்வை', hi: 'स्मार्ट दृष्टि')),
                subtitle: Text(
                  pickLang(
                    lang,
                    en: 'Off by default. When on, Saarthi may look at a picture of your screen on this phone if an app is hard to read. The picture stays on your phone.',
                    ta: 'இயல்பாக அணைக்கப்பட்டது. இயக்கினால், ஒரு செயலியைப் படிக்க கடினமாக இருக்கும்போது சாரதி இந்த ஃபோனிலேயே உங்கள் திரையின் படத்தைப் பார்க்கலாம். படம் உங்கள் ஃபோனிலேயே இருக்கும்.',
                    hi: 'डिफ़ॉल्ट बंद। चालू होने पर, कोई ऐप पढ़ना मुश्किल हो तो सारथी इसी फ़ोन पर आपकी स्क्रीन की तस्वीर देख सकता है। तस्वीर आपके फ़ोन पर ही रहती है।',
                  ),
                ),
                value: _settings.smartSight,
                onChanged: (v) => _setSmartSight(lang, v),
              ),
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 6),
                child: Card(
                  key: const Key('settings_ocr_models_card'),
                  child: Padding(
                    padding: const EdgeInsets.all(12),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          OcrModelsCopy.title(lang),
                          style: Theme.of(context).textTheme.titleSmall,
                        ),
                        const SizedBox(height: 4),
                        Text(OcrModelsCopy.prompt(lang)),
                        const SizedBox(height: 6),
                        Text(
                          _ocrNotice ??
                              switch (_ocrStatus.state) {
                                OcrModelState.unconfigured => OcrModelsCopy.unconfigured(lang),
                                OcrModelState.notDownloaded => OcrModelsCopy.notDownloaded(lang),
                                OcrModelState.downloading => OcrModelsCopy.progress(lang),
                                OcrModelState.ready => OcrModelsCopy.ready(
                                    lang,
                                    _ocrStatus.downloadedBytes / (1024 * 1024),
                                  ),
                                OcrModelState.failed => OcrModelsCopy.failed(lang),
                              },
                          key: const Key('settings_ocr_status'),
                        ),
                        SwitchListTile(
                          key: const Key('settings_ocr_wifi_only'),
                          contentPadding: EdgeInsets.zero,
                          title: Text(OcrModelsCopy.wifiOnlyLabel(lang)),
                          value: _ocrStatus.wifiOnly,
                          onChanged: _setOcrWifiOnly,
                        ),
                        Wrap(
                          spacing: 8,
                          children: [
                            ElevatedButton(
                              key: const Key('settings_ocr_download'),
                              onPressed: _settings.smartSight ? () => _downloadOcrModels(lang) : null,
                              child: Text(OcrModelsCopy.downloadButton(lang)),
                            ),
                            TextButton(
                              key: const Key('settings_ocr_delete'),
                              onPressed: () => _deleteOcrModels(lang),
                              child: Text(OcrModelsCopy.deleteButton(lang)),
                            ),
                          ],
                        ),
                      ],
                    ),
                  ),
                ),
              ),
              SwitchListTile(
                key: const Key('settings_cloud_vision'),
                secondary: Icon(Icons.cloud_outlined, color: p.inkMuted),
                title: Text(pickLang(lang, en: 'Cloud Vision', ta: 'கிளவுட் பார்வை', hi: 'क्लाउड विज़न')),
                subtitle: Text(
                  pickLang(
                    lang,
                    en: 'Off by default. Separate from Smart sight. When on, a blurred part of your screen may be sent online if Saarthi cannot find a button by itself.',
                    ta: 'இயல்பாக அணைக்கப்பட்டது. ஸ்மார்ட் பார்வையிலிருந்து தனி. இயக்கினால், சாரதியால் தானே பொத்தானைக் கண்டுபிடிக்க முடியாதபோது உங்கள் திரையின் மங்கலான பகுதி ஆன்லைனில் அனுப்பப்படலாம்.',
                    hi: 'डिफ़ॉल्ट बंद। स्मार्ट दृष्टि से अलग। चालू होने पर, अगर सारथी खुद बटन नहीं ढूँढ पाता तो आपकी स्क्रीन का धुंधला हिस्सा ऑनलाइन भेजा जा सकता है।',
                  ),
                ),
                value: _cloudVision.granted,
                onChanged: (v) => _setCloudVision(lang, v),
              ),
              SwitchListTile(
                key: const Key('settings_share_contacts'),
                title: Text(
                  pickLang(
                    lang,
                    en: 'Share contact names',
                    ta: 'தொடர்பு பெயர்களை பகிர்',
                    hi: 'संपर्क नाम साझा करें',
                  ),
                ),
                subtitle: Text(
                  pickLang(
                    lang,
                    en: 'Off by default (privacy protection).',
                    ta: 'இயல்பாக அணைக்கப்பட்டது (தனியுரிமை பாதுகாப்பு).',
                    hi: 'डिफ़ॉल्ट रूप से बंद (गोपनीयता सुरक्षा)।',
                  ),
                ),
                value: _settings.shareContactNames,
                onChanged: (v) => _update(_settings.copyWith(shareContactNames: v)),
              ),
              SwitchListTile(
                key: const Key('family_consent_switch'),
                title: Text(
                  pickLang(
                    lang,
                    en: 'Share medicine & task status with family (opt-in)',
                    ta: 'மருந்து மற்றும் பணி நிலையை குடும்பத்துடன் பகிர்',
                    hi: 'दवा व कार्य स्थिति परिवार के साथ साझा करें',
                  ),
                ),
                subtitle: Text(
                  pickLang(
                    lang,
                    en: 'Off by default. Transcripts and screen text are never shared.',
                    ta: 'இயல்பாக அணைக்கப்பட்டது. உரையாடல்கள் பகிரப்படாது.',
                    hi: 'डिफ़ॉल्ट बंद। बातचीत या स्क्रीन कभी साझा नहीं होती।',
                  ),
                ),
                value: _familyStatusConsent,
                onChanged: (v) async {
                  if (!v) {
                    // Turning off is "stop sharing": confirm, then purge on the server (L6).
                    final done = await liveSharingControl(context).stopSharing(source: 'settings');
                    if (done == null || !mounted) return;
                    setState(() => _familyStatusConsent = false);
                    return;
                  }
                  // Turning on is the native share_with_family consent, after its vetted disclosure.
                  if (!await confirmConsentDisclosure(context, lang, 'share_with_family')) return;
                  await CompanionBridge.setConsent('share_with_family', true);
                  await _loadFamilyState();
                },
              ),
              ListTile(
                key: const Key('family_connect_tile'),
                leading: const Icon(Icons.qr_code_2_rounded),
                title: Text(pickLang(lang, en: 'Connect family', ta: 'குடும்பத்தை இணை', hi: 'परिवार जोड़ें')),
                subtitle: Text(
                  pickLang(
                    lang,
                    en: 'Shows a QR code for your son or daughter to scan.',
                    ta: 'உங்கள் மகன் அல்லது மகள் ஸ்கேன் செய்ய QR குறியீட்டைக் காட்டும்.',
                    hi: 'आपके बेटे या बेटी के स्कैन करने के लिए QR कोड दिखाता है।',
                  ),
                ),
                onTap: () => Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) => FamilyPairScreen(
                      api: SaarthiBackendApi.shared.familyLink(),
                      elderName: pickLang(lang, en: 'Elder', ta: 'பெரியவர்', hi: 'बुज़ुर्ग'),
                    ),
                  ),
                ),
              ),
              // Medicine section TA/HI strings (title, subtitle, Add, save error, Remove): NEEDS NATIVE REVIEW.
              ListTile(
                key: const Key('med_section'),
                leading: const Icon(Icons.medication_outlined),
                title: Text(
                  pickLang(
                    lang,
                    en: 'Medicine reminders (${_reminders.length})',
                    ta: 'மருந்து நினைவூட்டல்கள் (${_reminders.length})',
                    hi: 'दवा रिमाइंडर (${_reminders.length})',
                  ),
                ),
                subtitle: Text(
                  pickLang(
                    lang,
                    en: 'On your phone. Family sees only the time, if sharing is on.',
                    ta: 'உங்கள் போனில். பகிர்வு இருந்தால் குடும்பம் நேரத்தை மட்டும் பார்க்கும்.',
                    hi: 'आपके फ़ोन पर। साझा चालू हो तो परिवार सिर्फ़ समय देखता है।',
                  ),
                ),
                trailing: TextButton.icon(
                  key: const Key('add_local_med_btn'),
                  icon: const Icon(Icons.add),
                  label: Text(pickLang(lang, en: 'Add', ta: 'சேர்', hi: 'जोड़ें')),
                  onPressed: () async {
                    final draft = await showAddMedicineDialog(context, lang);
                    if (draft == null) return;
                    final id = await MedBridge.upsert(label: draft.label, times: [draft.time], purpose: draft.purpose);
                    if (!mounted) return;
                    if (id == null) {
                      ScaffoldMessenger.of(context).showSnackBar(SnackBar(
                        content: Text(pickLang(lang,
                            en: 'Could not save. Use a short name without numbers like PAN or phone.',
                            ta: 'சேமிக்க முடியவில்லை. எண்கள் இல்லாத சிறிய பெயர் கொடுங்கள்.',
                            hi: 'सेव नहीं हुआ। बिना नंबर का छोटा नाम दें।')),
                      ));
                    } else {
                      await _askExactAlarmsIfNeeded(lang);
                      if (!mounted) return;
                    }
                    await _loadFamilyState();
                  },
                ),
              ),
              for (final r in _reminders)
                ListTile(
                  key: Key('med_item_${r.id}'),
                  dense: true,
                  contentPadding: const EdgeInsetsDirectional.only(start: 72, end: 16),
                  title: Text(r.label),
                  subtitle: Text('${r.times.join(', ')} · ${medPurposeLabel(lang, r.purpose)}'),
                  trailing: IconButton(
                    key: Key('med_remove_${r.id}'),
                    icon: const Icon(Icons.delete_outline),
                    tooltip: pickLang(lang, en: 'Remove', ta: 'நீக்கு', hi: 'हटाएं'),
                    onPressed: () async {
                      await MedBridge.remove(r.id);
                      await _loadFamilyState();
                    },
                  ),
                ),
              const Divider(height: SaarthiSpace.xl),
              ListTile(
                leading: const Icon(Icons.home_outlined),
                title: Text(
                  pickLang(
                    lang,
                    en: 'Simple Home Screen',
                    ta: 'எளிய முகப்புத் திரை',
                    hi: 'सरल होम स्क्रीन',
                  ),
                ),
                subtitle: Text(
                  pickLang(
                    lang,
                    en: 'Optional large-icon launcher with Ask Saarthi at the top.',
                    ta: 'மேலே சாரதியுடன் கூடிய பெரிய ஐகான் முகப்புத் திரை.',
                    hi: 'ऊपर सारथी बटन के साथ बड़े आइकन वाली होम स्क्रीन।',
                  ),
                ),
                trailing: TextButton(
                  onPressed: () => SaarthiBridge.openSimpleLauncher(),
                  child: Text(pickLang(lang, en: 'Open', ta: 'திற', hi: 'खोलें')),
                ),
                onTap: () => SaarthiBridge.openDefaultHomeSettings(),
              ),
              const Divider(height: SaarthiSpace.xl),
              ExpansionTile(
                key: const Key('settings_advanced'),
                leading: Icon(Icons.build_outlined, color: p.inkMuted),
                title: Text(pickLang(lang, en: 'Advanced', ta: 'மேம்பட்டவை', hi: 'उन्नत')),
                subtitle: Text(
                  pickLang(
                    lang,
                    en: 'For family or helpers setting up the server.',
                    ta: 'சர்வரை அமைக்கும் குடும்பத்தினர் அல்லது உதவியாளர்களுக்கு.',
                    hi: 'सर्वर सेट करने वाले परिवार या सहायकों के लिए।',
                  ),
                ),
                childrenPadding: const EdgeInsets.only(bottom: SaarthiSpace.lg),
                children: [_serverCard(lang)],
              ),
            ],
          ),
        );
      },
    );
  }

  Widget _serverCard(AppLanguage lang) {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(SaarthiSpace.lg),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              pickLang(
                lang,
                en: 'Live AI Server URL',
                ta: 'நேரடி AI சர்வர் URL',
                hi: 'लाइव AI सर्वर URL',
              ),
              style: const TextStyle(fontWeight: SaarthiType.bold),
            ),
            const SizedBox(height: SaarthiSpace.sm),
            TextField(
              key: const Key('server_url_field'),
              controller: _serverController,
              keyboardType: TextInputType.url,
              decoration: const InputDecoration(
                hintText: 'http://192.168.1.10:8000',
                border: OutlineInputBorder(),
                isDense: true,
              ),
            ),
            const SizedBox(height: SaarthiSpace.sm),
            Wrap(
              spacing: SaarthiSpace.sm,
              runSpacing: SaarthiSpace.sm,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                FilledButton(
                  onPressed: () => _saveServerUrl(lang),
                  child: Text(pickLang(lang, en: 'Save & Test', ta: 'சேமித்து சோதி', hi: 'सहेजें और जाँचें')),
                ),
                OutlinedButton(
                  key: const Key('test_connection_button'),
                  onPressed: _testingConnection ? null : () => _runConnectionDiagnostics(lang),
                  child: Text(pickLang(lang, en: 'Test connection', ta: 'இணைப்பைச் சோதி', hi: 'कनेक्शन जाँचें')),
                ),
                TextButton(
                  onPressed: () async {
                    _serverController.clear();
                    await SaarthiBackendApi.shared.setCustomBaseUrl(null);
                    if (mounted) {
                      setState(() {
                        _serverStatus = null;
                        _diagnostics = null;
                      });
                    }
                  },
                  child: Text(pickLang(lang, en: 'Reset', ta: 'மீட்டமை', hi: 'रीसेट')),
                ),
              ],
            ),
            if (_serverStatus != null) ...[
              const SizedBox(height: SaarthiSpace.sm),
              Text(_serverStatus!, style: const TextStyle(fontWeight: SaarthiType.bold)),
            ],
            if (_diagnostics != null) ...[
              const SizedBox(height: SaarthiSpace.sm),
              ..._diagnostics!.candidates.map(
                (c) => Text(
                  '${c.ok ? "OK" : "FAIL"} ${c.url} (${c.latencyMs}ms${c.statusCode != null ? ", HTTP ${c.statusCode}" : ""}${c.error != null ? ", ${c.error}" : ""})',
                ),
              ),
              if (_diagnostics!.readyPayload?['checks'] is Map) ...[
                const SizedBox(height: SaarthiSpace.xs),
                Text(
                  '/ready: ${(_diagnostics!.readyPayload!['checks'] as Map).entries.map((e) => '${e.key}=${e.value}').join(', ')}',
                ),
              ],
            ],
          ],
        ),
      ),
    );
  }
}

class _SectionTitle extends StatelessWidget {
  const _SectionTitle(this.text);
  final String text;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.fromLTRB(SaarthiSpace.lg, SaarthiSpace.xl, SaarthiSpace.lg, SaarthiSpace.sm),
      child: Semantics(
        header: true,
        child: Text(
          text,
          style: TextStyle(fontWeight: SaarthiType.bold, color: SaarthiPalette.of(context).primary),
        ),
      ),
    );
  }
}

/// Separate consent for Smart sight. Says plainly what is sent and what never is.
class _SmartSightConsentDialog extends StatelessWidget {
  const _SmartSightConsentDialog({required this.lang});
  final AppLanguage lang;

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      key: const Key('smart_sight_consent_dialog'),
      title: Text(pickLang(lang, en: 'Turn on Smart sight?', ta: 'ஸ்மார்ட் பார்வையை இயக்கவா?', hi: 'स्मार्ट दृष्टि चालू करें?')),
      content: SingleChildScrollView(
        child: Text(
          pickLang(
            lang,
            en: 'Some apps are hard for Saarthi to read. With Smart sight, Saarthi can look at a picture of your screen on this phone to find the right button.\n\n'
                'The picture stays on your phone. Sending anything online needs Cloud Vision, which is a separate choice. Protected screens, like many bank and payment screens, are not captured.\n\n'
                'You can turn it off here at any time.',
            ta: 'சில செயலிகளை சாரதியால் படிக்க கடினம். ஸ்மார்ட் பார்வை இயக்கினால், சரியான பொத்தானைக் கண்டுபிடிக்க சாரதி இந்த ஃபோனிலேயே உங்கள் திரையின் படத்தைப் பார்க்கலாம்.\n\n'
                'படம் உங்கள் ஃபோனிலேயே இருக்கும். ஆன்லைனில் எதையும் அனுப்ப கிளவுட் பார்வை தேவை; அது தனித் தேர்வு. பல வங்கி மற்றும் பணம் செலுத்தும் திரைகள் போன்ற பாதுகாக்கப்பட்ட திரைகள் படம் எடுக்கப்படாது.\n\n'
                'எப்போது வேண்டுமானாலும் இங்கே அணைக்கலாம்.',
            hi: 'कुछ ऐप सारथी के लिए पढ़ना मुश्किल होते हैं। स्मार्ट दृष्टि से सारथी सही बटन ढूँढने के लिए इसी फ़ोन पर आपकी स्क्रीन की तस्वीर देख सकता है।\n\n'
                'तस्वीर आपके फ़ोन पर ही रहती है। ऑनलाइन कुछ भी भेजने के लिए क्लाउड विज़न चाहिए, जो एक अलग विकल्प है। सुरक्षित स्क्रीन, जैसे कई बैंक और भुगतान स्क्रीन, कैप्चर नहीं होतीं।\n\n'
                'आप इसे यहाँ कभी भी बंद कर सकते हैं।',
          ),
        ),
      ),
      actions: [
        TextButton(
          key: const Key('smart_sight_not_now'),
          onPressed: () => Navigator.of(context).pop(false),
          child: Text(pickLang(lang, en: 'Not now', ta: 'இப்போது வேண்டாம்', hi: 'अभी नहीं')),
        ),
        FilledButton(
          key: const Key('smart_sight_allow'),
          onPressed: () => Navigator.of(context).pop(true),
          child: Text(pickLang(lang, en: 'Turn on', ta: 'இயக்கு', hi: 'चालू करें')),
        ),
      ],
    );
  }
}

/// Phase 3: explicit, separate consent for Cloud Vision. Says what leaves the phone, who processes it,
/// and that redaction can miss things. Default answer is "Not now".
class _CloudVisionConsentDialog extends StatelessWidget {
  const _CloudVisionConsentDialog({required this.lang});
  final AppLanguage lang;

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      key: const Key('cloud_vision_consent_dialog'),
      title: Text(CloudVisionDisclosure.title(lang)),
      content: SingleChildScrollView(child: Text(CloudVisionDisclosure.body(lang))),
      actions: [
        TextButton(
          key: const Key('cloud_vision_not_now'),
          onPressed: () => Navigator.of(context).pop(false),
          child: Text(CloudVisionDisclosure.notNow(lang)),
        ),
        FilledButton(
          key: const Key('cloud_vision_agree'),
          onPressed: () => Navigator.of(context).pop(true),
          child: Text(CloudVisionDisclosure.agree(lang)),
        ),
      ],
    );
  }
}
