import 'dart:ui';

import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../app/app_state.dart';
import '../library/playlists.dart';
import '../library/track.dart';
import 'common.dart';
import 'dialogs.dart';
import 'share.dart';
import 'theme.dart';

/// The iOS action sheet of a track, tinted by the cover playing: the track
/// at the top, then the actions, "Annuler" apart.
Future<void> showTrackActions(
  BuildContext context,
  Track track, {
  Playlist? playlist,
}) => showCupertinoModalPopup<void>(
  context: context,
  builder: (_) =>
      _TrackSheet(track: track, playlist: playlist, parent: context),
);

class _TrackSheet extends StatelessWidget {
  const _TrackSheet({required this.track, this.playlist, required this.parent});

  final Track track;
  final Playlist? playlist;
  final BuildContext parent;

  @override
  Widget build(BuildContext context) {
    final app = context.watch<AppState>();
    final p = ThighColors.of(context);
    final favorite = app.isFavorite(track);
    final nowPlaying = app.player.current;
    final sheet = Color.lerp(
      Shade.surface,
      p.primary,
      0.07,
    )!.withValues(alpha: 0.96);
    final divider = p.primary.withValues(alpha: 0.18);

    void done(String message) {
      Navigator.pop(context);
      toast(parent, message);
    }

    Widget action(
      String label, {
      String? sub,
      bool danger = false,
      bool chevron = false,
      required VoidCallback onTap,
    }) => Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        Container(height: 0.5, color: divider),
        CupertinoButton(
          padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 6),
          minimumSize: const Size(double.infinity, 56),
          onPressed: onTap,
          child: Row(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text(
                    label,
                    style: TextStyle(
                      fontSize: 17,
                      color: danger ? Shade.deleteRed : Shade.text,
                    ),
                  ),
                  if (sub != null)
                    Padding(
                      padding: const EdgeInsets.only(top: 1),
                      child: Text(
                        sub,
                        style: const TextStyle(fontSize: 13, color: Shade.info),
                      ),
                    ),
                ],
              ),
              if (chevron) ...[
                const SizedBox(width: 6),
                const Icon(Icons.chevron_right, color: Shade.info, size: 20),
              ],
            ],
          ),
        ),
      ],
    );

    Widget group(List<Widget> children) => ClipRRect(
      borderRadius: BorderRadius.circular(14),
      child: BackdropFilter(
        filter: ImageFilter.blur(sigmaX: 30, sigmaY: 30),
        child: ColoredBox(
          color: sheet,
          child: Column(mainAxisSize: MainAxisSize.min, children: children),
        ),
      ),
    );

    return SafeArea(
      child: Padding(
        padding: const EdgeInsets.fromLTRB(8, 0, 8, 8),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            group([
              Padding(
                padding: const EdgeInsets.fromLTRB(14, 12, 12, 12),
                child: Row(
                  children: [
                    CoverArt(track, size: 60),
                    const SizedBox(width: 14),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            track.title,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                              fontSize: 16,
                              fontWeight: FontWeight.w600,
                              color: Shade.text,
                            ),
                          ),
                          const SizedBox(height: 3),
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
                                if (track.duration != null)
                                  TextSpan(
                                    text:
                                        ' · ${formatDuration(track.duration)}',
                                    style: const TextStyle(color: Shade.info),
                                  ),
                              ],
                            ),
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(fontSize: 14),
                          ),
                        ],
                      ),
                    ),
                    GestureDetector(
                      onTap: () {
                        app.toggleFavorite(track);
                        toast(
                          parent,
                          favorite
                              ? 'Retiré des favoris'
                              : 'Ajouté aux favoris',
                        );
                      },
                      child: Container(
                        width: 44,
                        height: 44,
                        decoration: BoxDecoration(
                          color: p.primary.withValues(alpha: 0.16),
                          shape: BoxShape.circle,
                        ),
                        child: Icon(
                          favorite ? Icons.favorite : Icons.favorite_border,
                          color: p.primary,
                          semanticLabel: favorite
                              ? 'Retirer des favoris'
                              : 'Ajouter aux favoris',
                        ),
                      ),
                    ),
                  ],
                ),
              ),
              action(
                'Lire ensuite',
                sub: nowPlaying == null
                    ? null
                    : 'Juste après ${nowPlaying.title}',
                onTap: () {
                  app.player.playNext(track);
                  done('Sera lu ensuite');
                },
              ),
              action(
                "Ajouter à la file d'attente",
                onTap: () {
                  app.player.addToQueue(track);
                  done("Ajouté à la file d'attente");
                },
              ),
              action(
                favorite ? 'Retirer des favoris' : 'Ajouter aux favoris',
                onTap: () {
                  app.toggleFavorite(track);
                  done(favorite ? 'Retiré des favoris' : 'Ajouté aux favoris');
                },
              ),
              action(
                'Ajouter à une playlist',
                chevron: true,
                onTap: () {
                  Navigator.pop(context);
                  _chooseCollection(parent, track);
                },
              ),
              action(
                'Envoyer vers…',
                chevron: true,
                onTap: () {
                  Navigator.pop(context);
                  showSendTo(parent, [track]);
                },
              ),
              action(
                'Utiliser comme thème',
                sub: 'Les couleurs de cette pochette partout',
                onTap: () {
                  app.useAsTheme(track);
                  done('Thème fixé sur ce morceau');
                },
              ),
              if (playlist != null && playlist!.id != favoritesId)
                action(
                  'Retirer de « ${playlist!.name} »',
                  danger: true,
                  onTap: () {
                    app.playlists.remove(playlist!.id, track.id);
                    done('Retiré de la playlist');
                  },
                )
              else
                action(
                  'Supprimer du téléphone',
                  danger: true,
                  onTap: () async {
                    Navigator.pop(context);
                    if (await confirm(
                      parent,
                      title: 'Supprimer « ${track.title} » ?',
                      message: 'Le fichier est effacé de l\'iPhone.',
                      action: 'Supprimer',
                    )) {
                      await app.delete(track);
                    }
                  },
                ),
            ]),
            const SizedBox(height: 8),
            group([
              CupertinoButton(
                minimumSize: const Size(double.infinity, 56),
                onPressed: () => Navigator.pop(context),
                child: const Text(
                  'Annuler',
                  style: TextStyle(
                    fontSize: 17,
                    fontWeight: FontWeight.w600,
                    color: Shade.text,
                  ),
                ),
              ),
            ]),
          ],
        ),
      ),
    );
  }
}

/// "Ajouter à une playlist": the playlists, a new one first.
Future<void> _chooseCollection(BuildContext context, Track track) async {
  final app = context.read<AppState>();
  final playlists = app.userPlaylists;
  final choice = await showCupertinoModalPopup<String>(
    context: context,
    builder: (context) => CupertinoActionSheet(
      title: const Text('Ajouter à une playlist'),
      actions: [
        CupertinoActionSheetAction(
          onPressed: () => Navigator.pop(context, ''),
          child: const Text('Nouvelle playlist'),
        ),
        for (final p in playlists)
          CupertinoActionSheetAction(
            onPressed: () => Navigator.pop(context, p.id),
            child: Text(
              p.trackIds.contains(track.id)
                  ? '${p.name} · Déjà dedans'
                  : p.name,
            ),
          ),
      ],
      cancelButton: CupertinoActionSheetAction(
        onPressed: () => Navigator.pop(context),
        child: const Text('Annuler'),
      ),
    ),
  );
  if (choice == null || !context.mounted) return;
  if (choice.isEmpty) {
    final created = await createPlaylist(context, trackIds: [track.id]);
    if (created != null && context.mounted) toast(context, 'Playlist créée');
    return;
  }
  final playlist = playlists.firstWhere((p) => p.id == choice);
  app.playlists.add(choice, [track.id]);
  toast(context, 'Ajouté à « ${playlist.name} »');
}
