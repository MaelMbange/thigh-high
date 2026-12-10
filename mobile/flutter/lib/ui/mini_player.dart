import 'dart:ui';

import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../app/app_state.dart';
import 'common.dart';
import 'player.dart';
import 'theme.dart';

/// The playing track above the tab bar, on its own blurred cover: tap to
/// open the player, swipe sideways for the previous or next track.
class MiniPlayer extends StatelessWidget {
  const MiniPlayer({super.key});

  @override
  Widget build(BuildContext context) {
    final app = context.watch<AppState>();
    final player = app.player;
    final track = player.current;
    if (track == null) return const SizedBox.shrink();
    final p = ThighColors.of(context);
    final duration = player.duration?.inMilliseconds ?? 0;
    final fraction = duration <= 0
        ? 0.0
        : (player.position.inMilliseconds / duration).clamp(0.0, 1.0);
    final cover = app.covers.peek(track.path);
    return GestureDetector(
      onTap: () => openPlayer(context),
      onVerticalDragEnd: (d) {
        if ((d.primaryVelocity ?? 0) < -300) openPlayer(context);
      },
      onHorizontalDragEnd: (d) {
        final v = d.primaryVelocity ?? 0;
        if (v < -300) player.next();
        if (v > 300) player.skipPrevious();
      },
      child: DecoratedBox(
        decoration: BoxDecoration(
          borderRadius: BorderRadius.circular(16),
          boxShadow: const [
            BoxShadow(
              color: Color(0x80000000),
              blurRadius: 20,
              offset: Offset(0, 6),
            ),
          ],
        ),
        child: ClipRRect(
          borderRadius: BorderRadius.circular(16),
          child: Stack(
            fit: StackFit.expand,
            children: [
              const ColoredBox(color: Shade.surfaceHigh),
              if (cover?.image != null)
                Opacity(
                  opacity: 0.6,
                  child: ImageFiltered(
                    imageFilter: ImageFilter.blur(sigmaX: 24, sigmaY: 24),
                    child: Image(
                      image: cover!.image!,
                      fit: BoxFit.cover,
                      gaplessPlayback: true,
                    ),
                  ),
                ),
              const ColoredBox(color: Color(0x8C181412)),
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 4),
                child: Row(
                  children: [
                    _Chevron(
                      icon: Icons.chevron_left,
                      label: 'Précédent',
                      onTap: player.previous,
                    ),
                    CoverArt(track, size: 44, radius: 8),
                    Expanded(
                      child: Padding(
                        padding: const EdgeInsets.only(left: 10),
                        child: Column(
                          mainAxisAlignment: MainAxisAlignment.center,
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              track.title,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: const TextStyle(
                                fontSize: 15,
                                fontWeight: FontWeight.w600,
                                color: Shade.text,
                              ),
                            ),
                            if (track.artist != null)
                              Padding(
                                padding: const EdgeInsets.only(top: 2),
                                child: Text(
                                  track.artist!,
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  style: TextStyle(
                                    fontSize: 12,
                                    color: p.secondary,
                                  ),
                                ),
                              ),
                          ],
                        ),
                      ),
                    ),
                    SizedBox(
                      width: 48,
                      height: 48,
                      child: IconButton(
                        tooltip: player.playing ? 'Pause' : 'Lecture',
                        onPressed: player.togglePlayPause,
                        icon: Icon(
                          player.playing
                              ? Icons.pause_rounded
                              : Icons.play_arrow_rounded,
                          size: 28,
                          color: Shade.text,
                        ),
                      ),
                    ),
                    _Chevron(
                      icon: Icons.chevron_right,
                      label: 'Suivant',
                      onTap: player.next,
                    ),
                  ],
                ),
              ),
              Positioned(
                left: 12,
                right: 12,
                bottom: 0,
                height: 3,
                child: ColoredBox(
                  color: const Color(0x599A9A9A),
                  child: TweenAnimationBuilder<double>(
                    tween: Tween(end: fraction),
                    duration: Duration(
                      milliseconds: player.playing ? 1000 : 150,
                    ),
                    builder: (context, v, _) => FractionallySizedBox(
                      alignment: Alignment.centerLeft,
                      widthFactor: v,
                      child: ColoredBox(color: p.primary),
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _Chevron extends StatelessWidget {
  const _Chevron({
    required this.icon,
    required this.label,
    required this.onTap,
  });

  final IconData icon;
  final String label;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => Semantics(
    button: true,
    label: label,
    child: GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: onTap,
      child: SizedBox(
        width: 32,
        height: 48,
        child: Icon(icon, size: 22, color: const Color(0xB3EDEDED)),
      ),
    ),
  );
}
