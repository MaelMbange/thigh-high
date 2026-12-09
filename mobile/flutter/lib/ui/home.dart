import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../app/app_state.dart';
import '../library/playlists.dart';
import '../library/track.dart';
import '../playback/controller.dart';
import 'common.dart';
import 'dialogs.dart';
import 'library_screen.dart';
import 'page.dart';
import 'playlists.dart';
import 'settings_screen.dart';
import 'theme.dart';
import 'track_actions.dart';

/// The first tab, as a bento grid: Favoris, Tout with a mosaic, the two
/// last tracks played, then the playlists two per row and a jam card.
class HomeScreen extends StatelessWidget {
  const HomeScreen({super.key});

  @override
  Widget build(BuildContext context) {
    final app = context.watch<AppState>();
    final p = ThighColors.of(context);
    final recent = app.recent;
    final playlists = app.userPlaylists;
    final library = app.library;
    return IosPage(
      title: 'thigh-high',
      actions: [
        BarButton(
          icon: Icons.podcasts,
          label: 'Diffusion',
          onPressed: () => showSoon(context, 'La diffusion'),
        ),
        BarButton(
          icon: Icons.settings_outlined,
          label: 'Paramètres',
          onPressed: () =>
              Navigator.of(context)
                  .push(iosRoute((_) => const SettingsScreen())),
        ),
      ],
      onRefresh: app.refresh,
      slivers: [
        SliverToBoxAdapter(
          child: LayoutBuilder(
            builder: (context, box) {
              const gap = 10.0;
              final cell = (box.maxWidth - 32 - gap * 3) / 4;
              return Padding(
                padding: const EdgeInsets.fromLTRB(16, 8, 16, 0),
                child: Column(
                  children: [
                    Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        _FavoritesTile(
                          count: app.favorites.tracks(library).length,
                          size: cell * 2 + gap,
                          onTap: () => openFavorites(context),
                        ),
                        const SizedBox(width: gap),
                        Column(
                          children: [
                            _AllTile(
                              count: app.tracks?.length,
                              covers: library.take(4).toList(),
                              width: cell * 2 + gap,
                              height: cell,
                              onTap: () => Navigator.of(context)
                                  .push(iosRoute((_) => const LibraryScreen())),
                            ),
                            const SizedBox(height: gap),
                            Row(
                              children: [
                                for (var i = 0; i < 2; i++) ...[
                                  if (i == 1) const SizedBox(width: gap),
                                  _RecentTile(
                                    track: recent.elementAtOrNull(i),
                                    size: cell,
                                  ),
                                ],
                              ],
                            ),
                          ],
                        ),
                      ],
                    ),
                    Padding(
                      padding: const EdgeInsets.only(top: 6),
                      child: Row(
                        children: [
                          SizedBox(width: cell * 2 + gap * 2),
                          for (var i = 0; i < 2; i++)
                            SizedBox(
                              width: cell + (i == 0 ? gap : 0),
                              child: Padding(
                                padding: const EdgeInsets.only(right: 4),
                                child: Text(
                                  recent.elementAtOrNull(i)?.title ?? '',
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  style: const TextStyle(
                                    fontSize: 11,
                                    color: Shade.info,
                                  ),
                                ),
                              ),
                            ),
                        ],
                      ),
                    ),
                  ],
                ),
              );
            },
          ),
        ),
        SliverToBoxAdapter(
          child: Padding(
            padding: const EdgeInsets.fromLTRB(20, 12, 8, 0),
            child: SizedBox(
              height: 40,
              child: Row(
                children: [
                  Expanded(
                    child: Text(
                      'Playlists',
                      style: Txt.label.copyWith(color: p.primary),
                    ),
                  ),
                  TextButton.icon(
                    onPressed: () => createPlaylist(context),
                    icon: Icon(Icons.add, size: 18, color: p.primary),
                    label: Text(
                      'Nouvelle',
                      style: Txt.label.copyWith(color: p.primary),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
        if (playlists.isEmpty)
          const SliverToBoxAdapter(
            child: Padding(
              padding: EdgeInsets.symmetric(horizontal: 20, vertical: 8),
              child: Text(
                'Crée une playlist pour retrouver tes morceaux ici.',
                style: TextStyle(fontSize: 14, color: Shade.info),
              ),
            ),
          ),
        for (var i = 0; i < playlists.length; i += 2)
          SliverToBoxAdapter(
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 5),
              child: Row(
                children: [
                  Expanded(child: _PlaylistCard(playlists[i])),
                  const SizedBox(width: 10),
                  Expanded(
                    child: i + 1 < playlists.length
                        ? _PlaylistCard(playlists[i + 1])
                        : const SizedBox(),
                  ),
                ],
              ),
            ),
          ),
        SliverToBoxAdapter(
          child: _JamCard(onTap: () => showSoon(context, 'Les jams')),
        ),
      ],
    );
  }
}

class _FavoritesTile extends StatelessWidget {
  const _FavoritesTile({
    required this.count,
    required this.size,
    required this.onTap,
  });

  final int count;
  final double size;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    final on = contentOn(p.primary);
    return GestureDetector(
      onTap: onTap,
      child: Container(
        width: size,
        height: size,
        padding: const EdgeInsets.all(16),
        decoration: BoxDecoration(
          borderRadius: BorderRadius.circular(20),
          gradient: LinearGradient(
            begin: Alignment.topLeft,
            end: Alignment.bottomRight,
            colors: [p.primary, Color.lerp(p.secondary, Colors.black, 0.25)!],
          ),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            Icon(Icons.favorite, size: 28, color: on),
            Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  'Favoris',
                  style: TextStyle(
                    fontSize: 22,
                    fontWeight: FontWeight.w600,
                    color: on,
                  ),
                ),
                const SizedBox(height: 2),
                Text(
                  trackCount(count),
                  style: TextStyle(
                    fontSize: 12,
                    color: on.withValues(alpha: 0.85),
                  ),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

class _AllTile extends StatelessWidget {
  const _AllTile({
    required this.count,
    required this.covers,
    required this.width,
    required this.height,
    required this.onTap,
  });

  final int? count;
  final List<Track> covers;
  final double width;
  final double height;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => GestureDetector(
    onTap: onTap,
    child: Container(
      width: width,
      height: height,
      padding: const EdgeInsets.symmetric(horizontal: 12),
      decoration: BoxDecoration(
        color: Shade.surface,
        borderRadius: BorderRadius.circular(16),
      ),
      child: Row(
        children: [
          PlaylistCover(covers, size: 48, radius: 10),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              mainAxisAlignment: MainAxisAlignment.center,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Text('Tout', style: Txt.label),
                const SizedBox(height: 2),
                Text(count == null ? '' : trackCount(count!), style: Txt.small),
              ],
            ),
          ),
        ],
      ),
    ),
  );
}

class _RecentTile extends StatelessWidget {
  const _RecentTile({required this.track, required this.size});

  final Track? track;
  final double size;

  @override
  Widget build(BuildContext context) {
    final t = track;
    if (t == null) {
      return Container(
        width: size,
        height: size,
        decoration: BoxDecoration(
          color: Shade.surface,
          borderRadius: BorderRadius.circular(16),
        ),
      );
    }
    final app = context.watch<AppState>();
    final playing = app.player.current?.id == t.id && app.player.playing;
    return GestureDetector(
      onTap: () => app.player.playList([t], t, recentSource),
      onLongPress: () => showTrackActions(context, t),
      child: Semantics(
        label: 'Écouter ${t.title}',
        button: true,
        child: SizedBox(
          width: size,
          height: size,
          child: Stack(
            fit: StackFit.expand,
            children: [
              CoverArt(t, size: size, radius: 16),
              if (playing)
                DecoratedBox(
                  decoration: BoxDecoration(
                    color: Colors.black.withValues(alpha: 0.35),
                    borderRadius: BorderRadius.circular(16),
                  ),
                  child: const Center(child: PlayingBars(playing: true)),
                ),
            ],
          ),
        ),
      ),
    );
  }
}

class _PlaylistCard extends StatelessWidget {
  const _PlaylistCard(this.playlist);

  final Playlist playlist;

  @override
  Widget build(BuildContext context) {
    final app = context.watch<AppState>();
    final tracks = playlist.tracks(app.library);
    return GestureDetector(
      onTap: () => openPlaylist(context, playlist),
      onLongPress: () => confirmDeletePlaylist(context, playlist),
      child: Container(
        height: 72,
        padding: const EdgeInsets.only(left: 10, right: 12),
        decoration: BoxDecoration(
          color: Shade.surface,
          borderRadius: BorderRadius.circular(16),
        ),
        child: Row(
          children: [
            PlaylistCover(tracks, size: 52),
            const SizedBox(width: 10),
            Expanded(
              child: Column(
                mainAxisAlignment: MainAxisAlignment.center,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    playlist.name,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: Txt.label.copyWith(color: Shade.text),
                  ),
                  const SizedBox(height: 2),
                  Text(trackCount(tracks.length), style: Txt.small),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _JamCard extends StatelessWidget {
  const _JamCard({required this.onTap});

  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    return GestureDetector(
      onTap: onTap,
      child: Container(
        margin: const EdgeInsets.fromLTRB(16, 10, 16, 0),
        height: 68,
        padding: const EdgeInsets.symmetric(horizontal: 16),
        decoration: BoxDecoration(
          color: p.primary.withValues(alpha: 0.08),
          borderRadius: BorderRadius.circular(16),
        ),
        foregroundDecoration: _DashedBorder(p.primary.withValues(alpha: 0.45)),
        child: Row(
          children: [
            Icon(Icons.groups_outlined, color: p.primary),
            const SizedBox(width: 12),
            const Expanded(
              child: Column(
                mainAxisAlignment: MainAxisAlignment.center,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text('Lancer un jam', style: Txt.label),
                  SizedBox(height: 2),
                  Text('Une file commune avec tes amis', style: Txt.small),
                ],
              ),
            ),
            const Icon(Icons.chevron_right, color: Shade.info),
          ],
        ),
      ),
    );
  }
}

/// A dashed rounded outline (Android's JamCard).
class _DashedBorder extends Decoration {
  const _DashedBorder(this.color);

  final Color color;

  @override
  BoxPainter createBoxPainter([VoidCallback? onChanged]) =>
      _DashedPainter(color);
}

class _DashedPainter extends BoxPainter {
  _DashedPainter(this.color);

  final Color color;

  @override
  void paint(Canvas canvas, Offset offset, ImageConfiguration configuration) {
    final rect = offset & configuration.size!;
    final path = Path()
      ..addRRect(
        RRect.fromRectAndRadius(rect.deflate(0.5), const Radius.circular(16)),
      );
    final paint = Paint()
      ..color = color
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1;
    for (final metric in path.computeMetrics()) {
      for (double d = 0; d < metric.length; d += 18) {
        canvas.drawPath(metric.extractPath(d, d + 10), paint);
      }
    }
  }
}
