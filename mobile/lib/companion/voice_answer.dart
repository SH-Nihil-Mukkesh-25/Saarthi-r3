import 'dart:async';

/// A06 answer window and A18 voice yes.
///
/// After Saarthi asks a yes/no question, the mic opens once for a short window, so the senior
/// can answer by voice as well as by tap. It never opens while media or music plays, and the
/// buttons always stay: silence or an unclear answer changes nothing.
enum SpokenAnswer { yes, no }

/// Same limit as the native ControlGrammar: longer speech is a sentence, not an answer
/// ("no, I meant Instagram" must not decline).
const _maxAnswerWords = 4;

const _yesWords = {
  'yes', 'yeah', 'ok', 'okay', 'sure', //
  'ஆம்', 'ஆமா', 'aam', 'aama', 'சரி', 'seri', 'sari',
  'haan', 'han', 'हाँ', 'हां', 'जी', 'ji',
};

const _noWords = {
  'no', 'not', 'nope', //
  'இல்லை', 'illa', 'illai', 'வேண்டாம்', 'vendaam', 'vendam',
  'nahin', 'nahi', 'na', 'नहीं', 'ना',
};

final _split = RegExp(r'[\s,.!?।]+');

/// Yes, no, or null when [text] is not a short, one-sided answer.
SpokenAnswer? spokenYesNo(String? text) {
  final words = (text ?? '').toLowerCase().split(_split).where((w) => w.isNotEmpty).toList();
  if (words.isEmpty || words.length > _maxAnswerWords) return null;
  final yes = words.any(_yesWords.contains);
  final no = words.any(_noWords.contains);
  if (yes == no) return null;
  return yes ? SpokenAnswer.yes : SpokenAnswer.no;
}

/// Opens the mic once for [window] and reads the answer.
class AnswerWindow {
  AnswerWindow({
    required this.hear,
    required this.mediaPlaying,
    this.stop,
    this.window = defaultWindow,
  });

  static const defaultWindow = Duration(seconds: 6);

  /// One listening turn: the transcript, or null when nothing was heard.
  final Future<String?> Function() hear;

  /// True while media or music plays: then the mic stays closed.
  final Future<bool> Function() mediaPlaying;

  /// Ends a listening turn that outlived the window.
  final Future<void> Function()? stop;
  final Duration window;

  Future<SpokenAnswer?> listen() async {
    if (await mediaPlaying()) return null;
    try {
      return spokenYesNo(await hear().timeout(window));
    } on TimeoutException {
      await stop?.call();
      return null;
    }
  }
}
