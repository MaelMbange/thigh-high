import 'dart:convert';
import 'dart:io';

import 'queue.dart';

/// The queue as it was last left, to play again after the app was closed.
class SavedQueue {
  const SavedQueue({
    required this.ids,
    required this.index,
    required this.positionMs,
    required this.repeat,
    required this.shuffle,
    this.source,
  });

  final List<String> ids;
  final int index;
  final int positionMs;
  final Repeat repeat;
  final bool shuffle;

  /// The list the queue was built from ("playlist:…", "library"…), or null.
  final String? source;

  static SavedQueue? load(File file) {
    try {
      final o = jsonDecode(file.readAsStringSync()) as Map<String, dynamic>;
      final ids = (o['ids'] as List).cast<String>();
      if (ids.isEmpty) return null;
      return SavedQueue(
        ids: ids,
        index: (o['index'] as int).clamp(0, ids.length - 1),
        positionMs: o['position'] as int,
        repeat: Repeat.values[o['repeat'] as int],
        shuffle: o['shuffle'] as bool,
        source: o['source'] as String?,
      );
    } catch (_) {
      return null;
    }
  }

  void save(File file) => file.writeAsStringSync(
    jsonEncode({
      'ids': ids,
      'index': index,
      'position': positionMs,
      'repeat': repeat.index,
      'shuffle': shuffle,
      'source': source,
    }),
  );
}
