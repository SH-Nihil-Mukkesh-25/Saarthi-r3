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
    'memory_family_share',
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

  /// A vetted template line with its {placeholders} filled; null when the key is unknown.
  static Future<String?> getLine(String key, String lang, [Map<String, String> vars = const {}]) async {
    try {
      return await channel.invokeMethod<String>('getLine', {'key': key, 'lang': lang, 'vars': vars});
    } on PlatformException {
      return null;
    } on MissingPluginException {
      return null;
    }
  }

  /// Stores the paired family on the phone (name only; the number comes later, see Memory M1.3).
  static Future<void> setFamilyLink({String? familyId, String? name, String? phone}) async {
    try {
      await channel.invokeMethod<bool>('setFamilyLink', {'familyId': familyId, 'name': name, 'phone': phone});
    } on PlatformException {
      return;
    } on MissingPluginException {
      return;
    }
  }

  /// A38: the "family lesson waiting" banner over other apps. False without overlay permission.
  static Future<bool> showTaskBanner({
    required String title,
    required String line,
    required String open,
    required String later,
  }) async {
    try {
      return await channel.invokeMethod<bool>(
            'family.showTaskBanner',
            {'title': title, 'line': line, 'open': open, 'later': later},
          ) ??
          false;
    } on PlatformException {
      return false;
    } on MissingPluginException {
      return false;
    }
  }

  static Future<void> hideTaskBanner() async {
    try {
      await channel.invokeMethod<bool>('family.hideTaskBanner');
    } on PlatformException {
      return;
    } on MissingPluginException {
      return;
    }
  }

  /// Forgets the paired family on the phone (id, name, number).
  static Future<void> clearFamilyLink() async {
    try {
      await channel.invokeMethod<bool>('clearFamilyLink');
    } on PlatformException {
      return;
    } on MissingPluginException {
      return;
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
