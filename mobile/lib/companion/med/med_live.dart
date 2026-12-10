import 'package:flutter/material.dart';

import '../../core/app_language.dart';
import '../../core/saarthi_bridge.dart';
import '../companion_bridge.dart';
import 'med_bridge.dart';
import 'med_intercept.dart';

/// The medicine intercept wired to the phone: spoken lines, large-button dialogs, native rules.
MedIntercept liveMedIntercept(BuildContext context, {void Function(String line)? show}) {
  String lang() => appLanguage.value.code;
  Future<String> line(String key, [Map<String, String> vars = const {}]) async =>
      await CompanionBridge.getLine(key, lang(), vars) ?? '';

  return MedIntercept(
    route: MedBridge.route,
    redFlagAction: MedBridge.redFlagAction,
    dialFamily: MedBridge.dialFamily,
    say: (text) => SaarthiBridge.speak(text, lang()),
    chooseRedFlag: (r) async {
      final options = <MedChoice>[
        MedChoice('ambulance', await line('redflag.button.ambulance'), const Key('redflag_ambulance')),
        if (r.family != null) MedChoice('family', await line('redflag.button.family', {'family': r.family!}), const Key('redflag_family')),
        MedChoice('no', await line('redflag.button.no'), const Key('redflag_no')),
      ];
      if (!context.mounted) return 'no';
      return await showMedChoiceDialog(context, r.text ?? '', options, key: const Key('redflag_dialog')) ?? 'no';
    },
    confirmCallFamily: (r) async {
      final options = <MedChoice>[
        MedChoice('family', await line('redflag.button.family', {'family': r.family ?? ''}), const Key('med_decline_call')),
        MedChoice('no', await line('med.button.no'), const Key('med_decline_no')),
      ];
      if (!context.mounted) return false;
      return await showMedChoiceDialog(context, r.text ?? '', options, key: const Key('med_decline_dialog')) == 'family';
    },
  );
}

class MedChoice {
  const MedChoice(this.value, this.label, this.key);

  final String value;
  final String label;
  final Key key;
}

/// Speaks [spokenLine] and shows it with one large button per choice. Only a tap counts;
/// the dialog cannot be dismissed by tapping outside.
Future<String?> showMedChoiceDialog(BuildContext context, String spokenLine, List<MedChoice> choices, {Key? key}) async {
  final speaking = SaarthiBridge.speak(spokenLine, appLanguage.value.code);
  final picked = await showDialog<String>(
    context: context,
    barrierDismissible: false,
    builder: (ctx) => AlertDialog(
      key: key,
      content: Text(spokenLine, style: Theme.of(ctx).textTheme.titleLarge),
      actions: [
        for (final c in choices)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: SizedBox(
              width: double.infinity,
              height: 64,
              child: c.value == 'no'
                  ? OutlinedButton(key: c.key, onPressed: () => Navigator.of(ctx).pop(c.value), child: Text(c.label, style: const TextStyle(fontSize: 22)))
                  : FilledButton(key: c.key, onPressed: () => Navigator.of(ctx).pop(c.value), child: Text(c.label, style: const TextStyle(fontSize: 22))),
            ),
          ),
      ],
    ),
  );
  await speaking;
  return picked;
}
