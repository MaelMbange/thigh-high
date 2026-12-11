import 'dart:math';

import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../app/app_state.dart';
import '../app/covers.dart';
import '../library/track.dart';
import 'theme.dart';

String formatDuration(Duration? d) {
  if (d == null) return '';
  final s = d.inSeconds;
  return '${s ~/ 60}:${(s % 60).toString().padLeft(2, '0')}';
}

String trackCount(int n) => n == 1 ? '1 morceau' : '$n morceaux';

/// A track's cover, read on demand; a note on a dark tile while it has none.
class CoverArt extends StatelessWidget {
  const CoverArt(this.track, {super.key, this.size, this.radius = 8});

  final Track? track;
  final double? size;
  final double radius;

  @override
  Widget build(BuildContext context) {
    final t = track;
    final covers = context.read<AppState>().covers;
    final placeholder = _Placeholder(size: size, radius: radius);
    if (t == null) return placeholder;
    final ready = covers.peek(t.path);
    Widget draw(Cover? c) => c?.image == null
        ? placeholder
        : ClipRRect(
            borderRadius: BorderRadius.circular(radius),
            child: Image(
              image: c!.image!,
              width: size,
              height: size,
              fit: BoxFit.cover,
              gaplessPlayback: true,
            ),
          );
    if (ready != null) return draw(ready);
    return FutureBuilder<Cover>(
      future: covers.of(t.path),
      builder: (context, snap) => draw(snap.data),
    );
  }
}

class _Placeholder extends StatelessWidget {
  const _Placeholder({this.size, required this.radius});

  final double? size;
  final double radius;

  @override
  Widget build(BuildContext context) => Container(
    width: size,
    height: size,
    decoration: BoxDecoration(
      color: Shade.surfaceHigh,
      borderRadius: BorderRadius.circular(radius),
    ),
    child: Icon(
      Icons.music_note,
      size: size == null ? 48 : size! * 0.45,
      color: ThighColors.of(context).primary.withValues(alpha: 0.8),
    ),
  );
}

/// Up to four covers in a 2×2 mosaic (one fills the tile).
class PlaylistCover extends StatelessWidget {
  const PlaylistCover(
    this.tracks, {
    super.key,
    required this.size,
    this.radius = 12,
  });

  final List<Track> tracks;
  final double size;
  final double radius;

  @override
  Widget build(BuildContext context) {
    if (tracks.length < 4) {
      return CoverArt(tracks.firstOrNull, size: size, radius: radius);
    }
    final half = size / 2;
    return ClipRRect(
      borderRadius: BorderRadius.circular(radius),
      child: SizedBox(
        width: size,
        height: size,
        child: Wrap(
          children: [
            for (final t in tracks.take(4)) CoverArt(t, size: half, radius: 0),
          ],
        ),
      ),
    );
  }
}

/// Five bars bouncing over the cover of the track playing.
class PlayingBars extends StatefulWidget {
  const PlayingBars({
    super.key,
    required this.playing,
    this.color = Colors.white,
  });

  final bool playing;
  final Color color;

  @override
  State<PlayingBars> createState() => _PlayingBarsState();
}

class _PlayingBarsState extends State<PlayingBars>
    with SingleTickerProviderStateMixin {
  late final _c = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 800),
  );

  @override
  void initState() {
    super.initState();
    if (widget.playing) _c.repeat();
  }

  @override
  void didUpdateWidget(PlayingBars old) {
    super.didUpdateWidget(old);
    if (widget.playing && !_c.isAnimating) _c.repeat();
    if (!widget.playing) _c.stop();
  }

  @override
  void dispose() {
    _c.dispose();
    super.dispose();
  }

  static const _heights = [6.0, 12.0, 20.0, 12.0, 6.0];
  static const _phases = [0.0, 0.44, 0.88, 0.25, 0.62];

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: _c,
    builder: (context, _) => Row(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.end,
      children: [
        for (var i = 0; i < 5; i++)
          Container(
            margin: const EdgeInsets.symmetric(horizontal: 1),
            width: 2,
            height:
                _heights[i] *
                (0.3 +
                    0.7 * (0.5 + 0.5 * sin(2 * pi * (_c.value + _phases[i])))),
            color: widget.color,
          ),
      ],
    ),
  );
}

/// A track in a list: cover 48, title, "artist · genre" in their colors,
/// duration and a ⋮ button. The one playing is a tinted card with bars.
class TrackRow extends StatelessWidget {
  const TrackRow({
    super.key,
    required this.track,
    required this.onTap,
    required this.onActions,
    this.onLongPress,
    this.selected,
  });

  final Track track;
  final VoidCallback onTap;
  final VoidCallback onActions;

  /// Long press: starts the selection where the list has one, else the
  /// actions.
  final VoidCallback? onLongPress;

  /// In selection mode: whether the track is checked (null: not selecting).
  final bool? selected;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    final player = context.watch<AppState>().player;
    final selecting = selected != null;
    final current = !selecting && player.current?.id == track.id;
    final row = Row(
      children: [
        SizedBox(
          width: 48,
          height: 48,
          child: Stack(
            fit: StackFit.expand,
            children: [
              CoverArt(track, size: 48),
              if (current)
                DecoratedBox(
                  decoration: BoxDecoration(
                    color: Colors.black.withValues(alpha: 0.35),
                    borderRadius: BorderRadius.circular(8),
                  ),
                  child: Center(child: PlayingBars(playing: player.playing)),
                ),
            ],
          ),
        ),
        Expanded(
          child: Padding(
            padding: const EdgeInsets.only(left: 12),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                Text(
                  track.title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(
                    fontSize: 16,
                    color: current ? p.primary : Shade.text,
                    fontWeight: current ? FontWeight.w500 : FontWeight.w400,
                  ),
                ),
                const SizedBox(height: 2),
                Text.rich(
                  TextSpan(
                    children: [
                      TextSpan(
                        text: track.artist ?? 'Artiste inconnu',
                        style: TextStyle(color: p.secondary),
                      ),
                      if (track.genre != null) ...[
                        const TextSpan(
                          text: ' · ',
                          style: TextStyle(color: Shade.info),
                        ),
                        TextSpan(
                          text: track.genre,
                          style: TextStyle(color: p.tertiary),
                        ),
                      ],
                    ],
                  ),
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(fontSize: 14),
                ),
              ],
            ),
          ),
        ),
        if (selecting) ...[
          Icon(
            selected! ? Icons.check_circle : Icons.radio_button_unchecked,
            color: selected! ? p.primary : Shade.outline,
            semanticLabel: selected! ? 'Sélectionné' : 'Non sélectionné',
          ),
          const SizedBox(width: 12),
        ] else ...[
          Text(
            formatDuration(track.duration),
            style: TextStyle(
              fontSize: 12,
              color: current ? p.primary : Shade.info,
            ),
          ),
          SizedBox(
            width: 40,
            height: 40,
            child: CupertinoButton(
              padding: EdgeInsets.zero,
              onPressed: onActions,
              child: Icon(
                Icons.more_vert,
                size: 22,
                color: Shade.info,
                semanticLabel: 'Actions pour ${track.title}',
              ),
            ),
          ),
        ],
      ],
    );
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: onTap,
      onLongPress: selecting ? null : (onLongPress ?? onActions),
      child: current
          ? Container(
              height: 64,
              margin: const EdgeInsets.symmetric(horizontal: 8),
              padding: const EdgeInsets.only(left: 8, right: 4),
              decoration: BoxDecoration(
                color: p.primary.withValues(alpha: 0.13),
                borderRadius: BorderRadius.circular(14),
                border: Border.all(color: p.primary.withValues(alpha: 0.22)),
              ),
              child: row,
            )
          : Container(
              height: 64,
              color: selected == true
                  ? p.primary.withValues(alpha: 0.10)
                  : null,
              padding: const EdgeInsets.only(left: 16, right: 4),
              child: row,
            ),
    );
  }
}

/// A pill button: Lecture (filled primary), Aléatoire (tonal).
class PillButton extends StatelessWidget {
  const PillButton({
    super.key,
    required this.icon,
    required this.label,
    required this.onPressed,
    this.filled = false,
  });

  final IconData icon;
  final String label;
  final VoidCallback? onPressed;
  final bool filled;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    final background = filled ? p.primary : p.primary.withValues(alpha: 0.25);
    final foreground = filled ? contentOn(p.primary) : Colors.white;
    final button = GestureDetector(
      onTap: onPressed,
      child: Container(
        height: 40,
        padding: const EdgeInsets.symmetric(horizontal: 16),
        decoration: BoxDecoration(
          color: background,
          borderRadius: BorderRadius.circular(20),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(icon, size: 20, color: foreground),
            const SizedBox(width: 8),
            Flexible(
              child: Text(
                label,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w500,
                  color: foreground,
                ),
              ),
            ),
          ],
        ),
      ),
    );
    // Greyed out when it can't be used.
    return onPressed == null ? Opacity(opacity: 0.45, child: button) : button;
  }
}

/// An icon button of the iOS navigation bar.
class BarButton extends StatelessWidget {
  const BarButton({
    super.key,
    required this.icon,
    required this.label,
    required this.onPressed,
    this.color,
  });

  final IconData icon;
  final String label;
  final VoidCallback onPressed;
  final Color? color;

  @override
  Widget build(BuildContext context) => SizedBox(
    width: 44,
    height: 44,
    child: CupertinoButton(
      padding: EdgeInsets.zero,
      onPressed: onPressed,
      child: Icon(
        icon,
        size: 24,
        color: color ?? Shade.text,
        semanticLabel: label,
      ),
    ),
  );
}
