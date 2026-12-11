import 'dart:math' as math;

import 'package:flutter/material.dart';

import 'design_tokens.dart';
import 'saarthi_fonts.dart';

/// Shared pieces of the warm light look (UI makeover): the flower mark, the Saarthi wordmark,
/// the leaf sprig, the landscape footer, list tiles and soft cards. Decorative art is drawn in
/// code (no image assets) and hidden from TalkBack.

/// Warm serif for the wordmark and greetings. The phone's serif face; the bundled Noto fonts
/// cover Tamil / Devanagari and stand in when no serif face exists.
const kSerifFamily = 'serif';
const kSerifFallback = [SaarthiFonts.latin, ...SaarthiFonts.fallback];

/// Label style for the big pill buttons (names the bundled family, as theme overrides must).
const kBigButtonText = TextStyle(
  fontFamily: SaarthiFonts.latin,
  fontFamilyFallback: SaarthiFonts.fallback,
  fontSize: 22,
  fontWeight: FontWeight.w700,
);

const _petalDeep = Color(0xFFE07B3C);
const _petalLight = Color(0xFFF7B661);
const _leafGreen = Color(0xFFB9C97A);
const _leafDeep = Color(0xFF9DB35E);

/// Eight-petal flower mark.
class SaarthiFlower extends StatelessWidget {
  const SaarthiFlower({super.key, this.size = 40});

  final double size;

  @override
  Widget build(BuildContext context) => ExcludeSemantics(
        child: SizedBox.square(dimension: size, child: CustomPaint(painter: _FlowerPainter())),
      );
}

class _FlowerPainter extends CustomPainter {
  @override
  void paint(Canvas canvas, Size size) {
    final c = size.center(Offset.zero);
    final r = size.shortestSide / 2;
    // Light petals first, deep petals on top, so they read as eight distinct petals.
    for (final i in [1, 3, 5, 7, 0, 2, 4, 6]) {
      final paint = Paint()..color = i.isEven ? _petalDeep : _petalLight;
      canvas.save();
      canvas.translate(c.dx, c.dy);
      canvas.rotate(i * math.pi / 4);
      canvas.drawOval(Rect.fromCenter(center: Offset(0, -r * 0.52), width: r * 0.42, height: r * 0.84), paint);
      canvas.restore();
    }
    canvas.drawCircle(c, r * 0.12, Paint()..color = _petalLight);
  }

  @override
  bool shouldRepaint(_FlowerPainter oldDelegate) => false;
}

/// Flower + "Saarthi" in a warm serif.
class SaarthiWordmark extends StatelessWidget {
  const SaarthiWordmark({super.key, this.size = 30, this.label = 'Saarthi'});

  final double size;
  final String label;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        SaarthiFlower(size: size * 1.35),
        SizedBox(width: size * 0.25),
        Flexible(
          child: Text(
            label,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: TextStyle(
                fontFamily: kSerifFamily,
                fontFamilyFallback: kSerifFallback,
                fontSize: size,
                fontWeight: FontWeight.w700,
                color: p.ink,
                height: 1.1),
          ),
        ),
      ],
    );
  }
}

/// Leaf sprig used in the top-right corner of most screens.
class LeafSprig extends StatelessWidget {
  const LeafSprig({super.key, this.width = 90, this.height = 110});

  final double width, height;

  @override
  Widget build(BuildContext context) => IgnorePointer(
        child: ExcludeSemantics(
          child: SizedBox(width: width, height: height, child: CustomPaint(painter: _LeafPainter())),
        ),
      );
}

class _LeafPainter extends CustomPainter {
  @override
  void paint(Canvas canvas, Size size) {
    final stem = Paint()
      ..color = _leafDeep
      ..style = PaintingStyle.stroke
      ..strokeWidth = 2.5
      ..strokeCap = StrokeCap.round;
    final path = Path()
      ..moveTo(size.width, size.height * 0.55)
      ..quadraticBezierTo(size.width * 0.6, size.height * 0.45, size.width * 0.15, size.height * 0.62);
    canvas.drawPath(path, stem);
    void leaf(Offset at, double angle, double len, Color color) {
      canvas.save();
      canvas.translate(at.dx, at.dy);
      canvas.rotate(angle);
      final leafPath = Path()
        ..moveTo(0, 0)
        ..quadraticBezierTo(len * 0.5, -len * 0.32, len, 0)
        ..quadraticBezierTo(len * 0.5, len * 0.32, 0, 0);
      canvas.drawPath(leafPath, Paint()..color = color);
      canvas.restore();
    }

    leaf(Offset(size.width * 0.72, size.height * 0.48), -2.0, size.width * 0.5, _leafGreen);
    leaf(Offset(size.width * 0.5, size.height * 0.5), -2.4, size.width * 0.45, _leafDeep.withValues(alpha: 0.8));
    leaf(Offset(size.width * 0.35, size.height * 0.56), 2.6, size.width * 0.42, _leafGreen);
    leaf(Offset(size.width * 0.62, size.height * 0.5), 1.9, size.width * 0.4, _leafGreen.withValues(alpha: 0.85));
    leaf(Offset(size.width * 0.95, size.height * 0.56), -1.6, size.width * 0.5, _leafGreen);
  }

  @override
  bool shouldRepaint(_LeafPainter oldDelegate) => false;
}

/// Soft hills, a tree and a small house: the footer seen on every mockup screen.
class LandscapeFooter extends StatelessWidget {
  const LandscapeFooter({super.key, this.height = 130});

  final double height;

  @override
  Widget build(BuildContext context) => IgnorePointer(
        child: ExcludeSemantics(
          child: SizedBox(height: height, width: double.infinity, child: CustomPaint(painter: _LandscapePainter())),
        ),
      );
}

class _LandscapePainter extends CustomPainter {
  @override
  void paint(Canvas canvas, Size size) {
    final w = size.width, h = size.height;
    Path hill(double y0, double cx1, double cy1, double mx, double my, double cx2, double cy2, double y1) => Path()
      ..moveTo(0, h * y0)
      ..quadraticBezierTo(w * cx1, h * cy1, w * mx, h * my)
      ..quadraticBezierTo(w * cx2, h * cy2, w, h * y1)
      ..lineTo(w, h)
      ..lineTo(0, h)
      ..close();
    canvas.drawPath(hill(0.45, 0.2, 0.2, 0.45, 0.42, 0.7, 0.15, 0.35), Paint()..color = const Color(0xFFF8E3CC));
    canvas.drawPath(hill(0.7, 0.3, 0.5, 0.6, 0.68, 0.85, 0.55, 0.62), Paint()..color = const Color(0xFFF3D2B0));
    canvas.drawPath(hill(0.86, 0.25, 0.8, 0.5, 0.82, 0.75, 0.84, 0.86), Paint()..color = const Color(0xFFD9DE9A));

    final bush = Paint()..color = const Color(0xFFB9C97A);
    for (final b in [Offset(w * 0.55, h * 0.88), Offset(w * 0.62, h * 0.86), Offset(w * 0.93, h * 0.88)]) {
      canvas.drawCircle(b, h * 0.09, bush);
    }

    // Tree on the left.
    final tx = w * 0.16;
    canvas.drawLine(
      Offset(tx, h * 0.9),
      Offset(tx, h * 0.55),
      Paint()
        ..color = const Color(0xFFA9774F)
        ..strokeWidth = 4
        ..strokeCap = StrokeCap.round,
    );
    final crown = Paint()..color = const Color(0xFFA8BD68);
    canvas.drawCircle(Offset(tx, h * 0.45), h * 0.17, crown);
    canvas.drawCircle(Offset(tx - h * 0.13, h * 0.55), h * 0.12, crown);
    canvas.drawCircle(Offset(tx + h * 0.13, h * 0.55), h * 0.12, crown);

    // House on the right.
    final hx = w * 0.72, hy = h * 0.5, hw = w * 0.17, hh = h * 0.36;
    canvas.drawRect(Rect.fromLTWH(hx, hy, hw, hh), Paint()..color = const Color(0xFFFFF7EE));
    final roof = Path()
      ..moveTo(hx - hw * 0.12, hy + 2)
      ..lineTo(hx + hw * 0.2, hy - hh * 0.5)
      ..lineTo(hx + hw * 0.95, hy - hh * 0.5)
      ..lineTo(hx + hw * 1.12, hy + 2)
      ..close();
    canvas.drawPath(roof, Paint()..color = const Color(0xFFD4774A));
    canvas.drawRect(
        Rect.fromLTWH(hx + hw * 0.72, hy - hh * 0.72, hw * 0.1, hh * 0.3), Paint()..color = const Color(0xFFB65E37));
    final window = Paint()..color = const Color(0xFFB07A55);
    canvas.drawRect(Rect.fromLTWH(hx + hw * 0.15, hy + hh * 0.3, hw * 0.18, hh * 0.25), window);
    canvas.drawRect(Rect.fromLTWH(hx + hw * 0.62, hy + hh * 0.3, hw * 0.18, hh * 0.25), window);
  }

  @override
  bool shouldRepaint(_LandscapePainter oldDelegate) => false;
}

/// Page header: optional back arrow, wordmark, leaf sprig and optional trailing buttons.
class SaarthiHeader extends StatelessWidget {
  const SaarthiHeader({super.key, this.onBack, this.backTooltip = 'Back', this.trailing = const []});

  final VoidCallback? onBack;
  final String backTooltip;
  final List<Widget> trailing;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    final centred = onBack != null;
    return SizedBox(
      height: 72,
      child: Stack(
        clipBehavior: Clip.none,
        children: [
          const Positioned(right: -8, top: -14, child: LeafSprig(width: 80, height: 96)),
          Row(
            children: [
              if (centred)
                IconButton(
                  icon: Icon(Icons.arrow_back_rounded, color: p.ink, size: 30),
                  tooltip: backTooltip,
                  onPressed: onBack,
                )
              else
                const SizedBox(width: SaarthiSpace.xs),
              Expanded(
                child: Align(
                  alignment: centred ? Alignment.center : Alignment.centerLeft,
                  child: const SaarthiWordmark(size: 28),
                ),
              ),
              if (centred && trailing.isEmpty) const SizedBox(width: SaarthiSize.minTarget),
              ...trailing,
            ],
          ),
        ],
      ),
    );
  }
}

/// Round soft icon button used in headers.
class SoftIconButton extends StatelessWidget {
  const SoftIconButton({super.key, required this.icon, required this.tooltip, required this.onPressed});

  final IconData icon;
  final String tooltip;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: SaarthiSpace.xs),
      child: IconButton(
        icon: Icon(icon, color: p.ink, size: 26),
        tooltip: tooltip,
        onPressed: onPressed,
        style: IconButton.styleFrom(backgroundColor: p.card, minimumSize: const Size(52, 52)),
      ),
    );
  }
}

/// Peach rounded square holding an icon.
class IconBadge extends StatelessWidget {
  const IconBadge({super.key, required this.icon, this.size = 56, this.color});

  final IconData icon;
  final double size;
  final Color? color;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    return Container(
      width: size,
      height: size,
      decoration: BoxDecoration(color: p.card, borderRadius: BorderRadius.circular(size * 0.3)),
      child: Icon(icon, color: color ?? p.primary, size: size * 0.52),
    );
  }
}

/// White card with a soft warm shadow.
BoxDecoration softCard(SaarthiPalette p, {double radius = SaarthiRadius.card}) => BoxDecoration(
      color: p.surface,
      borderRadius: BorderRadius.circular(radius),
      border: Border.all(color: p.divider),
      boxShadow: [BoxShadow(color: p.ink.withValues(alpha: 0.05), blurRadius: 16, offset: const Offset(0, 6))],
    );

/// Row tile: icon badge, title, subtitle, chevron.
class SaarthiMenuTile extends StatelessWidget {
  const SaarthiMenuTile({
    super.key,
    required this.icon,
    required this.title,
    this.subtitle,
    required this.onTap,
    this.trailing,
    this.semanticsLabel,
  });

  final IconData icon;
  final String title;
  final String? subtitle;
  final VoidCallback onTap;
  final Widget? trailing;
  final String? semanticsLabel;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    return Padding(
      padding: const EdgeInsets.only(bottom: SaarthiSpace.md),
      child: Semantics(
        button: true,
        label: semanticsLabel ?? (subtitle == null ? title : '$title. $subtitle'),
        excludeSemantics: true,
        child: DecoratedBox(
          decoration: softCard(p),
          child: Material(
            color: Colors.transparent,
            child: InkWell(
              borderRadius: BorderRadius.circular(SaarthiRadius.card),
              onTap: onTap,
              child: ConstrainedBox(
                constraints: const BoxConstraints(minHeight: 84),
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: SaarthiSpace.lg, vertical: SaarthiSpace.md),
                  child: Row(
                    children: [
                      IconBadge(icon: icon),
                      const SizedBox(width: SaarthiSpace.lg),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(title,
                                style:
                                    TextStyle(fontSize: SaarthiType.title, fontWeight: SaarthiType.bold, color: p.ink)),
                            if (subtitle != null) ...[
                              const SizedBox(height: 2),
                              Text(subtitle!, style: TextStyle(fontSize: 16, color: p.inkMuted, height: 1.3)),
                            ],
                          ],
                        ),
                      ),
                      const SizedBox(width: SaarthiSpace.sm),
                      trailing ?? Icon(Icons.chevron_right_rounded, color: p.ink, size: 32),
                    ],
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// Pale green reassurance card ("For your safety", "Your information is private").
class SaarthiInfoCard extends StatelessWidget {
  const SaarthiInfoCard({super.key, required this.icon, required this.title, required this.body});

  final IconData icon;
  final String title;
  final String body;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    return Container(
      padding: const EdgeInsets.all(SaarthiSpace.lg),
      decoration: BoxDecoration(
        color: p.successBg,
        borderRadius: BorderRadius.circular(SaarthiRadius.card),
        border: Border.all(color: p.success.withValues(alpha: 0.25)),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Icon(icon, color: p.success, size: 40),
          const SizedBox(width: SaarthiSpace.lg),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(title,
                    style: TextStyle(fontSize: SaarthiType.title, fontWeight: SaarthiType.bold, color: p.success)),
                const SizedBox(height: SaarthiSpace.xs),
                Text(body, style: TextStyle(fontSize: 16, color: p.ink, height: 1.35)),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// Page title + subtitle block in the mockup style.
class SaarthiPageTitle extends StatelessWidget {
  const SaarthiPageTitle({super.key, required this.title, this.subtitle});

  final String title;
  final String? subtitle;

  @override
  Widget build(BuildContext context) {
    final p = SaarthiPalette.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Semantics(
          header: true,
          child: Text(title, style: TextStyle(fontSize: 32, fontWeight: SaarthiType.bold, color: p.ink, height: 1.15)),
        ),
        if (subtitle != null) ...[
          const SizedBox(height: SaarthiSpace.xs),
          Text(subtitle!, style: TextStyle(fontSize: SaarthiType.body, color: p.inkMuted, height: 1.35)),
        ],
      ],
    );
  }
}
