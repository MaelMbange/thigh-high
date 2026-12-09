import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../app/app_state.dart';
import '../library/playlists.dart';
import '../library/search.dart';
import 'common.dart';
import 'dialogs.dart';
import 'theme.dart';

/// "Ajouter des morceaux": the library with checkboxes, as a sheet.
Future<void> pickTracks(BuildContext context, Playlist playlist) =>
    showCupertinoSheet<void>(
      context: context,
      scrollableBuilder: (_, _) => _Picker(playlist: playlist, parent: context),
    );

class _Picker extends StatefulWidget {
  const _Picker({required this.playlist, required this.parent});

  final Playlist playlist;
  final BuildContext parent;

  @override
  State<_Picker> createState() => _PickerState();
}

class _PickerState extends State<_Picker> {
  final _picked = <String>{};
  String _query = '';

  @override
  Widget build(BuildContext context) {
    final app = context.watch<AppState>();
    final p = ThighColors.of(context);
    final tracks = app.library
        .where((t) => !widget.playlist.trackIds.contains(t.id))
        .where((t) => matchesSearch(t, _query))
        .toList();
    return Material(
      color: Shade.surfaceLow,
      child: SafeArea(
        child: Column(
          children: [
            SizedBox(
              height: 52,
              child: Row(
                children: [
                  CupertinoButton(
                    onPressed: () => Navigator.pop(context),
                    child: const Text('Annuler'),
                  ),
                  const Expanded(
                    child: Text(
                      'Ajouter des morceaux',
                      textAlign: TextAlign.center,
                      style: TextStyle(
                        fontSize: 17,
                        fontWeight: FontWeight.w600,
                        color: Shade.text,
                      ),
                    ),
                  ),
                  CupertinoButton(
                    onPressed: _picked.isEmpty
                        ? null
                        : () {
                            app.playlists.add(
                              widget.playlist.id,
                              _picked.toList(),
                            );
                            Navigator.pop(context);
                            toast(
                              widget.parent,
                              'Ajouté à « ${widget.playlist.name.isEmpty ? 'Favoris' : widget.playlist.name} »',
                            );
                          },
                    child: Text(
                      _picked.isEmpty
                          ? 'Ajouter'
                          : 'Ajouter (${_picked.length})',
                      style: TextStyle(
                        fontWeight: FontWeight.w600,
                        color: _picked.isEmpty ? Shade.info : p.primary,
                      ),
                    ),
                  ),
                ],
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 0, 16, 8),
              child: CupertinoSearchTextField(
                placeholder: 'Rechercher un titre, un artiste…',
                onChanged: (v) => setState(() => _query = v),
              ),
            ),
            Expanded(
              child: ListView.builder(
                itemCount: tracks.length,
                itemBuilder: (context, i) {
                  final t = tracks[i];
                  final on = _picked.contains(t.id);
                  return GestureDetector(
                    behavior: HitTestBehavior.opaque,
                    onTap: () => setState(
                      () => on ? _picked.remove(t.id) : _picked.add(t.id),
                    ),
                    child: SizedBox(
                      height: 64,
                      child: Row(
                        children: [
                          const SizedBox(width: 16),
                          CoverArt(t, size: 48),
                          const SizedBox(width: 12),
                          Expanded(
                            child: Column(
                              mainAxisAlignment: MainAxisAlignment.center,
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(
                                  t.title,
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  style: const TextStyle(
                                    fontSize: 16,
                                    color: Shade.text,
                                  ),
                                ),
                                Text(
                                  t.artist ?? 'Artiste inconnu',
                                  maxLines: 1,
                                  style: TextStyle(
                                    fontSize: 14,
                                    color: p.secondary,
                                  ),
                                ),
                              ],
                            ),
                          ),
                          Icon(
                            on
                                ? Icons.check_circle
                                : Icons.radio_button_unchecked,
                            color: on ? p.primary : Shade.outline,
                          ),
                          const SizedBox(width: 16),
                        ],
                      ),
                    ),
                  );
                },
              ),
            ),
          ],
        ),
      ),
    );
  }
}
