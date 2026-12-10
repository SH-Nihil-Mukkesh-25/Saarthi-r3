import 'med_bridge.dart';

/// Result of offering one utterance to the medicine intercept.
class MedOutcome {
  const MedOutcome({required this.handled, this.replies = const []});

  /// True when the phone answered; the text must not go to the backend.
  final bool handled;

  /// Lines shown in the chat (already spoken).
  final List<String> replies;

  static const notHandled = MedOutcome(handled: false);
}

/// Medicine questions and red flags, answered on the phone before anything reaches the backend.
///
/// Red flag: the spoken question, then a choice of 108 / call family / no. Only a tap on a call
/// button opens the dialer (pre-filled, never a call). Label answers and the medical decline are
/// vetted template lines from the phone. Everything else is not handled.
class MedIntercept {
  MedIntercept({
    required this.route,
    required this.chooseRedFlag,
    required this.redFlagAction,
    required this.confirmCallFamily,
    required this.dialFamily,
    required this.say,
  });

  final Future<MedRouteResult> Function(String text, String lang) route;

  /// Shows the help choice; returns 'ambulance', 'family' or 'no'.
  final Future<String> Function(MedRouteResult result) chooseRedFlag;
  final Future<String?> Function(String action, String lang) redFlagAction;

  /// Yes/no after a decline that offered to call the family.
  final Future<bool> Function(MedRouteResult result) confirmCallFamily;
  final Future<bool> Function() dialFamily;
  final Future<void> Function(String line) say;

  Future<MedOutcome> handle(String text, String lang) async {
    final r = await route(text, lang);
    final spoken = r.text;
    switch (r.kind) {
      case 'red_flag':
        final choice = await chooseRedFlag(r);
        final after = await redFlagAction(choice, lang);
        final replies = [if (spoken != null) spoken, if (after != null) after];
        if (after != null) await say(after);
        return MedOutcome(handled: true, replies: replies);
      case 'answer':
        if (spoken == null) return MedOutcome.notHandled;
        await say(spoken);
        return MedOutcome(handled: true, replies: [spoken]);
      case 'decline':
        if (spoken == null) return MedOutcome.notHandled;
        if (r.offerFamily) {
          if (await confirmCallFamily(r)) await dialFamily();
        } else {
          await say(spoken);
        }
        return MedOutcome(handled: true, replies: [spoken]);
      default:
        return MedOutcome.notHandled;
    }
  }
}
