import 'dart:math';

/// Loop mode, cycled by the loop button: off, whole queue, one track.
enum Repeat {
  off,
  all,
  one;

  Repeat next() => Repeat.values[(index + 1) % Repeat.values.length];
}

/// The play queue, with the same rules as the Android app's player
/// (ExoPlayer): a shuffle order kept beside the queue order, "previous"
/// restarting the track after its first seconds, loop all / loop one.
///
/// Items are track ids; the controller maps them to files.
class PlayQueue {
  PlayQueue({Random? random}) : _random = random ?? Random();

  final Random _random;

  List<String> _items = [];

  /// Positions of [_items] in play order (identity when shuffle is off).
  List<int> _order = [];
  int _current = -1;
  bool _shuffle = false;
  Repeat repeat = Repeat.off;

  List<String> get items => List.unmodifiable(_items);
  bool get shuffle => _shuffle;
  bool get isEmpty => _items.isEmpty;

  /// Index in [items] of the track playing, or -1.
  int get currentIndex => _current;
  String? get current => _current >= 0 ? _items[_current] : null;

  /// Replaces the queue and starts at [start].
  void set(List<String> items, int start, {bool shuffle = false}) {
    _items = List.of(items);
    _current = items.isEmpty ? -1 : start.clamp(0, items.length - 1);
    _shuffle = shuffle;
    _rebuildOrder();
  }

  set shuffle(bool value) {
    if (value == _shuffle) return;
    _shuffle = value;
    _rebuildOrder();
  }

  /// The order things play in; the current track comes first in a new
  /// shuffle, so what was heard stays heard.
  void _rebuildOrder() {
    final indices = List.generate(_items.length, (i) => i);
    if (_shuffle && _current >= 0) {
      indices
        ..remove(_current)
        ..shuffle(_random)
        ..insert(0, _current);
    }
    _order = indices;
  }

  int get _position => _order.indexOf(_current);

  /// The index that plays after the current one when it ends, or null.
  /// [user] is a press of "next": loop-one doesn't hold it back.
  int? nextIndex({bool user = false}) {
    if (_current < 0) return null;
    if (repeat == Repeat.one && !user) return _current;
    final p = _position + 1;
    if (p < _order.length) return _order[p];
    return repeat == Repeat.off ? null : _order.first;
  }

  int? previousIndex() {
    if (_current < 0) return null;
    final p = _position - 1;
    if (p >= 0) return _order[p];
    return repeat == Repeat.off ? null : _order.last;
  }

  /// Moves to [index] in [items].
  void jump(int index) {
    if (index >= 0 && index < _items.length) _current = index;
  }

  /// Puts [id] right after the current track ([next]) or at the end.
  /// Returns its index in [items].
  int enqueue(String id, {required bool next}) {
    if (_items.isEmpty) {
      set([id], 0);
      return 0;
    }
    final index = next ? _current + 1 : _items.length;
    _items.insert(index, id);
    // Indices after the insertion point shift by one.
    _order = [for (final i in _order) i >= index ? i + 1 : i];
    if (_current >= index) _current++;
    if (next) {
      _order.insert(_position + 1, index);
    } else {
      _order.add(index);
    }
    return index;
  }

  /// Takes the item at [index] out of the queue (never out of a playlist).
  void remove(int index) {
    if (index < 0 || index >= _items.length) return;
    final position = _order.indexOf(index);
    _items.removeAt(index);
    _order.removeAt(position);
    _order = [for (final i in _order) i > index ? i - 1 : i];
    if (_items.isEmpty) {
      _current = -1;
    } else if (index == _current) {
      // The one playing went: the next in play order takes its place.
      _current = _order[position.clamp(0, _order.length - 1)];
    } else if (index < _current) {
      _current--;
    }
  }

  /// Indices still to play, in play order (without looping around).
  List<int> get upNext =>
      _current < 0 ? const [] : _order.sublist(_position + 1);

  /// Indices already played, oldest first.
  List<int> get history =>
      _current < 0 ? const [] : _order.sublist(0, _position);
}
