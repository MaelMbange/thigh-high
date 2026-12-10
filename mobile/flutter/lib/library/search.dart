import '../src/rust/api/text.dart';
import 'track.dart';

final _spaces = RegExp(r'\s+');

/// Whether [track] matches what was typed in the search bar: every word must
/// appear in its title, artist, album or genre, in any order.
bool matchesSearch(Track track, String query) {
  final words = searchKey(text: query)
      .split(_spaces)
      .where((w) => w.isNotEmpty)
      .toList();
  if (words.isEmpty) return true;
  final text = searchKey(
    text: [
      track.title,
      track.artist,
      track.album,
      track.genre,
    ].whereType<String>().join(' '),
  );
  return words.every(text.contains);
}
