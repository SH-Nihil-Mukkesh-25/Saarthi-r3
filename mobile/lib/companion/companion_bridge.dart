import 'package:flutter/services.dart';

/// Dart side of MethodChannel('saarthi/companion') (F7). Consent state lives on the phone in
/// native ConsentStore; every consent defaults OFF. On any platform error this reports OFF.
class CompanionBridge {
  CompanionBridge._();

  static const MethodChannel channel = MethodChannel('saarthi/companion');

  static const List<String> consentKeys = [
    'scam_read_messages',
    'share_with_family',
    'emergency_sharing',
    'camera_reading',
    'medicine_from_family',
    'memory_save',
  ];

  static Future<Map<String, bool>> getConsents() async {
    final off = {for (final k in consentKeys) k: false};
    try {
      final raw = await channel.invokeMethod<Map<dynamic, dynamic>>('getConsents');
      if (raw == null) return off;
      return {for (final k in consentKeys) k: raw[k] == true};
    } on PlatformException {
      return off;
    } on MissingPluginException {
      return off;
    }
  }

  /// [source] is 'settings' or 'voice'. Returns true only if the phone saved it.
  static Future<bool> setConsent(String key, bool on, {String source = 'settings'}) async {
    try {
      final ok = await channel.invokeMethod<bool>('setConsent', {'key': key, 'on': on, 'source': source});
      return ok == true;
    } on PlatformException {
      return false;
    } on MissingPluginException {
      return false;
    }
  }

  /// The vetted disclosure line for [key] in [lang], from the phone's TemplateLines.
  static Future<String?> getDisclosure(String key, String lang) async {
    try {
      return await channel.invokeMethod<String>('getDisclosure', {'key': key, 'lang': lang});
    } on PlatformException {
      return null;
    } on MissingPluginException {
      return null;
    }
  }
}
