import 'dart:io';

import '../src/rust/api/library.dart';

/// A track in the library. On iPhone there is no MediaStore id: the file
/// name inside the music folder identifies it (playlists keep it).
class Track {
  Track({
    required this.id,
    required this.path,
    required this.title,
    this.artist,
    this.album,
    this.genre,
    this.duration,
    this.added,
  });

  factory Track.fromInfo(TrackInfo info, {DateTime? added}) => Track(
    id: info.path.split(Platform.pathSeparator).last,
    path: info.path,
    title: info.title,
    artist: _clean(info.artist),
    album: _clean(info.album),
    genre: info.genre,
    duration: info.durationMs == null
        ? null
        : Duration(milliseconds: info.durationMs!),
    added: added,
  );

  final String id;
  final String path;
  final String title;
  final String? artist;
  final String? album;
  final String? genre;
  final Duration? duration;

  /// When the file arrived in the library (newest first in the lists).
  final DateTime? added;

  Track copyWith({String? genre}) => Track(
    id: id,
    path: path,
    title: title,
    artist: artist,
    album: album,
    genre: genre ?? this.genre,
    duration: duration,
    added: added,
  );

  @override
  bool operator ==(Object other) => other is Track && other.id == id;

  @override
  int get hashCode => id.hashCode;
}

String? _clean(String? value) {
  final trimmed = value?.trim();
  return trimmed == null || trimmed.isEmpty ? null : trimmed;
}
