import 'track.dart';

/// Narrowing the library down to one artist, genre or album, with the same
/// grouping and ordering as the core crate and the Android app.
enum FilterField {
  artist,
  genre,
  album;

  /// Stands for tracks whose file has no value for the field.
  static const unknown = '\u0000unknown';

  String value(Track track) {
    final raw = switch (this) {
      FilterField.artist => track.artist,
      FilterField.genre => track.genre,
      FilterField.album => track.album,
    };
    final trimmed = raw?.trim();
    return trimmed == null || trimmed.isEmpty ? unknown : trimmed;
  }
}

class Filter {
  const Filter(this.field, this.value);

  final FilterField field;
  final String value;

  bool matches(Track track) =>
      field.value(track).toLowerCase() == value.toLowerCase();
}

/// Every value of [field] with its track count, alphabetically, unknown last.
List<(String, int)> filterValues(List<Track> tracks, FilterField field) {
  final counts = <String, (String, int)>{};
  for (final track in tracks) {
    final value = field.value(track);
    // Group case-insensitively, keeping the first spelling seen.
    final key = value.toLowerCase();
    final (spelling, count) = counts[key] ?? (value, 0);
    counts[key] = (spelling, count + 1);
  }
  final keys = counts.keys.toList()..sort();
  final values = [for (final k in keys) counts[k]!];
  return [
    ...values.where((v) => v.$1 != FilterField.unknown),
    ...values.where((v) => v.$1 == FilterField.unknown),
  ];
}
