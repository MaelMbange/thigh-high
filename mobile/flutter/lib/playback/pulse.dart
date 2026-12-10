import 'dart:math';

import '../app/settings.dart';

/// Turns the audio heard into a level from 0 to 1, following [source]: the
/// Android app's PulseDetector, line for line. Fed one window per frame;
/// loud and quiet tracks both move, the level being compared with the
/// recent peak.
class PulseDetector {
  PulseDetector(this.source);

  final PulseSource source;
  static const _minPeak = 0.02;

  double _low = 0;
  double _high = 0;
  double _lastSample = 0;
  double _peak = _minPeak;
  double _smoothed = 0;
  double _lowAverage = 0;
  double _highAverage = 0;

  double level(List<double> window, bool playing, int sampleRate) {
    if (!playing || window.isEmpty) {
      // The reference peak eases down too, so playback resumes at full swing.
      _peak = max(_peak * 0.995, _minPeak);
      _smoothed *= 0.85;
      return _smoothed;
    }
    // Each frame's window overlaps the last: the filters start over on it.
    _low = window.first;
    _high = _low;
    _lastSample = _low;
    final rate = sampleRate;
    final target = switch (source) {
      PulseSource.bass => _normalize(
        _rms(window, (x) => _lowPass(x, 150, rate)),
      ),
      PulseSource.voice => _normalize(
        _rms(window, (x) => _bandPass(x, 300, 3000, rate)),
      ),
      PulseSource.highs => _normalize(
        _rms(window, (x) => x - _lowPass(x, 5000, rate)),
      ),
      PulseSource.all => _normalize(_rms(window, (x) => x)),
      PulseSource.drums => _drums(window, rate),
    };
    // Rises at once, falls back smoothly (faster for drums: hits are short).
    final fall = source == PulseSource.drums ? 0.7 : 0.85;
    _smoothed = target > _smoothed
        ? target
        : _smoothed * fall + target * (1 - fall);
    return _smoothed;
  }

  double _rms(List<double> window, double Function(double) filter) {
    var energy = 0.0;
    for (final x in window) {
      final y = filter(x);
      energy += y * y;
    }
    return sqrt(energy / window.length);
  }

  double _normalize(double rms) {
    _peak = max(max(rms, _peak * 0.995), _minPeak);
    final v = (rms / _peak).clamp(0.0, 1.0);
    return v * v;
  }

  double _lowPass(double x, double cutoff, int rate) {
    _low += _alpha(cutoff, rate) * (x - _low);
    return _low;
  }

  double _bandPass(double x, double from, double to, int rate) {
    _high += _alpha(to, rate) * (x - _high);
    _low += _alpha(from, rate) * (_high - _low);
    return _high - _low;
  }

  /// A drum hit is a sudden rise in energy, low (kick) or high (snare,
  /// cymbals), above each band's recent average.
  double _drums(List<double> window, int rate) {
    var lowEnergy = 0.0;
    var highEnergy = 0.0;
    final a = _alpha(150, rate);
    for (final x in window) {
      _low += a * (x - _low);
      final h = x - _lastSample;
      _lastSample = x;
      lowEnergy += _low * _low;
      highEnergy += h * h;
    }
    final lowRms = sqrt(lowEnergy / window.length);
    final highRms = sqrt(highEnergy / window.length);
    final rise =
        max(0.0, lowRms - _lowAverage * 1.2) +
        0.6 * max(0.0, highRms - _highAverage * 1.2);
    _lowAverage = _lowAverage * 0.9 + lowRms * 0.1;
    _highAverage = _highAverage * 0.9 + highRms * 0.1;
    return _normalize(rise);
  }

  static double _alpha(double cutoff, int rate) =>
      1 - exp(-2 * pi * cutoff / rate);
}

/// The recent pulse levels, so a control can follow the beat as it was a
/// few milliseconds ago (the play button first, then outwards).
class BassTrail {
  final _times = List<int>.filled(64, 0);
  final _values = List<double>.filled(64, 0);
  int _count = 0;
  int _head = -1;
  int _now = 0;

  void push(int timeUs, double value) {
    _head = (_head + 1) % _times.length;
    _times[_head] = timeUs;
    _values[_head] = value;
    if (_count < _times.length) _count++;
    _now = timeUs;
  }

  /// The level [delayMs] ago, interpolated between frames.
  double at([int delayMs = 0]) {
    if (_count == 0) return 0;
    final target = _now - delayMs * 1000;
    var i = _head;
    for (var k = 0; k < _count - 1; k++) {
      final prev = (i - 1 + _times.length) % _times.length;
      if (_times[prev] <= target) {
        final span = max(_times[i] - _times[prev], 1);
        final t = ((target - _times[prev]) / span).clamp(0.0, 1.0);
        return _values[prev] + (_values[i] - _values[prev]) * t;
      }
      i = prev;
    }
    return _values[i];
  }
}

/// One level per seek bar, 0 to 1, from the audio heard: each bar follows
/// the loudness of its slice of the waveform (or the spectrum).
class BarLevels {
  BarLevels(this.count);

  final int count;
  late final List<double> _smoothed = List.filled(count, 0);

  List<double> fromWaveform(List<double> window, bool playing) {
    final target = List<double>.filled(count, 0);
    if (window.length >= count) {
      final chunk = window.length ~/ count;
      var loudest = 0.0;
      final rms = List<double>.generate(count, (b) {
        var e = 0.0;
        for (var j = b * chunk; j < (b + 1) * chunk; j++) {
          e += window[j] * window[j];
        }
        final r = sqrt(e / chunk);
        loudest = max(loudest, r);
        return r;
      });
      // Relative to the loudest slice, scaled by the overall level.
      final overall = (loudest / 0.3).clamp(0.0, 1.0);
      for (var b = 0; b < count; b++) {
        target[b] = !playing || loudest == 0
            ? 0
            : (rms[b] / loudest) * (0.35 + 0.65 * overall);
      }
    }
    return _smooth(target);
  }

  List<double> fromSpectrum(List<double> bars, bool playing) => _smooth([
    for (var b = 0; b < count; b++) playing && b < bars.length ? bars[b] : 0.0,
  ]);

  List<double> _smooth(List<double> target) {
    for (var b = 0; b < count; b++) {
      _smoothed[b] = target[b] > _smoothed[b]
          ? target[b]
          : _smoothed[b] * 0.86 + target[b] * 0.14;
    }
    return List.of(_smoothed);
  }
}
