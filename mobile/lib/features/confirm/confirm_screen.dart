import 'dart:async';

import 'package:flutter/material.dart';

import '../../core/app_language.dart';
import '../../core/design_tokens.dart';
import '../../core/saarthi_ui.dart';
import 'confirm_policy.dart';

enum ConfirmResult { yes, change }

/// Confirm (U6): "I understood this:" + the task in large text; primary "Yes, help me do this",
/// secondary "Change request". When [listenForAnswer] is given, a spoken yes / no also works
/// (the caller speaks the question and records one short answer).
class ConfirmScreen extends StatefulWidget {
  const ConfirmScreen({super.key, required this.lang, required this.taskText, this.listenForAnswer});

  final AppLanguage lang;
  final String taskText;
  final Future<String?> Function()? listenForAnswer;

  @override
  State<ConfirmScreen> createState() => _ConfirmScreenState();
}

class _ConfirmScreenState extends State<ConfirmScreen> {
  bool _done = false;

  @override
  void initState() {
    super.initState();
    if (widget.listenForAnswer != null) {
      WidgetsBinding.instance.addPostFrameCallback((_) => _listen());
    }
  }

  Future<void> _listen() async {
    final said = await widget.listenForAnswer!();
    if (!mounted || _done) return;
    switch (parseYesNo(said)) {
      case YesNo.yes:
        _finish(ConfirmResult.yes);
      case YesNo.no:
        _finish(ConfirmResult.change);
      case YesNo.unclear:
        break; // stay; the buttons remain
    }
  }

  void _finish(ConfirmResult r) {
    if (_done) return;
    _done = true;
    Navigator.of(context).pop(r);
  }

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    final lang = widget.lang;
    return Scaffold(
      body: SafeArea(
        child: LayoutBuilder(
          builder: (context, box) => SingleChildScrollView(
            child: ConstrainedBox(
              constraints: BoxConstraints(minHeight: box.maxHeight),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Padding(
                    padding: const EdgeInsets.fromLTRB(SaarthiSpace.sm, SaarthiSpace.sm, 0, 0),
                    child: SaarthiHeader(
                      onBack: () => Navigator.of(context).maybePop(),
                      backTooltip: pickLang(lang, en: 'Back', ta: 'பின்செல்', hi: 'वापस'),
                    ),
                  ),
                  Padding(
                    padding: const EdgeInsets.symmetric(horizontal: SaarthiSpace.xl),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        const SizedBox(height: SaarthiSpace.lg),
                        Text(
                          pickLang(lang, en: 'I understood this:', ta: 'நான் புரிந்துகொண்டது:', hi: 'मैंने यह समझा:'),
                          style: const TextStyle(fontSize: 30, fontWeight: FontWeight.w700),
                        ),
                        const SizedBox(height: SaarthiSpace.md),
                        Container(
                          padding: const EdgeInsets.symmetric(horizontal: SaarthiSpace.lg, vertical: SaarthiSpace.lg),
                          decoration: BoxDecoration(
                            color: p.card,
                            borderRadius: BorderRadius.circular(SaarthiRadius.card),
                          ),
                          child: Row(
                            children: [
                              ExcludeSemantics(child: Icon(Icons.graphic_eq_rounded, color: p.primary, size: 32)),
                              const SizedBox(width: SaarthiSpace.md),
                              Expanded(
                                child: Semantics(
                                  header: true,
                                  child: Text(
                                    widget.taskText,
                                    key: const Key('confirm_task_text'),
                                    style: TextStyle(
                                        fontSize: SaarthiType.title, fontWeight: SaarthiType.bold, color: p.ink),
                                  ),
                                ),
                              ),
                            ],
                          ),
                        ),
                        const SizedBox(height: SaarthiSpace.xl),
                        Center(
                          child: Container(
                            width: 150,
                            height: 150,
                            decoration: BoxDecoration(
                              color: p.card,
                              borderRadius: BorderRadius.circular(36),
                            ),
                            child: Icon(Icons.touch_app_rounded, size: 84, color: p.primary),
                          ),
                        ),
                        const SizedBox(height: SaarthiSpace.lg),
                        Text(
                          pickLang(lang,
                              en: "I'll guide you step by step on your screen.",
                              ta: 'உங்கள் திரையில் படிப்படியாக வழிகாட்டுவேன்.',
                              hi: 'मैं आपकी स्क्रीन पर कदम-दर-कदम राह दिखाऊँगा।'),
                          textAlign: TextAlign.center,
                          style: TextStyle(fontSize: SaarthiType.body, color: p.inkMuted),
                        ),
                        if (widget.listenForAnswer != null) ...[
                          const SizedBox(height: SaarthiSpace.sm),
                          Text(
                            pickLang(lang,
                                en: 'Say "yes" or "no".',
                                ta: '"சரி" அல்லது "இல்லை" என்று சொல்லுங்கள்.',
                                hi: '"हाँ" या "नहीं" बोलिए।'),
                            textAlign: TextAlign.center,
                            style: TextStyle(fontSize: SaarthiType.label, color: p.inkMuted),
                          ),
                        ],
                        const SizedBox(height: SaarthiSpace.xl),
                        FilledButton(
                          key: const Key('confirm_yes'),
                          onPressed: () => _finish(ConfirmResult.yes),
                          style: FilledButton.styleFrom(
                            minimumSize: const Size.fromHeight(64),
                            textStyle: kBigButtonText,
                          ),
                          child: Row(
                            mainAxisAlignment: MainAxisAlignment.center,
                            children: [
                              Flexible(
                                child: Text(
                                  pickLang(lang,
                                      en: 'Yes, help me do this',
                                      ta: 'ஆம், இதைச் செய்ய உதவுங்கள்',
                                      hi: 'हाँ, यह करने में मदद करें'),
                                  textAlign: TextAlign.center,
                                ),
                              ),
                              const SizedBox(width: SaarthiSpace.md),
                              const Icon(Icons.arrow_forward_rounded, size: 28),
                            ],
                          ),
                        ),
                        const SizedBox(height: SaarthiSpace.md),
                        TextButton.icon(
                          key: const Key('confirm_change'),
                          onPressed: () => _finish(ConfirmResult.change),
                          style: TextButton.styleFrom(
                            backgroundColor: p.card,
                            foregroundColor: p.ink,
                            minimumSize: const Size.fromHeight(SaarthiSize.primaryButton),
                            shape: const StadiumBorder(),
                          ),
                          icon: const Icon(Icons.edit_outlined),
                          label:
                              Text(pickLang(lang, en: 'Change request', ta: 'கோரிக்கையை மாற்று', hi: 'अनुरोध बदलें')),
                        ),
                      ],
                    ),
                  ),
                  const LandscapeFooter(height: 110),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
