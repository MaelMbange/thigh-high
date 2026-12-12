import 'dart:async';
import 'dart:io';

import 'package:flutter/foundation.dart';

import '../library/library.dart';
import '../library/listening.dart';
import '../library/playlists.dart';
import '../library/track.dart';
import '../playback/controller.dart';
import '../src/rust/api/genre.dart';
import '../src/rust/api/library.dart' show isAudioFile;
import '../ui/theme.dart';
import 'covers.dart';
import 'settings.dart';

/// Everything the screens show, in one place (the Android app's
/// LibraryViewModel minus playback, which is [PlayerController]).
class AppState extends ChangeNotifier {
  AppState({
    required this.musicDir,
    required this.playlists,
    required this.listening,
    required this.settings,
    required this.player,
  }) {
    player.addListener(_onPlayer);
    settings.addListener(_updatePalette);
    playlists.addListener(notifyListeners);
    listening.addListener(notifyListeners);
  }

  final Directory musicDir;
  final PlaylistStore playlists;
  final ListeningStore listening;
  final Settings settings;
  final PlayerController player;
  final covers = CoverCache();

  List<Track>? _tracks;
  bool scanning = false;

  /// Tracks with no genre yet, and how many the detection went through.
  int genreDone = 0;
  int genreTotal = 0;
  bool genreHidden = false;

  Palette _palette = Palette.fallback;
  String? _paletteFor;

  /// Null until the first scan.
  List<Track>? get tracks => _tracks;
  List<Track> get library => _tracks ?? const [];
  Map<String, Track> _byId = {};
  Track? trackById(String id) => _byId[id];

  /// The colors of the whole interface.
  Palette get palette => _palette;

  Playlist get favorites => playlists.value.firstWhere(
    (p) => p.id == favoritesId,
    orElse: () => const Playlist(favoritesId, '', []),
  );

  /// The playlists shown (favorites apart), last played first.
  List<Playlist> get userPlaylists => byLastPlayed(
    playlists.value.where((p) => p.id != favoritesId).toList(),
    listening.playlistPlayed,
  );

  List<Track> get recent => [for (final id in listening.recent) ?_byId[id]];

  bool isFavorite(Track t) => favorites.trackIds.contains(t.id);

  void toggleFavorite(Track t) => isFavorite(t)
      ? playlists.remove(favoritesId, t.id)
      : playlists.add(favoritesId, [t.id]);

  Future<void> refresh() async {
    if (scanning) return;
    scanning = true;
    notifyListeners();
    try {
      _setTracks(await scanLibrary(musicDir));
    } finally {
      scanning = false;
      notifyListeners();
    }
  }

  void _setTracks(List<Track> tracks) {
    _tracks = tracks;
    _byId = {for (final t in tracks) t.id: t};
    player.setLibrary(tracks);
    _updatePalette();
    notifyListeners();
  }

  /// Copies files picked in the Files app into the music folder.
  /// Returns the tracks added.
  Future<List<Track>> import(List<String> paths) async {
    final added = <String>[];
    for (final source in paths) {
      if (!await isAudioFile(path: source)) continue;
      final name = source.split(Platform.pathSeparator).last;
      var target = File('${musicDir.path}${Platform.pathSeparator}$name');
      var n = 2;
      while (target.existsSync()) {
        final dot = name.lastIndexOf('.');
        final stem = dot > 0 ? name.substring(0, dot) : name;
        final ext = dot > 0 ? name.substring(dot) : '';
        target = File(
          '${musicDir.path}${Platform.pathSeparator}$stem ($n)$ext',
        );
        n++;
      }
      await File(source).copy(target.path);
      added.add(target.path);
    }
    await refresh();
    final ids = added.map((p) => p.split(Platform.pathSeparator).last).toSet();
    unawaited(detectMissingGenres());
    return library.where((t) => ids.contains(t.id)).toList();
  }

  /// Deletes the file (and forgets it in every playlist's display).
  Future<void> delete(Track track) async {
    await File(track.path).delete();
    covers.forget(track.path);
    await refresh();
  }

  bool _detecting = false;

  /// Listens to each track without a genre and writes the one found.
  Future<void> detectMissingGenres() async {
    if (_detecting) return;
    _detecting = true;
    try {
      final missing = library.where((t) => t.genre == null).toList();
      genreTotal = missing.length;
      genreDone = 0;
      genreHidden = false;
      notifyListeners();
      for (final track in missing) {
        // Never rewrite the file being played.
        if (player.current?.id == track.id) {
          genreDone++;
          continue;
        }
        try {
          final genre = await detectGenre(
            path: track.path,
            durationMs: track.duration?.inMilliseconds,
          );
          if (genre != null) {
            await saveGenre(path: track.path, genreName: genre);
            _replace(track.copyWith(genre: genre));
          }
        } catch (_) {
          // An unreadable file stays without genre.
        }
        genreDone++;
        notifyListeners();
      }
    } finally {
      _detecting = false;
      genreTotal = 0;
      notifyListeners();
    }
  }

  void _replace(Track track) {
    final list = [for (final t in library) t.id == track.id ? track : t];
    _setTracks(list);
  }

  void hideGenreBanner() {
    genreHidden = true;
    notifyListeners();
  }

  void useAsTheme(Track? track) =>
      settings.update((s) => s.themeTrackId = track?.id);

  void _onPlayer() {
    _updatePalette();
  }

  Future<void> _updatePalette() async {
    final fixed = settings.themeTrackId == null
        ? null
        : _byId[settings.themeTrackId];
    final track = fixed ?? player.current;
    final key = track?.path;
    if (key == _paletteFor) return;
    _paletteFor = key;
    final palette = key == null
        ? Palette.fallback
        : (await covers.of(key)).palette;
    if (_paletteFor != key) return;
    _palette = palette;
    notifyListeners();
  }

  @override
  void dispose() {
    player.removeListener(_onPlayer);
    super.dispose();
  }
}
