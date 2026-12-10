// The sharing screens on the real widgets, with the real Rust core: select
// by long press, open "Envoyer vers…", receive a playlist from a "PC" through
// the prompt, then Appareils. Needs the Rust library built
// (cargo build -p thigh_high_flutter) and ffmpeg; skipped otherwise.
import 'dart:io';

import 'package:flutter_rust_bridge/flutter_rust_bridge_for_generated.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';
import 'package:thigh_high/app/app_state.dart';
import 'package:thigh_high/app/settings.dart';
import 'package:thigh_high/app/share_state.dart';
import 'package:thigh_high/library/listening.dart';
import 'package:thigh_high/library/playlists.dart';
import 'package:thigh_high/playback/controller.dart';
import 'package:thigh_high/src/rust/api/player.dart';
import 'package:thigh_high/src/rust/api/share.dart';
import 'package:thigh_high/src/rust/frb_generated.dart';
import 'package:thigh_high/ui/library_screen.dart';
import 'package:thigh_high/ui/share.dart';
import 'package:thigh_high/ui/theme.dart';

final lib = File('../../target/debug/libthigh_high_flutter.so');

void main() {
  final skip =
      !lib.existsSync() || Process.runSync('which', ['ffmpeg']).exitCode != 0;

  testWidgets('select, send sheet, incoming prompt, devices', (tester) async {
    tester.view.physicalSize = const Size(1170, 2532);
    tester.view.devicePixelRatio = 3;
    late AppState app;
    late ShareState share;
    late Directory root;
    await tester.runAsync(() async {
      await RustLib.init(
        externalLibrary: ExternalLibrary.open(lib.absolute.path),
      );
      root = Directory.systemTemp.createTempSync('share-ui');
      Directory dir(String name) =>
          Directory('${root.path}/$name')..createSync(recursive: true);
      final music = dir('music');
      final data = dir('data');
      final pc = dir('pc-music');
      for (final (d, name, title) in [
        (music, 'a', 'Blue Hour'),
        (music, 'b', 'Dulux Trade'),
        (pc, 'c', 'Gang Gang'),
      ]) {
        Process.runSync('ffmpeg', [
          '-loglevel',
          'error',
          '-f',
          'lavfi',
          '-i',
          'sine=duration=2',
          '-metadata',
          'title=$title',
          '-metadata',
          'artist=Puggy',
          '${d.path}/$name.mp3',
        ]);
      }
      File f(String n) => File('${data.path}/$n');
      final listening = ListeningStore(f('listening.json'));
      app = AppState(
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
      share = ShareState(app: app, dataDir: data);
      await share.start();
    });

    final nav = GlobalKey<NavigatorState>();
    await tester.pumpWidget(
      MultiProvider(
        providers: [
          ChangeNotifierProvider.value(value: app),
          ChangeNotifierProvider.value(value: share),
        ],
        child: MaterialApp(
          navigatorKey: nav,
          theme: themeFor(Palette.fallback),
          home: ThighColors(
            palette: Palette.fallback,
            child: const IncomingWatcher(
              child: Scaffold(body: LibraryScreen()),
            ),
          ),
        ),
      ),
    );
    Future<void> settle([int times = 6]) async {
      for (var i = 0; i < times; i++) {
        await tester.runAsync(
          () => Future<void>.delayed(const Duration(milliseconds: 60)),
        );
        await tester.pump(const Duration(milliseconds: 300));
      }
    }

    await settle();
    expect(find.text('Blue Hour'), findsOneWidget);

    // Long press: selection with that track; "Tout": both.
    await tester.longPress(find.text('Blue Hour'));
    await tester.pump();
    expect(find.text('1 sélectionné'), findsWidgets);
    expect(find.text('Envoyer vers… (1)'), findsOneWidget);
    await tester.tap(find.text('Tout'));
    await tester.pump();
    expect(find.text('2 sélectionnés'), findsWidgets);
    await tester.tap(find.text('Envoyer vers… (2)'));
    await settle(3);
    expect(find.text('Envoyer 2 morceaux'), findsOneWidget);
    expect(find.text('Recherche des appareils sur le Wi-Fi…'), findsOneWidget);
    await tester.tap(find.text('Annuler').last);
    await settle(3);
    await tester.tap(find.text('OK'));
    await tester.pump();
    expect(find.text('Tout'), findsWidgets);

    // A "PC" pairs and sends a playlist: the prompt shows over the page.
    late ShareJob job;
    await tester.runAsync(() async {
      final code = await share.openPairing();
      job = ShareJob.send(
        dir: '${root.path}/pc-data',
        addrs: ['127.0.0.1:${share.port}'],
        name: 'Wetwork',
        playlist: 'Gang Gang',
        tracks: [
          ShareTrack(
            path: '${root.path}/pc-music/c.mp3',
            title: 'Gang Gang',
            artist: 'Vienna I',
            album: '',
            durationMs: BigInt.from(2000),
          ),
        ],
      );
      while (job.status().phase != JobPhase.needsCode) {
        await Future<void>.delayed(const Duration(milliseconds: 30));
      }
      job.submitCode(code: code!);
    });
    for (var i = 0; i < 30 && find.text('Accepter').evaluate().isEmpty; i++) {
      await settle(1);
    }
    expect(
      find.textContaining("Wetwork veut t'envoyer 1 morceau"),
      findsOneWidget,
    );
    expect(find.text('Playlist « Gang Gang »'), findsOneWidget);
    expect(find.text('Toujours accepter de cet appareil'), findsOneWidget);
    await settle(3); // the sheet slides in
    await tester.tap(find.text('Accepter'));
    for (
      var i = 0;
      i < 30 && find.text('Reçu de Wetwork').evaluate().isEmpty;
      i++
    ) {
      await settle(1);
    }
    expect(
      find.text('Reçu de Wetwork'),
      findsOneWidget,
      reason:
          '${share.incoming?.stage} ${job.status().phase} ${job.status().errorKind}',
    );
    expect(find.text('1 reçu'), findsOneWidget);
    expect(find.text('Voir la playlist'), findsOneWidget);
    await tester.tap(find.text('Fermer'));
    await settle(2);
    expect(find.text('Gang Gang'), findsOneWidget);
    expect(app.userPlaylists.single.name, 'Gang Gang');

    // Appareils: the PC, with its switch and "Oublier".
    nav.currentState!.push(
      MaterialPageRoute<void>(
        builder: (_) => ThighColors(
          palette: Palette.fallback,
          child: const Scaffold(body: DevicesScreen()),
        ),
      ),
    );
    await settle(3);
    expect(find.text('APPAREILS ASSOCIÉS · 1'), findsOneWidget);
    expect(find.text('Wetwork'), findsOneWidget);
    expect(find.text('Accepter automatiquement'), findsOneWidget);
    await tester.runAsync(() async {
      share.dispose();
    });
  }, skip: skip);
}
