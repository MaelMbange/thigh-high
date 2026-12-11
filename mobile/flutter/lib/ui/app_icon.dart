import 'dart:io';

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import '../app/settings.dart';

/// The six icon backgrounds, as on Android (top and bottom colors).
(Color, Color, bool) iconColors(IconBackground b) => switch (b) {
  IconBackground.night => (
    const Color(0xFF1B2340),
    const Color(0xFF0E1426),
    false,
  ),
  IconBackground.softBlack => (
    const Color(0xFF151515),
    const Color(0xFF151515),
    false,
  ),
  IconBackground.offWhite => (
    const Color(0xFFEAE3DA),
    const Color(0xFFEAE3DA),
    false,
  ),
  IconBackground.powderPink => (
    const Color(0xFFF7D9E3),
    const Color(0xFFEFC3D3),
    false,
  ),
  IconBackground.skyBlue => (
    const Color(0xFFBBD5EC),
    const Color(0xFF98BEE2),
    false,
  ),
  IconBackground.gradient => (
    const Color(0xFFF2B6CD),
    const Color(0xFFA9CFF0),
    true,
  ),
};

String iconName(IconBackground b) => switch (b) {
  IconBackground.night => 'Bleu nuit',
  IconBackground.softBlack => 'Noir doux',
  IconBackground.offWhite => 'Blanc cassé',
  IconBackground.powderPink => 'Rose poudré',
  IconBackground.skyBlue => 'Bleu ciel',
  IconBackground.gradient => 'Dégradé',
};

/// The iOS alternate icon of each background (null: the main icon).
String? _iosName(IconBackground b) => switch (b) {
  IconBackground.night => null,
  IconBackground.softBlack => 'IconBlack',
  IconBackground.offWhite => 'IconCream',
  IconBackground.powderPink => 'IconPink',
  IconBackground.skyBlue => 'IconSky',
  IconBackground.gradient => 'IconGradient',
};

const _channel = MethodChannel('thigh_high/app_icon');

/// Switches the home screen icon (iOS asks the user to confirm with a
/// message of its own). Does nothing on other systems.
Future<void> setAppIcon(IconBackground b) async {
  if (!Platform.isIOS) return;
  await _channel.invokeMethod<void>('set', _iosName(b));
}

/// The "C Onde en rayures" icon: seven rounded bars in the colors of
/// pastel striped tights, on the chosen background.
class AppIconPreview extends StatelessWidget {
  const AppIconPreview(this.background, {super.key});

  final IconBackground background;

  @override
  Widget build(BuildContext context) => ClipRRect(
    borderRadius: BorderRadius.circular(14),
    child: CustomPaint(painter: _IconPainter(background), size: Size.infinite),
  );
}

class _IconPainter extends CustomPainter {
  _IconPainter(this.background);

  final IconBackground background;

  // On Android's 108 canvas; the visible part is the middle 72.
  static const _x = [33.0, 40.125, 47.25, 54.375, 61.5, 68.625, 75.75];
  static const _h = [16.5, 30.0, 21.75, 42.0, 26.25, 34.5, 15.0];
  static const _colors = [Color(0xFFF7B2CF), Colors.white, Color(0xFFA8D8F0)];

  @override
  void paint(Canvas canvas, Size size) {
    final (top, bottom, diagonal) = iconColors(background);
    final rect = Offset.zero & size;
    canvas.drawRect(
      rect,
      Paint()
        ..shader = LinearGradient(
          begin: diagonal ? Alignment.topLeft : Alignment.topCenter,
          end: diagonal ? Alignment.bottomRight : Alignment.bottomCenter,
          colors: [top, bottom],
        ).createShader(rect),
    );
    final scale = size.width / 72;
    for (var i = 0; i < _x.length; i++) {
      final cx = (_x[i] - 18) * scale;
      final h = _h[i] * scale;
      canvas.drawRRect(
        RRect.fromRectAndRadius(
          Rect.fromCenter(
            center: Offset(cx, (54 - 18) * scale),
            width: 5.25 * scale,
            height: h,
          ),
          Radius.circular(2.625 * scale),
        ),
        Paint()..color = _colors[i % 3],
      );
    }
  }

  @override
  bool shouldRepaint(_IconPainter old) => old.background != background;
}
