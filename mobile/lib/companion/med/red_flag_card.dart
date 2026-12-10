import 'package:flutter/material.dart';

import '../../core/app_language.dart';
import '../../core/saarthi_bridge.dart';
import 'med_live.dart';

/// A35: the red-flag question as a full-screen card, like the medicine reminder card.
///
/// It speaks the line and shows one very large button per choice (108, call family, no).
/// Back does not close it: only a button answers. A button only opens the dialer with the
/// number filled in; the senior presses call.
Future<String?> showRedFlagCard(BuildContext context, String spokenLine, List<MedChoice> choices) async {
  final speaking = SaarthiBridge.speak(spokenLine, appLanguage.value.code);
  final picked = await Navigator.of(context).push<String>(
    MaterialPageRoute(
      fullscreenDialog: true,
      builder: (ctx) => _RedFlagCard(line: spokenLine, choices: choices),
    ),
  );
  await speaking;
  return picked;
}

class _RedFlagCard extends StatelessWidget {
  const _RedFlagCard({required this.line, required this.choices});

  final String line;
  final List<MedChoice> choices;

  static const _red = Color(0xFFB3261E);

  @override
  Widget build(BuildContext context) {
    return PopScope(
      canPop: false,
      child: Scaffold(
        key: const Key('redflag_card'),
        backgroundColor: const Color(0xFFFFF4F2),
        body: SafeArea(
          child: Padding(
            padding: const EdgeInsets.all(24),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                const SizedBox(height: 24),
                const Icon(Icons.warning_amber_rounded, size: 96, color: _red),
                const SizedBox(height: 24),
                Expanded(
                  child: SingleChildScrollView(
                    child: Text(
                      line,
                      textAlign: TextAlign.center,
                      style: const TextStyle(fontSize: 28, height: 1.3, fontWeight: FontWeight.w600),
                    ),
                  ),
                ),
                for (final c in choices)
                  Padding(
                    padding: const EdgeInsets.only(top: 12),
                    child: SizedBox(
                      height: 76,
                      child: c.value == 'no'
                          ? OutlinedButton(
                              key: c.key,
                              onPressed: () => Navigator.of(context).pop(c.value),
                              child: Text(c.label, style: const TextStyle(fontSize: 24)),
                            )
                          : FilledButton(
                              key: c.key,
                              style: FilledButton.styleFrom(backgroundColor: c.value == 'ambulance' ? _red : null),
                              onPressed: () => Navigator.of(context).pop(c.value),
                              child: Text(c.label, style: const TextStyle(fontSize: 24)),
                            ),
                    ),
                  ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
