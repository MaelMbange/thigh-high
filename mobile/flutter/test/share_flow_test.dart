// End to end on the desktop: a "PC" (a ShareJob with its own key) pairs with
// this app's receiver, sends a playlist, the prompt shows, the tracks land in
// the library and in the playlist. Needs the Rust library built
// (cargo build -p thigh_high_flutter) and ffmpeg; skipped otherwise.
import 'dart:io';

import 'package:flutter_rust_bridge/flutter_rust_bridge_for_generated.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:thigh_high/app/app_state.dart';
import 'package:thigh_high/app/settings.dart';
import 'package:thigh_high/app/share_state.dart';
import 'package:thigh_high/library/listening.dart';
import 'package:thigh_high/library/playlists.dart';
import 'package:thigh_high/playback/controller.dart';
import 'package:thigh_high/src/rust/api/player.dart';
import 'package:thigh_high/src/rust/api/share.dart';
import 'package:thigh_high/src/rust/frb_generated.dart';

final lib = File('../../target/debug/libthigh_high_flutter.so');

Future<T> waitFor<T>(
  T? Function() check, {
  int seconds = 20,
  String what = '',
}) async {
  final end = DateTime.now().add(Duration(seconds: seconds));
  while (DateTime.now().isBefore(end)) {
    final v = check();
    if (v != null && v != false) return v;
    await Future<void>.delayed(const Duration(milliseconds: 50));
  }
  throw TimeoutException('waited $seconds s for $what');
}

class TimeoutException implements Exception {
  TimeoutException(this.message);
  final String message;
  @override
  String toString() => message;
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  final skip =
      !lib.existsSync() || Process.runSync('which', ['ffmpeg']).exitCode != 0;

  test(
    'pair, send a playlist, accept, files and playlist land',
    () async {
      await RustLib.init(
        externalLibrary: ExternalLibrary.open(lib.absolute.path),
      );
      final root = Directory.systemTemp.createTempSync('share-flow');
      Directory dir(String name) =>
          Directory('${root.path}/$name')..createSync(recursive: true);
      final music = dir('music');
      final data = dir('data');
      final pcMusic = dir('pc-music');
      for (final (name, title) in [
        ('soul', 'Soul'),
        ('tidal', 'Tidal'),
        ('live', 'Soul (live)'),
      ]) {
        final r = Process.runSync('ffmpeg', [
          '-loglevel',
          'error',
          '-f',
          'lavfi',
          '-i',
          'sine=frequency=440:duration=3',
          '-metadata',
          'title=$title',
          '-metadata',
          'artist=Puggy',
          '${pcMusic.path}/$name.mp3',
        ]);
        expect(r.exitCode, 0, reason: '${r.stderr}');
      }
      // "Tidal" is already on the iPhone.
      File('${pcMusic.path}/tidal.mp3').copySync('${music.path}/tidal.mp3');
      File f(String n) => File('${data.path}/$n');
      final listening = ListeningStore(f('listening.json'));
      final app = AppState(
        musicDir: music,
        playlists: PlaylistStore(f('playlists.json')),
        listening: listening,
        settings: Settings(f('settings.json')),
        player: PlayerController(
          engine: AudioEngine.create(),
          queueFile: f('queue.json'),
          listening: listening,
        ),
      );
      await app.refresh();
      expect(app.library.length, 1);
      final share = ShareState(app: app, dataDir: data);
      await share.start();
      final port = await waitFor(() => share.port, what: 'port');
      final code = await share.openPairing();
      expect(code, hasLength(6));

      final job = ShareJob.send(
        dir: dir('pc-data').path,
        addrs: ['127.0.0.1:$port'],
        name: 'Wetwork',
        playlist: 'Gang Gang',
        tracks: [
          for (final n in ['soul', 'tidal'])
            ShareTrack(
              path: '${pcMusic.path}/$n.mp3',
              title: n == 'soul' ? 'Soul' : 'Tidal',
              artist: 'Puggy',
              album: '',
              durationMs: BigInt.from(3000),
            ),
        ],
      );
      await waitFor(
        () => job.status().phase == JobPhase.needsCode,
        what: 'needsCode ${job.status().phase}',
      );
      job.submitCode(code: code!);
      final incoming = await waitFor(() => share.incoming, what: 'incoming');
      expect(incoming.stage, IncomingStage.prompt);
      expect(incoming.from, 'Wetwork');
      expect(incoming.offer.playlist, 'Gang Gang');
      expect(incoming.offer.items.where((i) => i.have).length, 1);
      expect(share.paired.single.name, 'Wetwork');
      share.answer(true);
      final status = await waitFor(
        () => job.status().phase == JobPhase.done ? job.status() : null,
        what: 'job',
      );
      expect(status.sent, 1);
      expect(status.already, 1);
      // Never blocking: no result sheet, a notice.
      await waitFor(
        () => share.notice?.text.startsWith('Reçu de') ?? false,
        what: 'notice ${share.notice?.text}',
      );
      expect(share.notice!.text, 'Reçu de Wetwork : 2 morceaux');
      expect(share.incoming, isNull);
      final playlist = await waitFor(
        () =>
            app.playlists.value.where((p) => p.name == 'Gang Gang').firstOrNull,
        what: 'playlist',
      );
      expect(playlist.trackIds.toSet(), {'soul.mp3', 'tidal.mp3'});
      expect(app.library.map((t) => t.title).toSet(), {'Soul', 'Tidal'});

      // A pairing request, refused then accepted.
      final refusedAsk = ShareJob.pair(
        dir: dir('galaxy').path,
        addrs: ['127.0.0.1:$port'],
        name: 'Galaxy',
      );
      await waitFor(() => share.pairAsk, what: 'pairAsk');
      expect(share.pairAsk!.code, refusedAsk.status().compareCode);
      // Refused before the requester confirms: it learns it at once.
      await waitFor(
        () => refusedAsk.status().phase == JobPhase.compare,
        what: 'compare1',
      );
      share.answerPair(false);
      final no = await waitFor(
        () => refusedAsk.status().phase == JobPhase.failed
            ? refusedAsk.status()
            : null,
        what: 'refused',
      );
      expect(no.errorKind, 'declined');
      final pairJob = ShareJob.pair(
        dir: dir('galaxy').path,
        addrs: ['127.0.0.1:$port'],
        name: 'Galaxy',
      );
      await waitFor(() => share.pairAsk, what: 'pairAsk2');
      await waitFor(
        () => pairJob.status().phase == JobPhase.compare,
        what: 'compare',
      );
      pairJob.confirmPair();
      share.answerPair(true);
      await waitFor(
        () => pairJob.status().phase == JobPhase.done,
        what: 'paired ${pairJob.status()}',
      );
      await waitFor(() => share.paired.length == 2, what: 'paired list');
      expect(share.notice?.text, 'Associé à Galaxy');

      // Accepted here, then the requester gives up.
      final gaveUp = ShareJob.pair(
        dir: dir('ipad').path,
        addrs: ['127.0.0.1:$port'],
        name: 'iPad',
      );
      await waitFor(() => share.pairAsk, what: 'pairAsk3');
      share.answerPair(true);
      gaveUp.cancel();
      await waitFor(
        () => share.notice?.text == "iPad n'a pas confirmé l'association.",
        what: 'not confirmed ${share.notice?.text}',
      );

      // Declined, with the sender's error kind.
      final again = ShareJob.send(
        dir: '${root.path}/pc-data',
        addrs: ['127.0.0.1:$port'],
        name: 'Wetwork',
        tracks: [
          ShareTrack(
            path: '${pcMusic.path}/live.mp3',
            title: 'Soul (live)',
            artist: 'Puggy',
            album: '',
            durationMs: BigInt.from(60000),
          ),
        ],
      );
      await waitFor(
        () => share.incoming?.stage == IncomingStage.prompt,
        what: 'prompt2',
      );
      share.answer(false);
      final refused = await waitFor(
        () => again.status().phase == JobPhase.failed ? again.status() : null,
        what: 'again',
      );
      expect(refused.errorKind, 'declined');
      expect(shareErrorText(refused.errorKind, 'iPhone'), 'iPhone a refusé.');
      share.dispose();
    },
    skip: skip,
    timeout: const Timeout(Duration(minutes: 2)),
  );
}
