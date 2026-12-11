import 'dart:math' as math;

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';

import '../../core/app_language.dart';
import '../../core/design_tokens.dart';
import '../../core/saarthi_ui.dart';

/// Listening screen (U5): large mic orb with pulsing rings, a live waveform from the phone's mic
/// level, "Listening…", a hint, and Cancel. Wording is provider-neutral.
class ListeningView extends StatefulWidget {
  const ListeningView({
    super.key,
    required this.lang,
    required this.level,
    required this.transcribing,
    required this.onCancel,
    required this.onDone,
    this.partial,
  });

  final AppLanguage lang;
  final ValueListenable<double> level;
  final bool transcribing;
  final VoidCallback onCancel;

  /// Live caption of what the user is saying, while streaming speech-to-text works.
  final ValueListenable<String>? partial;

  /// Finish speaking now (the clip is still understood). Hidden while transcribing.
  final VoidCallback onDone;

  @override
  State<ListeningView> createState() => _ListeningViewState();
}

class _ListeningViewState extends State<ListeningView> with SingleTickerProviderStateMixin {
  static const _bars = 28;
  late final AnimationController _pulse = AnimationController(vsync: this, duration: SaarthiMotion.pulse);
  final List<double> _levels = List<double>.filled(_bars, 0, growable: true);

  @override
  void initState() {
    super.initState();
    widget.level.addListener(_onLevel);
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (SaarthiMotion.reduced(context)) {
      _pulse.stop();
    } else if (!_pulse.isAnimating) {
      _pulse.repeat();
    }
  }

  @override
  void didUpdateWidget(covariant ListeningView old) {
    super.didUpdateWidget(old);
    if (old.level != widget.level) {
      old.level.removeListener(_onLevel);
      widget.level.addListener(_onLevel);
    }
  }

  void _onLevel() {
    setState(() {
      _levels.add(widget.level.value.clamp(0.0, 1.0));
      if (_levels.length > _bars) _levels.removeAt(0);
    });
  }

  @override
  void dispose() {
    widget.level.removeListener(_onLevel);
    _pulse.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    final lang = widget.lang;
    final reduced = SaarthiMotion.reduced(context);
    final title = widget.transcribing
        ? pickLang(lang, en: 'Understanding…', ta: 'புரிந்துகொள்கிறேன்…', hi: 'समझ रहा हूँ…')
        : pickLang(lang, en: 'Listening…', ta: 'கேட்கிறேன்…', hi: 'सुन रहा हूँ…');

    return SafeArea(
      child: LayoutBuilder(
        builder: (context, box) {
          // Short screens (or very large text) drop the decoration so the buttons stay on screen.
          final compact = box.maxHeight < 760;
          final orb = compact ? 180.0 : 240.0;
          return SingleChildScrollView(
            child: ConstrainedBox(
              constraints: BoxConstraints(minHeight: box.maxHeight),
              child: Stack(
                children: [
                  const Positioned(right: -6, top: -10, child: LeafSprig()),
                  Padding(
                    padding: const EdgeInsets.fromLTRB(SaarthiSpace.xl, SaarthiSpace.md, SaarthiSpace.xl, 0),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        if (!compact) ...[
                          const Align(alignment: Alignment.centerLeft, child: SaarthiWordmark(size: 28)),
                          const SizedBox(height: SaarthiSpace.xl),
                        ],
                        Text(
                          title,
                          style: const TextStyle(fontSize: 34, fontWeight: FontWeight.w700),
                          textAlign: TextAlign.center,
                        ),
                        const SizedBox(height: SaarthiSpace.lg),
                        Center(
                          child: Semantics(
                            label: title,
                            liveRegion: true,
                            child: SizedBox(
                              key: const Key('listening_orb'),
                              width: orb,
                              height: orb,
                              child: AnimatedBuilder(
                                animation: _pulse,
                                builder: (context, _) => CustomPaint(
                                  painter: _OrbRingsPainter(
                                    t: reduced ? 0.0 : _pulse.value,
                                    level: _levels.last,
                                    ring: p.accent,
                                  ),
                                  child: Center(
                                    child: Container(
                                      width: orb * 0.58,
                                      height: orb * 0.58,
                                      decoration: BoxDecoration(
                                        shape: BoxShape.circle,
                                        color: p.primary,
                                        boxShadow: [BoxShadow(color: p.accent.withValues(alpha: 0.45), blurRadius: 32)],
                                      ),
                                      child: Icon(Icons.mic_none_rounded, size: 72, color: p.onPrimary),
                                    ),
                                  ),
                                ),
                              ),
                            ),
                          ),
                        ),
                        const SizedBox(height: SaarthiSpace.md),
                        ExcludeSemantics(
                          child: Center(
                            child: SizedBox(
                              height: 64,
                              width: 260,
                              child: CustomPaint(
                                key: const Key('listening_waveform'),
                                painter: WaveformPainter(levels: List.unmodifiable(_levels), color: p.primary),
                              ),
                            ),
                          ),
                        ),
                        const SizedBox(height: SaarthiSpace.lg),
                        Container(
                          padding: const EdgeInsets.all(SaarthiSpace.lg),
                          decoration: softCard(p),
                          child: ValueListenableBuilder<String>(
                            valueListenable: widget.partial ?? _noPartial,
                            builder: (context, heard, _) => heard.isEmpty
                                ? Column(
                                    crossAxisAlignment: CrossAxisAlignment.stretch,
                                    children: [
                                      Row(
                                        children: [
                                          const SaarthiFlower(size: 28),
                                          const SizedBox(width: SaarthiSpace.sm),
                                          Expanded(
                                            child: Text(
                                              pickLang(lang,
                                                  en: 'Say it in your language…',
                                                  ta: 'உங்கள் மொழியில் சொல்லுங்கள்…',
                                                  hi: 'अपनी भाषा में बोलिए…'),
                                              style:
                                                  TextStyle(fontSize: 20, fontWeight: SaarthiType.bold, color: p.ink),
                                            ),
                                          ),
                                        ],
                                      ),
                                      if (!compact) const SizedBox(height: SaarthiSpace.md),
                                      if (!compact)
                                        Wrap(
                                          alignment: WrapAlignment.center,
                                          spacing: SaarthiSpace.sm,
                                          runSpacing: SaarthiSpace.sm,
                                          children: [
                                            for (final ex in _examples(lang)) _ExampleChip(text: ex),
                                          ],
                                        ),
                                    ],
                                  )
                                : Semantics(
                                    liveRegion: true,
                                    child: Text(
                                      '“$heard”',
                                      key: const Key('listening_partial'),
                                      style: TextStyle(fontSize: 22, color: p.ink, fontWeight: SaarthiType.bold),
                                      textAlign: TextAlign.center,
                                    ),
                                  ),
                          ),
                        ),
                        const SizedBox(height: SaarthiSpace.lg),
                        if (!widget.transcribing)
                          FilledButton.icon(
                            key: const Key('voice_done_button'),
                            onPressed: widget.onDone,
                            style:
                                FilledButton.styleFrom(minimumSize: const Size.fromHeight(SaarthiSize.primaryButton)),
                            icon: const Icon(Icons.check_rounded),
                            label: Text(pickLang(lang, en: "I'm done speaking", ta: 'பேசி முடித்தேன்', hi: 'बोल चुका')),
                          ),
                        const SizedBox(height: SaarthiSpace.md),
                        Center(
                          child: TextButton.icon(
                            key: const Key('listening_cancel'),
                            onPressed: widget.onCancel,
                            style: TextButton.styleFrom(
                              backgroundColor: p.card,
                              foregroundColor: p.ink,
                              minimumSize: const Size(240, SaarthiSize.primaryButton),
                              shape: const StadiumBorder(),
                            ),
                            icon: Icon(Icons.stop_rounded, color: p.ink),
                            label: Text(
                                pickLang(lang, en: 'Stop listening', ta: 'கேட்பதை நிறுத்து', hi: 'सुनना बंद करें')),
                          ),
                        ),
                        if (!compact) const LandscapeFooter(height: 100) else const SizedBox(height: SaarthiSpace.lg),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          );
        },
      ),
    );
  }

  static List<String> _examples(AppLanguage lang) => [
        pickLang(lang,
            en: '“Help me turn on Wi-Fi”', ta: '“Wi-Fi இயக்க உதவுங்கள்”', hi: '“Wi-Fi चालू करने में मदद करें”'),
        pickLang(lang, en: '“Open WhatsApp”', ta: '“WhatsApp திற”', hi: '“WhatsApp खोलो”'),
        pickLang(lang,
            en: '“Remind me to take medicine”', ta: '“மருந்து எடுக்க நினைவூட்டு”', hi: '“दवा लेने की याद दिलाओ”'),
      ];
}

class _ExampleChip extends StatelessWidget {
  const _ExampleChip({required this.text});

  final String text;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: SaarthiSpace.md, vertical: SaarthiSpace.sm),
      decoration: ShapeDecoration(color: p.card, shape: const StadiumBorder()),
      child: Text(text, style: TextStyle(fontSize: 16, color: p.ink)),
    );
  }
}

/// Three expanding amber rings; their reach grows with the live level.
class _OrbRingsPainter extends CustomPainter {
  _OrbRingsPainter({required this.t, required this.level, required this.ring});

  final double t;
  final double level;
  final Color ring;

  @override
  void paint(Canvas canvas, Size size) {
    final c = size.center(Offset.zero);
    const inner = 64.0;
    final reach = (size.shortestSide / 2 - inner) * (0.55 + 0.45 * level);
    for (var i = 0; i < 3; i++) {
      final phase = (t + i / 3) % 1.0;
      final r = inner + reach * (t == 0 ? (i + 1) / 3 : phase);
      final alpha = t == 0 ? 0.25 / (i + 1) : (1 - phase) * 0.45;
      canvas.drawCircle(
        c,
        r,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 4
          ..color = ring.withValues(alpha: alpha),
      );
    }
  }

  @override
  bool shouldRepaint(_OrbRingsPainter old) => old.t != t || old.level != level || old.ring != ring;
}

/// Bars for the most recent mic levels, newest on the right.
class WaveformPainter extends CustomPainter {
  WaveformPainter({required this.levels, required this.color});

  final List<double> levels;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    if (levels.isEmpty) return;
    final step = size.width / levels.length;
    final paint = Paint()
      ..color = color
      ..strokeCap = StrokeCap.round
      ..strokeWidth = math.max(3, step * 0.5);
    for (var i = 0; i < levels.length; i++) {
      final h = math.max(4.0, levels[i] * size.height);
      final x = step * (i + 0.5);
      canvas.drawLine(Offset(x, (size.height - h) / 2), Offset(x, (size.height + h) / 2), paint);
    }
  }

  @override
  bool shouldRepaint(WaveformPainter old) => old.levels != levels || old.color != color;
}

final ValueNotifier<String> _noPartial = ValueNotifier<String>('');
