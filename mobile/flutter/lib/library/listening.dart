import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';

import 'playlists.dart';

/// How many recently played tracks are remembered (home shows fewer).
const _maxRecent = 50;

/// What was listened to lately, for the home screen: the last tracks played,
/// most recent first, and when each playlist was last played.
class ListeningStore extends ChangeNotifier {
  ListeningStore(this._file) {
    try {
      final o = jsonDecode(_file.readAsStringSync()) as Map<String, dynamic>;
      _recent = (o['recent'] as List).cast<String>();
      _playlistPlayed = (o['playlistPlayed'] as Map<String, dynamic>).map(
        (k, v) => MapEntry(k, v as int),
      );
    } catch (_) {
      // Nothing played yet.
    }
  }

  final File _file;
  List<String> _recent = [];
  Map<String, int> _playlistPlayed = {};

  /// Track ids, the last one played first, each once.
  List<String> get recent => _recent;

  /// Playlist id to the time (ms) it was last played.
  Map<String, int> get playlistPlayed => _playlistPlayed;

  void played(String trackId) {
    _recent = [
      trackId,
      ..._recent.where((id) => id != trackId),
    ].take(_maxRecent).toList();
    _save();
  }

  void playlistWasPlayed(String id, [int? at]) {
    _playlistPlayed = {
      ..._playlistPlayed,
      id: at ?? DateTime.now().millisecondsSinceEpoch,
    };
    _save();
  }

  void forgetPlaylist(String id) {
    _playlistPlayed = {..._playlistPlayed}..remove(id);
    _save();
  }

  void _save() {
    _file.writeAsStringSync(
      jsonEncode({'recent': _recent, 'playlistPlayed': _playlistPlayed}),
    );
    notifyListeners();
  }
}

/// Last played first; never played ones keep their order after.
List<Playlist> byLastPlayed(List<Playlist> playlists, Map<String, int> played) {
  final indexed = playlists.indexed.toList()
    ..sort((a, b) {
      final byTime = (played[b.$2.id] ?? 0).compareTo(played[a.$2.id] ?? 0);
      return byTime != 0 ? byTime : a.$1.compareTo(b.$1);
    });
  return [for (final (_, p) in indexed) p];
}
