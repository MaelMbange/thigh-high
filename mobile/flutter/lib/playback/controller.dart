import 'dart:async';
import 'dart:io';

import 'package:flutter/foundation.dart';

import '../library/listening.dart';
import '../library/track.dart';
import '../src/rust/api/player.dart';
import 'queue.dart';
import 'saved_queue.dart';

/// Within its first seconds, "previous" goes to the previous track;
/// later it restarts this one (ExoPlayer's rule, as on Android).
const _restartAfterMs = 3000;

/// Sources of a queue: the whole library, a playlist, the recently played.
const librarySource = 'library';
const playlistSource = 'playlist:';
const recentSource = 'recent';

/// Plays the queue through the Rust engine and tells the UI where it is.
/// The Android app's LibraryViewModel playback part, without MediaSession:
/// the lock screen goes through [LockScreen] (audio_service).
class PlayerController extends ChangeNotifier {
  PlayerController({
    required this._engine,
    required this._queueFile,
    required this._listening,
  });

  final AudioEngine _engine;
  final File _queueFile;
  final ListeningStore _listening;
  final PlayQueue queue = PlayQueue();
  Map<String, Track> _tracks = {};
  Timer? _poll;
  PlayerStatus? _status;
  int _completed = 0;
  String? _source;
  DateTime _lastSave = DateTime(0);

  /// The track playing (or paused), or null.
  Track? get current => _tracks[queue.current];
  bool get playing => _status?.playing ?? false;
  Duration get position => Duration(milliseconds: _status?.positionMs ?? 0);
  Duration? get duration => _status?.durationMs == null
      ? current?.duration
      : Duration(milliseconds: _status!.durationMs!);
  String? get error => _status?.error;
  String? get source => _source;

  List<Track> get upNext => [
    for (final i in queue.upNext) ?_tracks[queue.items[i]],
  ];
  List<Track> get history => [
    for (final i in queue.history) ?_tracks[queue.items[i]],
  ];

  /// The audio analysis for the animations (called every frame).
  List<double> waveform(int count) => _engine.waveform(count: count);
  List<double> spectrum(int count) => _engine.spectrum(count: count);
  List<double> bands() => _engine.bands();
  late final int sampleRate = _engine.sampleRate();

  /// The library changed (scan, import, genre): new track objects by id.
  void setLibrary(List<Track> tracks) {
    _tracks = {for (final t in tracks) t.id: t};
    notifyListeners();
  }

  /// Puts back the queue left last time, paused where it stopped.
  void restore() {
    final saved = SavedQueue.load(_queueFile);
    if (saved == null) return;
    final ids = saved.ids.where(_tracks.containsKey).toList();
    if (ids.isEmpty) return;
    final index = ids.indexOf(saved.ids[saved.index]);
    queue
      ..set(ids, index < 0 ? 0 : index, shuffle: saved.shuffle)
      ..repeat = saved.repeat;
    _source = saved.source;
    _load(play: false, startMs: index < 0 ? 0 : saved.positionMs);
  }

  /// Plays [track], queueing [list] so next/previous follow it. Tapping the
  /// track already playing from the same list only resumes it.
  void playList(List<Track> list, Track track, String source) {
    if (current?.id == track.id &&
        (_source == source || source == recentSource)) {
      if (!playing) _engine.play();
      return;
    }
    _source = source;
    _markPlaylistPlayed(source);
    queue.set([for (final t in list) t.id], list.indexOf(track));
    _load();
  }

  /// Plays [list] in a random order, from a random track.
  void shufflePlay(List<Track> list, String source) {
    if (list.isEmpty) return;
    _source = source;
    _markPlaylistPlayed(source);
    final start = DateTime.now().microsecond % list.length;
    queue.set([for (final t in list) t.id], start, shuffle: true);
    _load();
  }

  void playNext(Track track) => _enqueue(track, next: true);
  void addToQueue(Track track) => _enqueue(track, next: false);

  void _enqueue(Track track, {required bool next}) {
    final wasEmpty = queue.isEmpty;
    queue.enqueue(track.id, next: next);
    _source = null;
    if (wasEmpty) {
      _load();
    } else {
      _changed();
    }
  }

  /// Jumps to a track of the queue (index in [PlayQueue.items]).
  void playQueued(int index) {
    queue.jump(index);
    _load();
  }

  void removeQueued(int index) {
    final wasCurrent = index == queue.currentIndex;
    queue.remove(index);
    _source = null;
    if (queue.isEmpty) {
      _engine.stop();
    } else if (wasCurrent) {
      _load(play: playing);
    }
    _changed();
  }

  void togglePlayPause() => playing ? pause() : play();

  void play() {
    if (queue.isEmpty) return;
    if (_status?.path == null) {
      _load();
    } else {
      _engine.play();
      _changed();
    }
  }

  void pause() {
    _engine.pause();
    _changed();
  }

  /// Stops and goes back to the start of the track.
  void stop() {
    _engine.pause();
    _engine.seek(positionMs: 0);
    _changed();
  }

  void next() {
    final index = queue.nextIndex(user: true);
    if (index == null) return;
    queue.jump(index);
    _load(play: playing);
  }

  /// Back to the start of the track, or the previous one in its first seconds.
  void previous() {
    if ((_status?.positionMs ?? 0) > _restartAfterMs) {
      seek(Duration.zero);
      return;
    }
    skipPrevious();
  }

  /// Always the previous track (a swipe), never the start of this one.
  void skipPrevious() {
    final index = queue.previousIndex();
    if (index == null) {
      seek(Duration.zero);
      return;
    }
    queue.jump(index);
    _load(play: playing);
  }

  void seek(Duration position) {
    _engine.seek(positionMs: position.inMilliseconds);
    _changed();
  }

  void cycleRepeat() {
    queue.repeat = queue.repeat.next();
    _changed();
  }

  void toggleShuffle() {
    queue.shuffle = !queue.shuffle;
    _changed();
  }

  void _load({bool play = true, int startMs = 0}) {
    final track = current;
    if (track == null) return;
    _engine.load(path: track.path, startMs: startMs, play: play);
    _listening.played(track.id);
    _status = null;
    _poll ??= Timer.periodic(const Duration(milliseconds: 200), (_) => _tick());
    _changed();
  }

  void _tick() {
    final status = _engine.status();
    final ended = status.completed != _completed;
    _completed = status.completed;
    final moved =
        status.playing != _status?.playing ||
        status.positionMs ~/ 1000 != (_status?.positionMs ?? -1000) ~/ 1000 ||
        status.error != _status?.error;
    _status = status;
    if (ended) {
      final index = queue.nextIndex();
      if (index != null) {
        queue.jump(index);
        _load();
        return;
      }
    }
    if (moved || ended) notifyListeners();
    if (DateTime.now().difference(_lastSave) > const Duration(seconds: 5)) {
      _save();
    }
  }

  void _changed() {
    _save();
    notifyListeners();
  }

  void _save() {
    _lastSave = DateTime.now();
    if (queue.isEmpty) return;
    SavedQueue(
      ids: queue.items,
      index: queue.currentIndex,
      positionMs: _status?.positionMs ?? 0,
      repeat: queue.repeat,
      shuffle: queue.shuffle,
      source: _source,
    ).save(_queueFile);
  }

  void _markPlaylistPlayed(String source) {
    if (source.startsWith(playlistSource)) {
      _listening.playlistWasPlayed(source.substring(playlistSource.length));
    }
  }

  @override
  void dispose() {
    _poll?.cancel();
    _save();
    super.dispose();
  }
}
