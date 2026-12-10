import 'dart:io';

import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:path_provider/path_provider.dart';
import 'package:provider/provider.dart';

import 'app/app_state.dart';
import 'app/settings.dart';
import 'app/share_state.dart';
import 'library/library.dart';
import 'library/listening.dart';
import 'library/playlists.dart';
import 'playback/controller.dart';
import 'src/rust/api/player.dart';
import 'src/rust/frb_generated.dart';
import 'ui/page.dart';
import 'ui/shell.dart';
import 'ui/theme.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  await RustLib.init();
  final support = await getApplicationSupportDirectory();
  await support.create(recursive: true);
  File file(String name) =>
      File('${support.path}${Platform.pathSeparator}$name');
  // THIGH_HIGH_MUSIC points a desktop test run at a folder of tracks.
  final override = Platform.environment['THIGH_HIGH_MUSIC'];
  final music = override == null ? await musicDirectory() : Directory(override);
  final listening = ListeningStore(file('listening.json'));
  final app = AppState(
    musicDir: music,
    playlists: PlaylistStore(file('playlists.json')),
    listening: listening,
    settings: Settings(file('settings.json')),
    player: PlayerController(
      engine: AudioEngine.create(),
      queueFile: file('queue.json'),
      listening: listening,
    ),
  );
  SystemChrome.setSystemUIOverlayStyle(SystemUiOverlayStyle.light);
  final share = ShareState(app: app, dataDir: support);
  runApp(
    MultiProvider(
      providers: [
        ChangeNotifierProvider.value(value: app),
        ChangeNotifierProvider.value(value: share),
      ],
      child: const ThighHighApp(),
    ),
  );
  await app.refresh();
  app.player.restore();
  await share.start();
}

class ThighHighApp extends StatelessWidget {
  const ThighHighApp({super.key});

  @override
  Widget build(BuildContext context) {
    final palette = context.select<AppState, Palette>((a) => a.palette);
    return MaterialApp(
      title: 'thigh-high',
      debugShowCheckedModeBanner: false,
      theme: themeFor(Palette.fallback),
      builder: (context, child) => AnimatedThighColors(
        palette: palette,
        child: Builder(
          builder: (context) => CupertinoTheme(
            data: cupertinoThemeFor(ThighColors.of(context)),
            child: child!,
          ),
        ),
      ),
      home: const Shell(),
    );
  }
}
