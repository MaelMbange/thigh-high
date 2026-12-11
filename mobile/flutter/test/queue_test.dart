import 'dart:math';

import 'package:flutter_test/flutter_test.dart';
import 'package:thigh_high/playback/queue.dart';

void main() {
  test('plays in order and stops at the end without loop', () {
    final q = PlayQueue()..set(['a', 'b', 'c'], 1);
    expect(q.current, 'b');
    expect(q.nextIndex(), 2);
    q.jump(2);
    expect(q.nextIndex(), isNull);
    q.repeat = Repeat.all;
    expect(q.nextIndex(), 0);
    q.repeat = Repeat.one;
    expect(q.nextIndex(), 2);
    expect(q.nextIndex(user: true), 0);
  });

  test('shuffle keeps the current track first and visits all', () {
    final q = PlayQueue(random: Random(1))
      ..set(List.generate(10, (i) => '$i'), 4, shuffle: true);
    expect(q.history, isEmpty);
    expect(q.upNext.toSet(), {0, 1, 2, 3, 5, 6, 7, 8, 9});
  });

  test('enqueue next and last, then remove', () {
    final q = PlayQueue()..set(['a', 'b', 'c'], 0);
    q.enqueue('x', next: true);
    expect(q.items, ['a', 'x', 'b', 'c']);
    expect(q.upNext, [1, 2, 3]);
    q.enqueue('y', next: false);
    expect(q.upNext.last, 4);
    q.jump(2);
    q.remove(0);
    expect(q.current, 'b');
    expect(q.items, ['x', 'b', 'c', 'y']);
    q.remove(1);
    expect(q.current, 'c');
  });

  test('enqueue on an empty queue just plays', () {
    final q = PlayQueue();
    q.enqueue('a', next: false);
    expect(q.current, 'a');
  });
}
