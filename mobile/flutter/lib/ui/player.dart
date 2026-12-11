import 'dart:math';
import 'dart:ui';

import 'package:flutter/scheduler.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../app/app_state.dart';
import '../app/settings.dart';
import '../library/track.dart';
import '../playback/controller.dart';
import '../playback/pulse.dart';
import '../playback/queue.dart';
import 'common.dart';
import 'dialogs.dart';
import 'queue_sheet.dart';
import 'theme.dart';

/// Opens the full player over everything, as an iOS sheet.
void openPlayer(BuildContext context) =>
    Navigator.of(context, rootNavigator: true).push(_PlayerRoute());

class _PlayerRoute extends PageRoute<void> {
  @override
  bool get opaque => false;
  @override
  Color? get barrierColor => Colors.black;
  @override
  String? get barrierLabel => 'Fermer le lecteur';
  @override
  bool get barrierDismissible => false;
  @override
  bool get maintainState => true;
  @override
  Duration get transitionDuration => const Duration(milliseconds: 380);

  @override
  Widget buildPage(context, animation, secondaryAnimation) =>
      const PlayerScreen();

  @override
  Widget buildTransitions(context, animation, secondaryAnimation, child) =>
      SlideTransition(
        position: Tween(begin: const Offset(0, 1), end: Offset.zero).animate(
          CurvedAnimation(
            parent: animation,
            curve: Curves.easeOutCubic,
            reverseCurve: Curves.easeInCubic,
          ),
        ),
        child: child,
      );
}

/// Each weight unit adds this much size at the strongest beat (play = 3).
const _pulsePerUnit = 0.04;
const _coverPulse = 0.6;
// Like a stone dropped in water: the play button first, then outwards.
const _neighborDelayMs = 70;
const _coverDelayMs = 110;
const _outerDelayMs = 140;
const _barCount = 48;
const _seekGain = 3.25;
const _seekReachBars = 6.5;

/// The audio analysis of the frame being drawn, shared by the animations.
class _Beat extends ChangeNotifier {
  _Beat(this.player, this.source, this.style);

  final PlayerController player;
  PulseSource source;
  SeekStyle style;
  late PulseDetector _detector = PulseDetector(source);
  final trail = BassTrail();
  final _bars = BarLevels(_barCount);
  List<double> bars = List.filled(_barCount, 0);

  void configure(PulseSource s, SeekStyle seek) {
    if (s != source) {
      source = s;
      _detector = PulseDetector(s);
    }
    style = seek;
  }

  void frame(Duration now) {
    final playing = player.playing;
    final window = player.waveform(2048);
    final rate = player.sampleRate;
    final tail = window.length > 1024
        ? window.sublist(window.length - 1024)
        : window;
    trail.push(now.inMicroseconds, _detector.level(tail, playing, rate));
    bars = style == SeekStyle.spectrum
        ? _bars.fromSpectrum(player.spectrum(_barCount), playing)
        : _bars.fromWaveform(window, playing);
    notifyListeners();
  }

  double scale(double weight, [int delayMs = 0]) =>
      1 + _pulsePerUnit * weight * trail.at(delayMs);
}

class PlayerScreen extends StatefulWidget {
  const PlayerScreen({super.key});

  @override
  State<PlayerScreen> createState() => _PlayerScreenState();
}

class _PlayerScreenState extends State<PlayerScreen>
    with TickerProviderStateMixin {
  late final AppState _app = context.read<AppState>();
  late final _Beat _beat = _Beat(
    _app.player,
    _app.settings.pulse,
    _app.settings.seek,
  );
  late final Ticker _ticker = createTicker(_beat.frame)..start();
  late final _drift = AnimationController(
    vsync: this,
    duration: const Duration(seconds: 40),
  )..repeat(reverse: true);

  /// The sheet pulled down by the finger (minimizes past a third).
  double _pull = 0;
  late final AnimationController _settle = AnimationController.unbounded(
    vsync: this,
  )..addListener(() => setState(() => _pull = _settle.value));

  @override
  void initState() {
    super.initState();
    _ticker;
  }

  @override
  void dispose() {
    _ticker.dispose();
    _drift.dispose();
    _settle.dispose();
    _beat.dispose();
    super.dispose();
  }

  void _dragUpdate(DragUpdateDetails d) {
    _settle.stop();
    setState(() => _pull = max(0, _pull + d.delta.dy));
  }

  void _dragEnd(DragEndDetails d) {
    final v = d.primaryVelocity ?? 0;
    final height = MediaQuery.sizeOf(context).height;
    if (_pull > height / 4 || v > 900) {
      Navigator.of(context).pop();
      return;
    }
    if (_pull < 8 && v < -500) {
      showQueueSheet(context);
    }
    _settle.value = _pull;
    _settle.animateTo(
      0,
      duration: const Duration(milliseconds: 260),
      curve: Curves.easeOutCubic,
    );
  }

  @override
  Widget build(BuildContext context) {
    final app = context.watch<AppState>();
    final settings = app.settings;
    _beat.configure(settings.pulse, settings.seek);
    final player = app.player;
    final track = player.current;
    final p = ThighColors.of(context);
    final top = MediaQuery.paddingOf(context).top + 10;
    final cover = track == null ? null : app.covers.peek(track.path);
    return Transform.translate(
      offset: Offset(0, _pull),
      child: Padding(
        padding: EdgeInsets.only(top: top),
        child: GestureDetector(
          onVerticalDragUpdate: _dragUpdate,
          onVerticalDragEnd: _dragEnd,
          child: ClipRRect(
            borderRadius: const BorderRadius.vertical(top: Radius.circular(12)),
            child: Material(
              color: Shade.background,
              child: Stack(
                fit: StackFit.expand,
                children: [
                  DecoratedBox(
                    decoration: BoxDecoration(
                      gradient: LinearGradient(
                        begin: Alignment.topCenter,
                        end: Alignment.bottomCenter,
                        colors: [
                          Color.lerp(Shade.background, p.primary, 0.35)!,
                          Shade.background,
                        ],
                      ),
                    ),
                  ),
                  if (settings.backdrop && cover?.image != null)
                    _Backdrop(
                      image: cover!.image!,
                      motion: settings.motion,
                      opacity: settings.intensity,
                      drift: _drift,
                      beat: _beat,
                    ),
                  const DecoratedBox(
                    decoration: BoxDecoration(
                      gradient: LinearGradient(
                        begin: Alignment.topCenter,
                        end: Alignment.bottomCenter,
                        colors: [
                          Color(0x26121212),
                          Color(0x8C121212),
                          Shade.background,
                        ],
                        stops: [0, 0.4, 0.66],
                      ),
                    ),
                  ),
                  if (track == null)
                    const Center(
                      child: Text('Rien en lecture', style: Txt.body),
                    )
                  else
                    SafeArea(
                      top: false,
                      child: _Content(track: track, beat: _beat),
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

/// The blurred cover behind the player, slowly moving.
class _Backdrop extends StatelessWidget {
  const _Backdrop({
    required this.image,
    required this.motion,
    required this.opacity,
    required this.drift,
    required this.beat,
  });

  final ImageProvider image;
  final BackdropMotion motion;
  final double opacity;
  final Animation<double> drift;
  final _Beat beat;

  @override
  Widget build(BuildContext context) {
    final picture = Opacity(
      opacity: opacity,
      child: ImageFiltered(
        imageFilter: ImageFilter.blur(sigmaX: 40, sigmaY: 40),
        child: Image(image: image, fit: BoxFit.cover, gaplessPlayback: true),
      ),
    );
    return Positioned(
      left: -155,
      top: -150,
      width: 700,
      height: 700,
      child: switch (motion) {
        BackdropMotion.still => picture,
        BackdropMotion.drift => AnimatedBuilder(
          animation: drift,
          builder: (context, child) {
            final t = Curves.easeInOut.transform(drift.value);
            return Transform.translate(
              offset: Offset(lerpDouble(-42, 35, t)!, lerpDouble(-28, 21, t)!),
              child: Transform.scale(
                scale: lerpDouble(1.05, 1.12, t)!,
                child: child,
              ),
            );
          },
          child: picture,
        ),
        BackdropMotion.breathe => AnimatedBuilder(
          animation: beat,
          builder: (context, child) => Transform.scale(
            scale: beat.scale(2, _coverDelayMs),
            child: child,
          ),
          child: picture,
        ),
      },
    );
  }
}

class _Content extends StatelessWidget {
  const _Content({required this.track, required this.beat});

  final Track track;
  final _Beat beat;

  @override
  Widget build(BuildContext context) {
    final app = context.watch<AppState>();
    final player = app.player;
    final p = ThighColors.of(context);
    final favorite = app.isFavorite(track);
    final nextIndex = player.queue.nextIndex(user: true);
    final next = nextIndex == null || nextIndex == player.queue.currentIndex
        ? null
        : app.trackById(player.queue.items[nextIndex]);
    return LayoutBuilder(
      builder: (context, box) {
        // The cover gives way on short screens so the controls always fit.
        final coverSize = min(
          box.maxWidth - 32,
          box.maxHeight - 400,
        ).clamp(120.0, 600.0);
        return Padding(
          padding: const EdgeInsets.symmetric(horizontal: 16),
          child: Column(
            children: [
              SizedBox(
                height: 48,
                child: Stack(
                  children: [
                    Align(
                      alignment: Alignment.topCenter,
                      child: Semantics(
                        button: true,
                        label: 'Réduire',
                        child: GestureDetector(
                          onTap: () => Navigator.of(context).pop(),
                          child: SizedBox(
                            width: 88,
                            height: 26,
                            child: Center(
                              child: Container(
                                width: 36,
                                height: 5,
                                decoration: BoxDecoration(
                                  color: const Color(0x73FFFFFF),
                                  borderRadius: BorderRadius.circular(3),
                                ),
                              ),
                            ),
                          ),
                        ),
                      ),
                    ),
                    Align(
                      alignment: Alignment.centerRight,
                      child: Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          IconButton(
                            tooltip: favorite
                                ? 'Retirer des favoris'
                                : 'Ajouter aux favoris',
                            onPressed: () => app.toggleFavorite(track),
                            icon: AnimatedSwitcher(
                              duration: const Duration(milliseconds: 220),
                              transitionBuilder: (c, a) =>
                                  ScaleTransition(scale: a, child: c),
                              child: Icon(
                                favorite
                                    ? Icons.favorite
                                    : Icons.favorite_border,
                                key: ValueKey(favorite),
                                color: favorite ? p.primary : Shade.text,
                              ),
                            ),
                          ),
                          IconButton(
                            tooltip: 'Afficher les paroles',
                            onPressed: () => showSoon(context, 'Les paroles'),
                            icon: const Icon(
                              Icons.lyrics_outlined,
                              color: Shade.text,
                            ),
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 8),
              _SwipeCover(track: track, size: coverSize, beat: beat),
              const SizedBox(height: 16),
              Align(
                alignment: Alignment.centerLeft,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      track.title,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 24,
                        height: 30 / 24,
                        fontWeight: FontWeight.w700,
                        color: Shade.text,
                      ),
                    ),
                    Text(
                      track.artist ?? 'Artiste inconnu',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(
                        fontSize: 16,
                        height: 22 / 16,
                        color: p.secondary,
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 16),
              _SeekBar(beat: beat),
              const SizedBox(height: 8),
              _Controls(beat: beat),
              const SizedBox(height: 18),
              if (next != null)
                _UpNextBubble(
                  title: next.title,
                  onTap: () => showQueueSheet(context),
                ),
            ],
          ),
        );
      },
    );
  }
}

/// The cover: breathes with the beat, follows the finger sideways and
/// changes track when let go far enough.
class _SwipeCover extends StatefulWidget {
  const _SwipeCover({
    required this.track,
    required this.size,
    required this.beat,
  });

  final Track track;
  final double size;
  final _Beat beat;

  @override
  State<_SwipeCover> createState() => _SwipeCoverState();
}

class _SwipeCoverState extends State<_SwipeCover>
    with SingleTickerProviderStateMixin {
  late final _offset = AnimationController.unbounded(vsync: this);

  @override
  void dispose() {
    _offset.dispose();
    super.dispose();
  }

  void _end(DragEndDetails d) {
    final player = context.read<AppState>().player;
    final v = d.primaryVelocity ?? 0;
    final x = _offset.value;
    final far = x.abs() > widget.size / 3 || v.abs() > 700;
    if (far) {
      final direction = (x != 0 ? x : v).sign;
      if (direction < 0) {
        player.next();
      } else {
        player.skipPrevious();
      }
      // Comes back from the other side with the new cover.
      _offset.value = -direction * widget.size * 0.6;
    }
    _offset.animateTo(
      0,
      duration: const Duration(milliseconds: 280),
      curve: Curves.easeOutCubic,
    );
  }

  @override
  Widget build(BuildContext context) => GestureDetector(
    onHorizontalDragUpdate: (d) => _offset.value += d.delta.dx,
    onHorizontalDragEnd: _end,
    child: AnimatedBuilder(
      animation: Listenable.merge([_offset, widget.beat]),
      builder: (context, child) {
        final away = (_offset.value.abs() / widget.size).clamp(0.0, 1.0);
        return Transform.translate(
          offset: Offset(_offset.value, 0),
          child: Opacity(
            opacity: 1 - away * 0.6,
            child: Transform.scale(
              scale: widget.beat.scale(_coverPulse, _coverDelayMs),
              child: child,
            ),
          ),
        );
      },
      child: DecoratedBox(
        decoration: BoxDecoration(
          borderRadius: BorderRadius.circular(16),
          boxShadow: const [
            BoxShadow(
              color: Color(0x73000000),
              blurRadius: 40,
              offset: Offset(0, 18),
            ),
          ],
        ),
        child: CoverArt(widget.track, size: widget.size, radius: 16),
      ),
    ),
  );
}

/// The bars that ripple with the music; tap or drag anywhere to seek.
class _SeekBar extends StatefulWidget {
  const _SeekBar({required this.beat});

  final _Beat beat;

  @override
  State<_SeekBar> createState() => _SeekBarState();
}

class _SeekBarState extends State<_SeekBar> {
  double? _drag;

  @override
  Widget build(BuildContext context) {
    final player = context.watch<AppState>().player;
    final p = ThighColors.of(context);
    final duration = player.duration?.inMilliseconds ?? 0;
    final fraction =
        _drag ??
        (duration > 0
            ? (player.position.inMilliseconds / duration).clamp(0.0, 1.0)
            : 0.0);
    void seekTo(double f) {
      if (duration > 0) {
        player.seek(Duration(milliseconds: (f * duration).round()));
      }
    }

    return LayoutBuilder(
      builder: (context, box) {
        double at(Offset o) => (o.dx / box.maxWidth).clamp(0.0, 1.0);
        return Column(
          children: [
            Semantics(
              slider: true,
              label: 'Position',
              value: formatDuration(player.position),
              child: GestureDetector(
                onTapUp: (d) => seekTo(at(d.localPosition)),
                onHorizontalDragStart: (d) =>
                    setState(() => _drag = at(d.localPosition)),
                onHorizontalDragUpdate: (d) =>
                    setState(() => _drag = at(d.localPosition)),
                onHorizontalDragEnd: (_) {
                  final f = _drag;
                  setState(() => _drag = null);
                  if (f != null) seekTo(f);
                },
                onHorizontalDragCancel: () => setState(() => _drag = null),
                child: SizedBox(
                  height: 72,
                  width: double.infinity,
                  child: CustomPaint(
                    painter: _BarsPainter(widget.beat, fraction, p),
                  ),
                ),
              ),
            ),
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                Text(
                  formatDuration(
                    _drag == null
                        ? player.position
                        : Duration(milliseconds: (_drag! * duration).round()),
                  ),
                  style: Txt.small,
                ),
                Text(formatDuration(player.duration), style: Txt.small),
              ],
            ),
          ],
        );
      },
    );
  }
}

class _BarsPainter extends CustomPainter {
  _BarsPainter(this.beat, this.fraction, this.p) : super(repaint: beat);

  final _Beat beat;
  final double fraction;
  final Palette p;

  @override
  void paint(Canvas canvas, Size size) {
    final bars = beat.bars;
    final n = bars.length;
    final slot = size.width / n;
    final barWidth = slot * 0.62;
    final mid = size.height / 2;
    const minHeight = 3.0;
    const maxHeight = 34.0;
    final ceiling = size.height - 4;
    final playedX = size.width * fraction;
    const sigma = _seekReachBars / 2;
    final paint = Paint();
    for (var i = 0; i < n; i++) {
      final x = i * slot + (slot - barWidth) / 2;
      final d = (x + barWidth / 2 - playedX) / slot;
      final boost = 1 + (_seekGain - 1) * exp(-(d * d) / (2 * sigma * sigma));
      final level = bars[i] * boost;
      final h = min(minHeight + level * (maxHeight - minHeight), ceiling);
      paint.color = x + barWidth / 2 <= playedX
          ? Color.lerp(p.secondary, p.tertiary, min(level, 1))!
          : p.secondary.withValues(alpha: 0.25);
      canvas.drawRRect(
        RRect.fromRectAndRadius(
          Rect.fromLTWH(x, mid - h / 2, barWidth, h),
          Radius.circular(barWidth / 2),
        ),
        paint,
      );
    }
    const radius = 6.0;
    final dot = Offset(playedX.clamp(radius, size.width - radius), mid);
    canvas.drawCircle(dot, radius, Paint()..color = Colors.white);
    canvas.drawCircle(dot, radius * 0.6, Paint()..color = p.tertiary);
  }

  @override
  bool shouldRepaint(_BarsPainter old) =>
      old.fraction != fraction || old.p != p;
}

class _Controls extends StatelessWidget {
  const _Controls({required this.beat});

  final _Beat beat;

  @override
  Widget build(BuildContext context) {
    final player = context.watch<AppState>().player;
    final p = ThighColors.of(context);
    final repeat = player.queue.repeat;
    final shuffle = player.queue.shuffle;
    Widget pulse(double weight, int delay, Widget child) => AnimatedBuilder(
      animation: beat,
      builder: (context, child) =>
          Transform.scale(scale: beat.scale(weight, delay), child: child),
      child: child,
    );
    return Row(
      mainAxisAlignment: MainAxisAlignment.spaceBetween,
      children: [
        pulse(
          0.5,
          _outerDelayMs,
          IconButton(
            tooltip: switch (repeat) {
              Repeat.off => 'Boucle désactivée',
              Repeat.all => 'Boucle sur la file',
              Repeat.one => 'Boucle sur le morceau',
            },
            onPressed: player.cycleRepeat,
            iconSize: 26,
            icon: Icon(
              repeat == Repeat.one ? Icons.repeat_one : Icons.repeat,
              color: repeat == Repeat.off ? Shade.text : p.primary,
            ),
          ),
        ),
        pulse(
          1.5,
          _neighborDelayMs,
          SizedBox(
            width: 56,
            height: 56,
            child: IconButton(
              tooltip: 'Précédent',
              onPressed: player.previous,
              iconSize: 36,
              icon: const Icon(Icons.skip_previous_rounded, color: Shade.text),
            ),
          ),
        ),
        pulse(
          3,
          0,
          Semantics(
            button: true,
            label: player.playing ? 'Pause' : 'Lecture',
            child: GestureDetector(
              onTap: player.togglePlayPause,
              child: Container(
                width: 72,
                height: 72,
                decoration: BoxDecoration(
                  color: p.tertiary,
                  shape: BoxShape.circle,
                ),
                child: Icon(
                  player.playing
                      ? Icons.pause_rounded
                      : Icons.play_arrow_rounded,
                  size: 40,
                  color: contentOn(p.tertiary),
                ),
              ),
            ),
          ),
        ),
        pulse(
          1.5,
          _neighborDelayMs,
          SizedBox(
            width: 56,
            height: 56,
            child: IconButton(
              tooltip: 'Suivant',
              onPressed: player.next,
              iconSize: 36,
              icon: const Icon(Icons.skip_next_rounded, color: Shade.text),
            ),
          ),
        ),
        pulse(
          0.5,
          _outerDelayMs,
          IconButton(
            tooltip: shuffle
                ? 'Lecture aléatoire activée'
                : 'Lecture aléatoire désactivée',
            onPressed: player.toggleShuffle,
            iconSize: 26,
            icon: Icon(Icons.shuffle, color: shuffle ? p.primary : Shade.text),
          ),
        ),
      ],
    );
  }
}

/// "À suivre · title" as a centered bubble (the same in every style of the
/// app, Mael's pick); opens the queue.
class _UpNextBubble extends StatelessWidget {
  const _UpNextBubble({required this.title, required this.onTap});

  final String title;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => Center(
    child: GestureDetector(
      onTap: onTap,
      child: Container(
        height: 40,
        padding: const EdgeInsets.symmetric(horizontal: 18),
        decoration: BoxDecoration(
          color: const Color(0xEB262626),
          borderRadius: BorderRadius.circular(20),
          border: Border.all(color: const Color(0x59EDEDED), width: 1.5),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            const Icon(Icons.queue_music, size: 18, color: Shade.text),
            const SizedBox(width: 8),
            Flexible(
              child: Text(
                'À suivre · $title',
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w700,
                  color: Shade.text,
                ),
              ),
            ),
          ],
        ),
      ),
    ),
  );
}
