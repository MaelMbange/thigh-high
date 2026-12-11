import 'dart:io';

import 'package:path_provider/path_provider.dart';

import '../src/rust/api/library.dart' as rust;
import 'track.dart';

/// The folder holding the music. On iPhone it is the app's Documents
/// folder, under "thigh-high", visible in the Files app (UIFileSharingEnabled).
Future<Directory> musicDirectory() async {
  final documents = await getApplicationDocumentsDirectory();
  final dir = Directory('${documents.path}${Platform.pathSeparator}thigh-high');
  await dir.create(recursive: true);
  return dir;
}

/// Every track in the music folder, most recently added first (like the
/// Android app), then by title.
Future<List<Track>> scanLibrary(Directory dir) async {
  final infos = await rust.scanLibrary(dir: dir.path);
  final tracks = <Track>[];
  for (final info in infos) {
    DateTime? added;
    try {
      added = File(info.path).statSync().modified;
    } on FileSystemException {
      added = null;
    }
    tracks.add(Track.fromInfo(info, added: added));
  }
  tracks.sort((a, b) {
    final byDate = (b.added ?? DateTime(0)).compareTo(a.added ?? DateTime(0));
    return byDate != 0
        ? byDate
        : a.title.toLowerCase().compareTo(b.title.toLowerCase());
  });
  return tracks;
}
