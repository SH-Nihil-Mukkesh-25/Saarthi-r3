import 'dart:async';

import 'package:flutter/material.dart';

import '../../core/app_language.dart';
import '../../core/design_tokens.dart';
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
      appBar: AppBar(),
      body: SafeArea(
        child: LayoutBuilder(
          builder: (context, box) => SingleChildScrollView(
            padding: const EdgeInsets.all(SaarthiSpace.xl),
            child: ConstrainedBox(
              constraints: BoxConstraints(minHeight: box.maxHeight - SaarthiSpace.xl * 2),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Icon(Icons.check_circle_outline_rounded, size: 56, color: p.accentInk),
                      const SizedBox(height: SaarthiSpace.lg),
                      Text(
                        pickLang(lang, en: 'I understood this:', ta: 'நான் புரிந்துகொண்டது:', hi: 'मैंने यह समझा:'),
                        textAlign: TextAlign.center,
                        style: TextStyle(fontSize: SaarthiType.body, color: p.inkMuted),
                      ),
                      const SizedBox(height: SaarthiSpace.sm),
                      Semantics(
                        header: true,
                        child: Text(
                          widget.taskText,
                          key: const Key('confirm_task_text'),
                          textAlign: TextAlign.center,
                          style: Theme.of(context).textTheme.headlineMedium,
                        ),
                      ),
                      if (widget.listenForAnswer != null) ...[
                        const SizedBox(height: SaarthiSpace.lg),
                        Text(
                          pickLang(lang,
                              en: 'Say "yes" or "no".',
                              ta: '"சரி" அல்லது "இல்லை" என்று சொல்லுங்கள்.',
                              hi: '"हाँ" या "नहीं" बोलिए।'),
                          textAlign: TextAlign.center,
                          style: TextStyle(fontSize: SaarthiType.label, color: p.inkMuted),
                        ),
                      ],
                    ],
                  ),
                  const SizedBox(height: SaarthiSpace.xxl),
                  Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      FilledButton.icon(
                        key: const Key('confirm_yes'),
                        onPressed: () => _finish(ConfirmResult.yes),
                        style: FilledButton.styleFrom(minimumSize: const Size.fromHeight(SaarthiSize.primaryButton)),
                        icon: const Icon(Icons.check_rounded),
                        label: Text(pickLang(lang,
                            en: 'Yes, help me do this',
                            ta: 'ஆம், இதைச் செய்ய உதவுங்கள்',
                            hi: 'हाँ, यह करने में मदद करें')),
                      ),
                      const SizedBox(height: SaarthiSpace.md),
                      OutlinedButton.icon(
                        key: const Key('confirm_change'),
                        onPressed: () => _finish(ConfirmResult.change),
                        style: OutlinedButton.styleFrom(
                          minimumSize: const Size.fromHeight(SaarthiSize.primaryButton),
                          side: BorderSide(color: p.outline, width: 1.5),
                        ),
                        icon: const Icon(Icons.edit_outlined),
                        label: Text(pickLang(lang, en: 'Change request', ta: 'கோரிக்கையை மாற்று', hi: 'अनुरोध बदलें')),
                      ),
                    ],
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
