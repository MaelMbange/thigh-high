import 'dart:typed_data';

import 'package:material_ui/material_ui.dart';

import '../src/rust/api/cover.dart';
import '../ui/theme.dart';

/// A track's embedded picture and the colors taken from it.
class Cover {
  const Cover(this.image, this.palette);

  final ImageProvider? image;
  final Palette palette;
}

/// Reads covers through the Rust core, keeping the last ones in memory.
class CoverCache {
  CoverCache({this.capacity = 150});

  final int capacity;
  final _entries = <String, Future<Cover>>{};
  final _ready = <String, Cover>{};

  /// The cover if already read, for drawing without a frame of placeholder.
  Cover? peek(String path) => _ready[path];

  Future<Cover> of(String path) {
    final existing = _entries.remove(path);
    if (existing != null) {
      _entries[path] = existing;
      return existing;
    }
    final future = _load(path);
    _entries[path] = future;
    while (_entries.length > capacity) {
      final oldest = _entries.keys.first;
      _entries.remove(oldest);
      _ready.remove(oldest);
    }
    return future;
  }

  void forget(String path) {
    _entries.remove(path);
    _ready.remove(path);
  }

  Future<Cover> _load(String path) async {
    Cover cover;
    try {
      final bytes = await coverArt(path: path);
      if (bytes == null) {
        cover = const Cover(null, Palette.fallback);
      } else {
        final p = await coverPalette(image: bytes);
        cover = Cover(
          MemoryImage(Uint8List.fromList(bytes)),
          p == null
              ? Palette.fallback
              : Palette(
                  Color(p.primary),
                  Color(p.secondary),
                  Color(p.tertiary),
                ),
        );
      }
    } catch (_) {
      cover = const Cover(null, Palette.fallback);
    }
    _ready[path] = cover;
    return cover;
  }
}
