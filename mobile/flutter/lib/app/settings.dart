import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';

/// What the player's buttons and cover swell with (same as Android).
enum PulseSource { bass, drums, voice, highs, all }

/// How the seek bar's bars move.
enum SeekStyle { waveform, spectrum }

enum BackdropMotion { drift, breathe, still }

/// The six backgrounds of the app icon, Bleu nuit first (default).
enum IconBackground {
  night,
  softBlack,
  offWhite,
  powderPink,
  skyBlue,
  gradient,
}

/// The settings page's choices, kept in a small JSON file.
class Settings extends ChangeNotifier {
  Settings(this._file) {
    try {
      final o = jsonDecode(_file.readAsStringSync()) as Map<String, dynamic>;
      pulse = PulseSource.values.byName(o['pulse'] as String? ?? 'bass');
      seek = SeekStyle.values.byName(o['seek'] as String? ?? 'waveform');
      themeTrackId = o['themeTrack'] as String?;
      backdrop = o['backdrop'] as bool? ?? true;
      motion = BackdropMotion.values.byName(o['motion'] as String? ?? 'drift');
      intensity = (o['intensity'] as num?)?.toDouble() ?? 0.22;
      icon = IconBackground.values.byName(o['icon'] as String? ?? 'night');
      networkName = o['name'] as String? ?? 'iPhone';
      receive = o['receive'] as bool? ?? true;
      shareDefault = o['shareDefault'] as String?;
    } catch (_) {
      // First launch: the defaults.
    }
  }

  final File _file;
  PulseSource pulse = PulseSource.bass;
  SeekStyle seek = SeekStyle.waveform;

  /// The track whose colors are fixed as the theme, or null to follow the music.
  String? themeTrackId;
  bool backdrop = true;
  BackdropMotion motion = BackdropMotion.drift;

  /// Opacity of the blurred cover behind the player (Discret 0.22 → Marqué 0.5).
  double intensity = 0.22;
  IconBackground icon = IconBackground.night;
  String networkName = 'iPhone';

  /// "Recevoir des morceaux": Mes appareils (true) or Désactivé.
  bool receive = true;

  /// The device a swipe to the right sends to (its short id): the last one
  /// sent to, or the one picked in Appareils.
  String? shareDefault;

  void update(void Function(Settings s) change) {
    change(this);
    _file.writeAsStringSync(
      jsonEncode({
        'pulse': pulse.name,
        'seek': seek.name,
        'themeTrack': themeTrackId,
        'backdrop': backdrop,
        'motion': motion.name,
        'intensity': intensity,
        'icon': icon.name,
        'name': networkName,
        'receive': receive,
        'shareDefault': shareDefault,
      }),
    );
    notifyListeners();
  }
}
