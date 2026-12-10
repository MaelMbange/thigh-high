import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../app/app_state.dart';
import '../library/playlists.dart';
import '../library/search.dart';
import '../library/track.dart';
import '../playback/controller.dart';
import 'common.dart';
import 'dialogs.dart';
import 'page.dart';
import 'pick_tracks.dart';
import 'share.dart';
import 'theme.dart';
import 'track_actions.dart';

void openPlaylist(BuildContext context, Playlist playlist) =>
    Navigator.of(context)
        .push(iosRoute((_) => PlaylistScreen(id: playlist.id)));

void openFavorites(BuildContext context) =>
    Navigator.of(context)
        .push(iosRoute((_) => const PlaylistScreen(id: favoritesId)));

/// The Playlists tab: a grid of mosaics, "Nouvelle playlist" first.
class PlaylistsTab extends StatelessWidget {
  const PlaylistsTab({super.key});

  @override
  Widget build(BuildContext context) {
    final app = context.watch<AppState>();
    final p = ThighColors.of(context);
    final playlists = app.userPlaylists;
    final playingSource = app.player.source;
    return IosPage(
      title: 'Playlists',
      slivers: [
        SliverPadding(
          padding: const EdgeInsets.fromLTRB(16, 8, 16, 0),
          sliver: SliverGrid.count(
            crossAxisCount: 2,
            mainAxisSpacing: 16,
            crossAxisSpacing: 12,
            childAspectRatio: 0.8,
            children: [
              GestureDetector(
                onTap: () => createPlaylist(context),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    AspectRatio(
                      aspectRatio: 1,
                      child: Container(
                        decoration: BoxDecoration(
                          color: p.primary.withValues(alpha: 0.08),
                          borderRadius: BorderRadius.circular(16),
                          border: Border.all(
                            color: p.primary.withValues(alpha: 0.45),
                          ),
                        ),
                        child: Icon(Icons.add, size: 40, color: p.primary),
                      ),
                    ),
                    const SizedBox(height: 8),
                    Text(
                      'Nouvelle playlist',
                      style: Txt.label.copyWith(color: p.primary),
                    ),
                  ],
                ),
              ),
              for (final playlist in playlists)
                _GridItem(
                  playlist: playlist,
                  playing:
                      playingSource == '$playlistSource${playlist.id}' &&
                      app.player.playing,
                ),
            ],
          ),
        ),
      ],
    );
  }
}

class _GridItem extends StatelessWidget {
  const _GridItem({required this.playlist, required this.playing});

  final Playlist playlist;
  final bool playing;

  @override
  Widget build(BuildContext context) {
    final app = context.watch<AppState>();
    final tracks = playlist.tracks(app.library);
    return GestureDetector(
      onTap: () => openPlaylist(context, playlist),
      onLongPress: () => _playlistMenu(context, playlist),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          AspectRatio(
            aspectRatio: 1,
            child: LayoutBuilder(
              builder: (context, box) => Stack(
                fit: StackFit.expand,
                children: [
                  PlaylistCover(tracks, size: box.maxWidth, radius: 16),
                  if (playing)
                    const Positioned(
                      right: 10,
                      bottom: 10,
                      child: PlayingBars(playing: true),
                    ),
                ],
              ),
            ),
          ),
          const SizedBox(height: 8),
          Text(
            playlist.name,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: Txt.label.copyWith(color: Shade.text),
          ),
          Text(trackCount(tracks.length), style: Txt.small),
        ],
      ),
    );
  }
}

Future<void> _playlistMenu(BuildContext context, Playlist playlist) async {
  final app = context.read<AppState>();
  final choice = await showCupertinoModalPopup<String>(
    context: context,
    builder: (context) => CupertinoActionSheet(
      title: Text(playlist.name),
      actions: [
        CupertinoActionSheetAction(
          onPressed: () => Navigator.pop(context, 'send'),
          child: const Text('Envoyer la playlist'),
        ),
        CupertinoActionSheetAction(
          onPressed: () => Navigator.pop(context, 'rename'),
          child: const Text('Renommer'),
        ),
        CupertinoActionSheetAction(
          isDestructiveAction: true,
          onPressed: () => Navigator.pop(context, 'delete'),
          child: const Text('Supprimer la playlist'),
        ),
      ],
      cancelButton: CupertinoActionSheetAction(
        onPressed: () => Navigator.pop(context),
        child: const Text('Annuler'),
      ),
    ),
  );
  if (!context.mounted) return;
  switch (choice) {
    case 'send':
      final tracks = playlist.tracks(app.library);
      if (tracks.isEmpty) {
        toast(context, 'Cette playlist est vide.');
      } else {
        await showSendTo(context, tracks, playlist: playlist.name);
      }
    case 'rename':
      final name = await askName(
        context,
        title: 'Renommer',
        initial: playlist.name,
        confirm: 'Renommer',
      );
      if (name != null) app.playlists.rename(playlist.id, name);
    case 'delete':
      await confirmDeletePlaylist(context, playlist);
      if (context.mounted && Navigator.of(context).canPop()) {
        // Leaving the page of a playlist that no longer exists.
        if (app.playlists.value.every((p) => p.id != playlist.id)) {
          Navigator.of(context).maybePop();
        }
      }
  }
}

/// A playlist (or the favorites): hero, Lecture / Aléatoire / +, tracks
/// that a swipe to the left removes.
class PlaylistScreen extends StatefulWidget {
  const PlaylistScreen({super.key, required this.id});

  final String id;

  @override
  State<PlaylistScreen> createState() => _PlaylistScreenState();
}

class _PlaylistScreenState extends State<PlaylistScreen> {
  String? _query;

  /// Checked tracks while selecting (long press), by id; null otherwise.
  Set<String>? _selection;

  void _toggle(String id) => setState(() {
    final s = _selection!;
    s.contains(id) ? s.remove(id) : s.add(id);
  });

  @override
  Widget build(BuildContext context) {
    final app = context.watch<AppState>();
    final p = ThighColors.of(context);
    final favorites = widget.id == favoritesId;
    final playlist = favorites
        ? app.favorites
        : app.playlists.value.where((x) => x.id == widget.id).firstOrNull;
    if (playlist == null) return const SizedBox();
    final all = playlist.tracks(app.library);
    final query = _query;
    final tracks = query == null || query.isEmpty
        ? all
        : all.where((t) => matchesSearch(t, query)).toList();
    final total = all.fold<Duration>(
      Duration.zero,
      (sum, t) => sum + (t.duration ?? Duration.zero),
    );
    final source = '$playlistSource${playlist.id}';
    final title = favorites ? 'Favoris' : playlist.name;
    final selection = _selection;
    return CupertinoPageScaffold(
      backgroundColor: Shade.background,
      child: Stack(
        children: [
          IosPage(
            title: selectionTitle(selection?.length ?? 0, title),
            previousTitle: favorites ? 'Accueil' : 'Playlists',
            subtitle: selection == null || selection.isEmpty
                ? null
                : Text('Dans « $title » · ${trackCount(all.length)}'),
            actions: selection != null
                ? selectionActions(
                    context,
                    onAll: () => setState(
                      () => _selection = {for (final t in tracks) t.id},
                    ),
                    onDone: () => setState(() => _selection = null),
                  )
                : [
                    BarButton(
                      icon: Icons.search,
                      label: 'Rechercher',
                      onPressed: () =>
                          setState(() => _query = _query == null ? '' : null),
                    ),
                    if (!favorites)
                      BarButton(
                        icon: Icons.more_horiz,
                        label: "Plus d'options",
                        onPressed: () => _playlistMenu(context, playlist),
                      ),
                  ],
            slivers: [
              SliverToBoxAdapter(
                child: Column(
                  children: [
                    const SizedBox(height: 8),
                    favorites
                        ? const _FavoritesHero()
                        : PlaylistCover(all, size: 148, radius: 28),
                    Padding(
                      padding: const EdgeInsets.only(top: 14),
                      child: Text(
                        '${trackCount(all.length)} · ${total.inMinutes} min',
                        style: Txt.small,
                      ),
                    ),
                    if (_query != null)
                      Padding(
                        padding: const EdgeInsets.fromLTRB(16, 12, 16, 0),
                        child: CupertinoSearchTextField(
                          autofocus: true,
                          placeholder: 'Rechercher dans la playlist',
                          onChanged: (v) => setState(() => _query = v),
                        ),
                      ),
                    Padding(
                      padding: const EdgeInsets.fromLTRB(16, 12, 16, 0),
                      child: Row(
                        children: [
                          Expanded(
                            child: _BigPill(
                              icon: Icons.play_arrow,
                              label: 'Lecture',
                              filled: true,
                              onTap: tracks.isEmpty
                                  ? null
                                  : () => app.player.playList(
                                      tracks,
                                      tracks.first,
                                      source,
                                    ),
                            ),
                          ),
                          const SizedBox(width: 10),
                          Expanded(
                            child: _BigPill(
                              icon: Icons.shuffle,
                              label: 'Aléatoire',
                              onTap: tracks.isEmpty
                                  ? null
                                  : () =>
                                        app.player.shufflePlay(tracks, source),
                            ),
                          ),
                          const SizedBox(width: 10),
                          GestureDetector(
                            onTap: () => pickTracks(context, playlist),
                            child: Container(
                              width: 48,
                              height: 48,
                              decoration: BoxDecoration(
                                color: p.primary.withValues(alpha: 0.25),
                                shape: BoxShape.circle,
                              ),
                              child: const Icon(
                                Icons.add,
                                color: Colors.white,
                                semanticLabel: 'Ajouter des morceaux',
                              ),
                            ),
                          ),
                        ],
                      ),
                    ),
                    if (all.isNotEmpty)
                      const Padding(
                        padding: EdgeInsets.fromLTRB(20, 14, 20, 4),
                        child: Row(
                          children: [
                            Icon(Icons.swipe_left, size: 16, color: Shade.info),
                            SizedBox(width: 6),
                            Text(
                              'Glisse un morceau vers la gauche pour le retirer',
                              style: Txt.small,
                            ),
                          ],
                        ),
                      ),
                  ],
                ),
              ),
              SliverList.builder(
                itemCount: tracks.length,
                itemBuilder: (context, i) {
                  final track = tracks[i];
                  final row = TrackRow(
                    track: track,
                    selected: selection?.contains(track.id),
                    onTap: selection != null
                        ? () => _toggle(track.id)
                        : () => app.player.playList(tracks, track, source),
                    onActions: () =>
                        showTrackActions(context, track, playlist: playlist),
                    onLongPress: () => setState(() => _selection = {track.id}),
                  );
                  // No swipe to remove while selecting.
                  if (selection != null) return row;
                  return _Removable(
                    key: ValueKey(track.id),
                    onRemove: () => app.playlists.remove(playlist.id, track.id),
                    child: row,
                  );
                },
              ),
              if (selection != null)
                const SliverToBoxAdapter(child: SizedBox(height: 64)),
            ],
          ),
          if (selection != null)
            SelectionBar(
              count: selection.length,
              onSend: () => showSendTo(context, [
                for (final t in all)
                  if (selection.contains(t.id)) t,
              ]),
            ),
        ],
      ),
    );
  }
}

/// iOS swipe-to-delete: the row slides left over a red "Retirer" button.
class _Removable extends StatelessWidget {
  const _Removable({super.key, required this.onRemove, required this.child});

  final VoidCallback onRemove;
  final Widget child;

  @override
  Widget build(BuildContext context) => Dismissible(
    key: key!,
    direction: DismissDirection.endToStart,
    dismissThresholds: const {DismissDirection.endToStart: 0.3},
    onDismissed: (_) => onRemove(),
    background: Container(
      color: Shade.deleteRed,
      alignment: Alignment.centerRight,
      child: const SizedBox(
        width: 96,
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Icon(Icons.remove_circle_outline, color: Colors.white),
            SizedBox(height: 3),
            Text(
              'Retirer',
              style: TextStyle(
                color: Colors.white,
                fontSize: 13,
                fontWeight: FontWeight.w500,
              ),
            ),
          ],
        ),
      ),
    ),
    child: ColoredBox(color: Shade.background, child: child),
  );
}

class _BigPill extends StatelessWidget {
  const _BigPill({
    required this.icon,
    required this.label,
    required this.onTap,
    this.filled = false,
  });

  final IconData icon;
  final String label;
  final VoidCallback? onTap;
  final bool filled;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    final fg = filled ? contentOn(p.primary) : Colors.white;
    return GestureDetector(
      onTap: onTap,
      child: Container(
        height: 48,
        decoration: BoxDecoration(
          color: filled ? p.primary : p.primary.withValues(alpha: 0.25),
          borderRadius: BorderRadius.circular(24),
        ),
        child: Row(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Icon(icon, size: 22, color: fg),
            const SizedBox(width: 6),
            Text(
              label,
              style: TextStyle(
                fontSize: 15,
                fontWeight: FontWeight.w500,
                color: fg,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _FavoritesHero extends StatelessWidget {
  const _FavoritesHero();

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    return Container(
      width: 148,
      height: 148,
      decoration: BoxDecoration(
        borderRadius: BorderRadius.circular(28),
        gradient: LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: [p.primary, Color.lerp(p.primary, Colors.black, 0.45)!],
        ),
        boxShadow: [
          BoxShadow(color: p.primary.withValues(alpha: 0.35), blurRadius: 30),
        ],
      ),
      child: const Icon(Icons.favorite, size: 64, color: Colors.white),
    );
  }
}

/// Tracks of the library as a list a playlist screen can reuse.
List<Track> tracksOf(AppState app, Playlist playlist) =>
    playlist.tracks(app.library);
