import 'dart:ui';

import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../app/app_state.dart';
import 'add_music.dart';
import 'home.dart';
import 'mini_player.dart';
import 'page.dart';
import 'playlists.dart';
import 'share.dart';
import 'theme.dart';

/// The app's frame: three tabs, each with its own page stack (the iOS way:
/// switching tabs keeps where you were), the floating mini player and the
/// cover-tinted tab bar.
class Shell extends StatefulWidget {
  const Shell({super.key});

  static ShellState of(BuildContext context) =>
      context.findAncestorStateOfType<ShellState>()!;

  @override
  State<Shell> createState() => ShellState();
}

class ShellState extends State<Shell> {
  int _tab = 0;
  final _navigators = List.generate(3, (_) => GlobalKey<NavigatorState>());

  static const _roots = <Widget>[
    HomeScreen(),
    PlaylistsTab(),
    AddMusicScreen(),
  ];

  /// Shows a tab; tapping the tab already shown goes back to its first page.
  void selectTab(int index) {
    if (index == _tab) {
      _navigators[index].currentState?.popUntil((r) => r.isFirst);
    } else {
      setState(() => _tab = index);
    }
  }

  /// Shows a tab and opens a page on top of its first one.
  void open(int index, Widget page) {
    setState(() => _tab = index);
    final nav = _navigators[index].currentState;
    nav?.popUntil((r) => r.isFirst);
    nav?.push(CupertinoPageRoute<void>(builder: (_) => page));
  }

  @override
  Widget build(BuildContext context) {
    final hasTrack = context.select<AppState, bool>(
      (a) => a.player.current != null,
    );
    final safe = MediaQuery.paddingOf(context).bottom;
    final tabHeight = 49 + safe;
    final pad = tabHeight + (hasTrack ? 64 + 6 + 8 : 8);
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) async {
        if (didPop) return;
        final nav = _navigators[_tab].currentState;
        if (nav != null && await nav.maybePop()) return;
        if (_tab != 0) setState(() => _tab = 0);
      },
      child: IncomingWatcher(
        bottom: pad + 8,
        child: Scaffold(
          backgroundColor: Shade.background,
          body: Stack(
            children: [
              BottomPad(
                height: pad,
                child: IndexedStack(
                  index: _tab,
                  children: [
                    for (var i = 0; i < 3; i++)
                      HeroControllerScope.none(
                        child: Navigator(
                          key: _navigators[i],
                          onGenerateRoute: (settings) => MaterialPageRoute(
                            settings: settings,
                            builder: (_) => _roots[i],
                          ),
                        ),
                      ),
                  ],
                ),
              ),
              if (hasTrack)
                Positioned(
                  left: 8,
                  right: 8,
                  bottom: tabHeight + 6,
                  height: 64,
                  child: const MiniPlayer(),
                ),
              Positioned(
                left: 0,
                right: 0,
                bottom: 0,
                height: tabHeight,
                child: _TabBar(selected: _tab, onSelect: selectTab),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _TabBar extends StatelessWidget {
  const _TabBar({required this.selected, required this.onSelect});

  final int selected;
  final ValueChanged<int> onSelect;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    Widget tab(int i, IconData icon, IconData active, String label) {
      final on = i == selected;
      final color = on ? p.primary : Shade.info;
      return Expanded(
        child: Semantics(
          button: true,
          selected: on,
          label: label,
          child: GestureDetector(
            behavior: HitTestBehavior.opaque,
            onTap: () => onSelect(i),
            child: SizedBox(
              height: 49,
              child: ExcludeSemantics(
                child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    Icon(on ? active : icon, size: 26, color: color),
                    const SizedBox(height: 2),
                    Text(
                      label,
                      style: TextStyle(
                        fontSize: 10,
                        color: color,
                        fontWeight: on ? FontWeight.w600 : FontWeight.w500,
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      );
    }

    return ClipRect(
      child: BackdropFilter(
        filter: ImageFilter.blur(sigmaX: 20, sigmaY: 20),
        child: DecoratedBox(
          decoration: BoxDecoration(
            color: barTint(p).withValues(alpha: 0.94),
            border: const Border(
              top: BorderSide(color: Color(0x24FFFFFF), width: 0.5),
            ),
          ),
          child: Align(
            alignment: Alignment.topCenter,
            child: Row(
              children: [
                tab(0, Icons.home_outlined, Icons.home_rounded, 'Accueil'),
                tab(1, Icons.queue_music, Icons.queue_music, 'Playlists'),
                tab(
                  2,
                  Icons.library_add_outlined,
                  Icons.library_add,
                  'Ajouter',
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
