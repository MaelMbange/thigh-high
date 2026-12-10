import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'package:flutter/foundation.dart';

import 'track.dart';

/// The id of the favorites, kept as a playlist never listed with the others.
const favoritesId = 'favorites';

/// A named list of tracks, by id, in the order they were added.
@immutable
class Playlist {
  const Playlist(this.id, this.name, this.trackIds);

  final String id;
  final String name;
  final List<String> trackIds;

  /// The playlist's tracks still in the library (deleted ones are skipped).
  List<Track> tracks(List<Track> library) {
    final byId = {for (final t in library) t.id: t};
    return [for (final id in trackIds) ?byId[id]];
  }

  Playlist copyWith({String? name, List<String>? trackIds}) =>
      Playlist(id, name ?? this.name, trackIds ?? this.trackIds);
}

/// The playlists, in a small JSON file (same layout as the Android app's
/// playlists.json, with file names as ids). Every change is written at once.
class PlaylistStore extends ValueNotifier<List<Playlist>> {
  PlaylistStore(this._file) : super(_load(_file));

  final File _file;

  Playlist create(String name, [List<String> trackIds = const []]) {
    final playlist = Playlist(_newId(), name.trim(), trackIds.toSet().toList());
    _change((list) => [...list, playlist]);
    return playlist;
  }

  void rename(String id, String name) =>
      _edit(id, (p) => p.copyWith(name: name.trim()));

  void delete(String id) =>
      _change((list) => list.where((p) => p.id != id).toList());

  /// Adds tracks at the end, skipping those already in the playlist.
  void add(String id, List<String> trackIds) => _edit(
    id,
    (p) => p.copyWith(
      trackIds: [
        ...p.trackIds,
        ...trackIds.where((t) => !p.trackIds.contains(t)),
      ],
    ),
  );

  void remove(String id, String trackId) => _edit(
    id,
    (p) => p.copyWith(trackIds: p.trackIds.where((t) => t != trackId).toList()),
  );

  /// Puts the playlists in this order; those not named keep their place after.
  void arrange(List<String> ids) => _change((list) {
    final byId = {for (final p in list) p.id: p};
    final arranged = [for (final id in ids.toSet()) ?byId[id]];
    return [...arranged, ...list.where((p) => !arranged.contains(p))];
  });

  void _edit(String id, Playlist Function(Playlist) change) => _change((list) {
    // The favorites come into being with their first track.
    final all = id == favoritesId && list.every((p) => p.id != id)
        ? [...list, Playlist(id, '', const [])]
        : list;
    return [for (final p in all) p.id == id ? change(p) : p];
  });

  void _change(List<Playlist> Function(List<Playlist>) transform) {
    value = transform(value);
    _save(value);
  }

  void _save(List<Playlist> list) {
    final json = jsonEncode([
      for (final p in list) {'id': p.id, 'name': p.name, 'tracks': p.trackIds},
    ]);
    // Written beside, then moved over: a crash mid-write never loses them.
    final tmp = File('${_file.path}.tmp');
    tmp.writeAsStringSync(json);
    tmp.renameSync(_file.path);
  }

  static List<Playlist> _load(File file) {
    try {
      final list = jsonDecode(file.readAsStringSync()) as List;
      return [
        for (final o in list.cast<Map<String, dynamic>>())
          Playlist(
            o['id'] as String,
            o['name'] as String,
            (o['tracks'] as List).map((t) => t.toString()).toList(),
          ),
      ];
    } catch (_) {
      return []; // no file yet
    }
  }

  static String _newId() {
    final random = Random.secure();
    return List.generate(
      16,
      (_) => random.nextInt(256).toRadixString(16).padLeft(2, '0'),
    ).join();
  }
}
