import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import 'app_language.dart';

/// Typed Dart wrapper over MethodChannel('ai.saarthi/host').
class SaarthiBridge {
  static const MethodChannel _channel = MethodChannel('ai.saarthi/host');

  /// Live microphone level 0..1 while recording (native `onVoiceLevel`, ~20 Hz). Drives the
  /// Listening waveform. Provider-neutral: it is the phone's own mic level.
  static final ValueNotifier<double> voiceLevel = ValueNotifier<double>(0);

  /// Live caption of what the user is saying (native `onVoicePartial`); empty when not listening.
  static final ValueNotifier<String> voicePartial = ValueNotifier<String>('');

  static bool _incomingReady = false;

  /// Registers the handler for native → Dart messages. Safe to call more than once.
  static void ensureIncomingHandler() {
    if (_incomingReady) return;
    _incomingReady = true;
    _channel.setMethodCallHandler((call) async {
      if (call.method == 'onVoiceLevel') {
        final v = (call.arguments as num?)?.toDouble() ?? 0;
        voiceLevel.value = v.clamp(0.0, 1.0);
      } else if (call.method == 'onVoicePartial') {
        voicePartial.value = (call.arguments as String?) ?? '';
      }
      return null;
    });
  }

  static Future<bool> startGuidance({
    required List<Map<String, dynamic>> steps,
    required AppLanguage language,
    String completionText = '',
    String? packageName,
    String? settingsAction,
    bool launchTargetOnStart = false,
    bool liveAgentMode = false,
    String? backendUrl,
    String? sessionId,
    String? deviceJwt,
    int eventSeq = 0,
    Map<String, dynamic>? goalPost,
    Map<String, dynamic>? appVersionRange,
    String? taskLabel,
    String? taskId,
  }) async {
    try {
      final ok = await _channel.invokeMethod<bool>('startGuidance', {
        'steps': steps,
        'language': language.code,
        'completionText': completionText,
        'package': packageName,
        if (settingsAction != null) 'settingsAction': settingsAction,
        'launchTargetOnStart': launchTargetOnStart,
        'liveAgentMode': liveAgentMode,
        'backendUrl': backendUrl,
        'sessionId': sessionId,
        'deviceJwt': deviceJwt,
        'eventSeq': eventSeq,
        if (goalPost != null) 'goalPost': goalPost,
        if (appVersionRange != null) 'appVersionRange': appVersionRange,
        // U15: short label (plan goal / curriculum title) for on-device History; never a transcript.
        if (taskLabel != null) 'taskLabel': taskLabel,
        if (taskId != null) 'taskId': taskId,
      });
      return ok ?? false;
    } catch (_) {
      return false;
    }
  }

  /// U16: hand the settings the phone side needs (Smart sight consent, speech rate) to native code.
  static Future<void> applySettings({
    required bool smartSight,
    required double speechRate,
    bool orbAlwaysAvailable = false,
    bool naturalVoice = true,
    String voice = 'daughter',
    bool stopWhenISpeak = false,
  }) async {
    try {
      await _channel.invokeMethod<bool>('applySettings', {
        'smartSight': smartSight,
        'speechRate': speechRate,
        'orbAlwaysAvailable': orbAlwaysAvailable,
        'naturalVoice': naturalVoice,
        'voice': voice,
        'stopWhenISpeak': stopWhenISpeak,
      });
    } catch (_) {}
  }

  /// Visual intelligence Phase 3: Cloud Vision consent for native code (separate from Smart sight).
  static Future<void> applyCloudVisionConsent({
    required bool granted,
    required String? disclosureVersion,
    required bool serverEnabled,
  }) async {
    try {
      await _channel.invokeMethod<bool>('applyCloudVisionConsent', {
        'granted': granted,
        'disclosureVersion': disclosureVersion,
        'serverEnabled': serverEnabled,
      });
    } catch (_) {}
  }

  /// Visual intelligence P11: on-device OCR model store status, download trigger, Wi-Fi-only toggle, delete.
  static Future<OcrModelStatus> getOcrModelStatus({String language = 'en'}) async {
    try {
      final raw = await _channel.invokeMethod<Map<dynamic, dynamic>>(
        'getOcrModelStatus',
        {'language': language},
      );
      return OcrModelStatus.fromMap(raw);
    } catch (_) {
      return OcrModelStatus.initial();
    }
  }

  static Future<OcrModelStatus> downloadOcrModels({String language = 'en'}) async {
    try {
      final raw = await _channel.invokeMethod<Map<dynamic, dynamic>>(
        'downloadOcrModels',
        {'language': language},
      );
      return OcrModelStatus.fromMap(raw);
    } catch (_) {
      return OcrModelStatus.initial();
    }
  }

  static Future<bool> deleteOcrModels() async {
    try {
      final ok = await _channel.invokeMethod<bool>('deleteOcrModels');
      return ok ?? false;
    } catch (_) {
      return false;
    }
  }

  static Future<void> setOcrWifiOnly(bool wifiOnly) async {
    try {
      await _channel.invokeMethod<bool>('setOcrWifiOnly', {'wifiOnly': wifiOnly});
    } catch (_) {}
  }

  /// U15: on-device task outcomes, newest first (label, package, outcome, time).
  static Future<List<Map<dynamic, dynamic>>> getTaskOutcomes() async {
    try {
      final raw = await _channel.invokeMethod<List<dynamic>>('getTaskOutcomes');
      return (raw ?? const []).whereType<Map<dynamic, dynamic>>().toList();
    } catch (_) {
      return const [];
    }
  }

  static Future<void> clearTaskOutcomes() async {
    try {
      await _channel.invokeMethod<bool>('clearTaskOutcomes');
    } catch (_) {}
  }

  static Future<void> stopGuidance() async {
    try {
      await _channel.invokeMethod<void>('stopGuidance');
    } catch (_) {}
  }

  /// Ends a guide that is still running before a new request; no-op when none is.
  static Future<bool> stopActiveGuidance() async {
    try {
      return await _channel.invokeMethod<bool>('stopActiveGuidance') ?? false;
    } catch (_) {
      return false;
    }
  }

  static Future<void> showPreparingGuide({
    required String caption,
    required AppLanguage language,
  }) async {
    try {
      await _channel.invokeMethod<void>('showPreparingGuide', {
        'caption': caption,
        'language': language.code,
      });
    } catch (_) {}
  }

  /// Removes the "Preparing your guide" banner when no guide starts right away.
  static Future<void> hidePreparingGuide() async {
    try {
      await _channel.invokeMethod<void>('hidePreparingGuide');
    } catch (_) {}
  }

  static Future<bool> showFloatingBubble() async {
    try {
      final ok = await _channel.invokeMethod<bool>('showFloatingBubble');
      return ok ?? false;
    } catch (_) {
      return false;
    }
  }

  static Future<void> hideFloatingBubble() async {
    try {
      await _channel.invokeMethod<void>('hideFloatingBubble');
    } catch (_) {}
  }

  static Future<Map<String, bool>> getPermissionsStatus() async {
    try {
      final raw = await _channel.invokeMapMethod<String, dynamic>('getPermissionsStatus');
      return {
        'accessibility': (raw?['accessibility'] as bool?) ?? false,
        'overlay': (raw?['overlay'] as bool?) ?? false,
        'batteryOptimization': (raw?['batteryOptimization'] as bool?) ?? false,
      };
    } catch (_) {
      return {'accessibility': false, 'overlay': false, 'batteryOptimization': false};
    }
  }

  static Future<void> openAccessibilitySettings() async {
    try {
      await _channel.invokeMethod<void>('openAccessibilitySettings');
    } catch (_) {}
  }

  static Future<void> openOverlaySettings() async {
    try {
      await _channel.invokeMethod<void>('openOverlaySettings');
    } catch (_) {}
  }

  static Future<void> openBatteryOptimizationSettings() async {
    try {
      await _channel.invokeMethod<void>('openBatteryOptimizationSettings');
    } catch (_) {}
  }

  static Future<bool> isOnline() async {
    try {
      final ok = await _channel.invokeMethod<bool>('isOnline');
      return ok ?? true;
    } catch (_) {
      return true;
    }
  }

  /// Device token for the phone side's natural voice requests. Memory only; null clears it.
  static Future<void> setDeviceJwt(String? jwt) async {
    try {
      await _channel.invokeMethod<void>('setDeviceJwt', {'deviceJwt': jwt});
    } catch (_) {}
  }

  static Future<void> setBackendBaseUrl(String baseUrl) async {
    try {
      await _channel.invokeMethod<void>('setBackendBaseUrl', {'baseUrl': baseUrl});
    } catch (_) {}
  }

  static Future<bool> isEmulator() async {
    try {
      final ok = await _channel.invokeMethod<bool>('isEmulator');
      return ok ?? false;
    } catch (_) {
      return false;
    }
  }

  static Future<bool> syncMemoryPack(String packageName) async {
    try {
      final ok = await _channel.invokeMethod<bool>(
        'syncMemoryPack',
        {'packageName': packageName},
      );
      return ok ?? false;
    } catch (_) {
      return false;
    }
  }

  static Future<Map<String, dynamic>?> matchOfflineTask(
    String query, {
    String? appPackage,
    String language = 'en',
  }) async {
    try {
      final raw = await _channel.invokeMapMethod<dynamic, dynamic>(
        'matchOfflineTask',
        {
          'query': query,
          if (appPackage != null) 'appPackage': appPackage,
          'language': language,
        },
      );
      if (raw == null) return null;
      return raw.map((k, v) => MapEntry(k.toString(), v));
    } catch (_) {
      return null;
    }
  }

  static Future<void> playOfflineVoicePrompt(AppLanguage language) async {
    try {
      await _channel.invokeMethod<bool>(
        'playOfflineVoicePrompt',
        {'language': language.code},
      );
    } catch (_) {}
  }

  static Future<void> speak(String text, String languageCode) async {
    try {
      await _channel.invokeMethod<void>(
        'speak',
        {'text': text, 'language': languageCode},
      );
    } catch (_) {}
  }

  /// Offers a short utterance to the active guide as a control command
  /// ("show me again", "repeat", "back", "stop"). True only when the native side
  /// explicitly reports it handled the command.
  static Future<bool> handleVoiceCommand(String text) async {
    try {
      final raw = await _channel.invokeMethod<dynamic>('handleVoiceCommand', {'text': text});
      return raw is Map && raw['handled'] == true;
    } catch (_) {
      return false;
    }
  }

  /// Records one spoken utterance (auto-stops on silence). Returns WAV bytes, or null
  /// when nothing was said or the mic is unavailable.
  /// Records one utterance while streaming it for live captions. Null when nothing was heard.
  /// [VoiceHeard.text] is set when streaming worked; otherwise [VoiceHeard.wav] holds the clip
  /// for the batch `/v1/voice/transcribe` upload.
  static Future<VoiceHeard?> listenAndTranscribe(String language) async {
    try {
      final raw = await _channel.invokeMethod<Map<dynamic, dynamic>>(
        'listenAndTranscribe',
        {'language': language},
      );
      if (raw == null) return null;
      return VoiceHeard(text: raw['text'] as String?, wav: raw['wav'] as Uint8List?);
    } catch (_) {
      final wav = await recordVoiceClip();
      return wav == null ? null : VoiceHeard(wav: wav);
    }
  }

  static Future<Uint8List?> recordVoiceClip() async {
    try {
      return await _channel.invokeMethod<Uint8List>('recordVoiceClip');
    } catch (_) {
      return null;
    }
  }

  /// Speaks [text] aloud and completes when playback has finished.
  static Future<void> speakAndWait(String text, String languageCode) async {
    try {
      await _channel.invokeMethod<bool>(
        'speakAndWait',
        {'text': text, 'language': languageCode},
      );
    } catch (_) {}
  }

  /// A06: true while media or music plays. On any error, true: the mic then stays closed.
  static Future<bool> isMediaPlaying() async {
    try {
      return await _channel.invokeMethod<bool>('isMediaPlaying') ?? true;
    } catch (_) {
      return true;
    }
  }

  /// A10: shows the phone's own volume control, so the senior can make Saarthi louder.
  static Future<void> showVolumePanel() async {
    try {
      await _channel.invokeMethod<bool>('showVolumePanel');
    } catch (_) {}
  }

  static Future<void> stopVoiceInput() async {
    try {
      await _channel.invokeMethod<bool>('stopVoiceInput');
    } catch (_) {}
  }

  static Future<bool> launchPackage(String packageName) async {
    try {
      final ok = await _channel.invokeMethod<bool>(
        'launchPackage',
        {'package': packageName},
      );
      return ok ?? false;
    } catch (_) {
      return false;
    }
  }

  static Future<List<Map<String, String>>> getInstalledApps() async {
    try {
      final raw = await _channel.invokeListMethod<dynamic>('getInstalledApps');
      if (raw == null) return const [];
      return raw
          .whereType<Map<dynamic, dynamic>>()
          .map((m) => {
                'label': (m['label'] ?? '').toString(),
                'packageName': (m['packageName'] ?? '').toString(),
              })
          .where((m) => m['packageName']!.isNotEmpty)
          .toList();
    } catch (_) {
      return const [];
    }
  }

  static Future<Map<String, dynamic>?> getDeviceProfile() async {
    try {
      final raw =
          await _channel.invokeMapMethod<String, dynamic>('getDeviceProfile');
      return raw;
    } catch (_) {
      return null;
    }
  }

  static Future<int?> getAppVersionCode(String packageName) async {
    try {
      final raw = await _channel.invokeMethod<dynamic>(
        'getAppVersionCode',
        {'package': packageName},
      );
      if (raw is int) return raw;
      if (raw is num) return raw.toInt();
      return int.tryParse(raw?.toString() ?? '');
    } catch (_) {
      return null;
    }
  }

  static Future<Map<String, String>?> resolveInstalledApp(String query) async {
    try {
      final raw = await _channel.invokeMapMethod<String, dynamic>(
        'resolveInstalledApp',
        {'query': query},
      );
      if (raw == null || raw['packageName'] == null) return null;
      return {
        'packageName': raw['packageName'].toString(),
        'label': (raw['label'] ?? raw['packageName']).toString(),
        if (raw['settingsAction'] != null)
          'settingsAction': raw['settingsAction'].toString(),
      };
    } catch (_) {
      return null;
    }
  }

  static Future<bool> startCircleToAsk(
    AppLanguage language, {
    String? backendUrl,
    String? sessionId,
    String? deviceJwt,
  }) async {
    try {
      final ok = await _channel.invokeMethod<bool>(
        'startCircleToAsk',
        {
          'language': language.code,
          if (backendUrl != null) 'backendUrl': backendUrl,
          if (sessionId != null) 'sessionId': sessionId,
          if (deviceJwt != null) 'deviceJwt': deviceJwt,
        },
      );
      return ok ?? false;
    } catch (_) {
      return false;
    }
  }

  static Future<void> setVoiceUiState(String state) async {
    try {
      await _channel.invokeMethod<bool>('setVoiceUiState', {'state': state});
    } catch (_) {}
  }

  static Future<void> pushVoiceRms(double rms) async {
    try {
      await _channel.invokeMethod<bool>('pushVoiceRms', {'rms': rms});
    } catch (_) {}
  }

  static Future<bool> openSimpleLauncher() async {
    try {
      final ok = await _channel.invokeMethod<bool>('openSimpleLauncher');
      return ok ?? false;
    } catch (_) {
      return false;
    }
  }

  static Future<bool> openDefaultHomeSettings() async {
    try {
      final ok = await _channel.invokeMethod<bool>('openDefaultHomeSettings');
      return ok ?? false;
    } catch (_) {
      return false;
    }
  }
}

/// Result of one listening turn: streamed [text], or the recorded [wav] to transcribe.
@immutable
class VoiceHeard {
  const VoiceHeard({this.text, this.wav});

  final String? text;
  final Uint8List? wav;
}

enum OcrModelState {
  unconfigured,
  notDownloaded,
  downloading,
  ready,
  failed,
}

@immutable
class OcrModelStatus {
  const OcrModelStatus({
    required this.state,
    required this.downloadedBytes,
    required this.installedScripts,
    required this.baseUrlConfigured,
    required this.wifiOnly,
  });

  factory OcrModelStatus.initial() => const OcrModelStatus(
        state: OcrModelState.notDownloaded,
        downloadedBytes: 0,
        installedScripts: <String>[],
        baseUrlConfigured: false,
        wifiOnly: true,
      );

  factory OcrModelStatus.fromMap(Map<dynamic, dynamic>? raw) {
    if (raw == null) return OcrModelStatus.initial();
    final stateRaw = (raw['state'] as String? ?? '').toUpperCase();
    final state = switch (stateRaw) {
      'UNCONFIGURED' => OcrModelState.unconfigured,
      'DOWNLOADING' => OcrModelState.downloading,
      'READY' => OcrModelState.ready,
      'FAILED' => OcrModelState.failed,
      _ => OcrModelState.notDownloaded,
    };
    final scriptsRaw = raw['installedScripts'];
    final scripts = scriptsRaw is List ? scriptsRaw.map((e) => '$e').toList() : const <String>[];
    return OcrModelStatus(
      state: state,
      downloadedBytes: (raw['downloadedBytes'] as num?)?.toInt() ?? 0,
      installedScripts: scripts,
      baseUrlConfigured: raw['baseUrlConfigured'] == true,
      wifiOnly: raw['wifiOnly'] != false,
    );
  }

  final OcrModelState state;
  final int downloadedBytes;
  final List<String> installedScripts;
  final bool baseUrlConfigured;
  final bool wifiOnly;

  OcrModelStatus copyWith({bool? wifiOnly}) => OcrModelStatus(
        state: state,
        downloadedBytes: downloadedBytes,
        installedScripts: installedScripts,
        baseUrlConfigured: baseUrlConfigured,
        wifiOnly: wifiOnly ?? this.wifiOnly,
      );
}
