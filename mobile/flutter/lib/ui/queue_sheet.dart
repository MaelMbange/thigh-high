import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../app/app_state.dart';
import '../playback/queue.dart';
import 'common.dart';
import 'theme.dart';

/// The queue: what was heard (removable too, it only leaves the queue,
/// never the playlist), the track playing and what comes next.
Future<void> showQueueSheet(BuildContext context) => showModalBottomSheet<void>(
  context: context,
  useRootNavigator: true,
  isScrollControlled: true,
  backgroundColor: Colors.transparent,
  builder: (_) => DraggableScrollableSheet(
    initialChildSize: 0.75,
    minChildSize: 0.4,
    maxChildSize: 0.94,
    expand: false,
    builder: (context, scroll) => _QueueSheet(scroll: scroll),
  ),
);

class _QueueSheet extends StatelessWidget {
  const _QueueSheet({required this.scroll});

  final ScrollController scroll;

  @override
  Widget build(BuildContext context) {
    final app = context.watch<AppState>();
    final player = app.player;
    final queue = player.queue;
    final p = ThighColors.of(context);
    final items = queue.items;
    final history = queue.history;
    final upNext = queue.upNext;
    Widget header(String text, [Widget? trailing]) => Padding(
      padding: const EdgeInsets.fromLTRB(16, 20, 8, 6),
      child: Row(
        children: [
          Expanded(
            child: Text(
              text,
              style: const TextStyle(
                fontSize: 13,
                fontWeight: FontWeight.w600,
                color: Shade.info,
                letterSpacing: 0.4,
              ),
            ),
          ),
          ?trailing,
        ],
      ),
    );
    Widget row(int index, {bool current = false}) {
      final track = app.trackById(items[index]);
      if (track == null) return const SizedBox.shrink();
      final tile = ListTile(
        key: ValueKey('row$index${items[index]}'),
        onTap: current ? null : () => player.playQueued(index),
        tileColor: current ? Color.lerp(Shade.surface, p.primary, 0.18) : null,
        leading: CoverArt(track, size: 44, radius: 8),
        title: Text(
          track.title,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: TextStyle(
            fontSize: 15,
            fontWeight: current ? FontWeight.w600 : FontWeight.w500,
            color: current ? p.primary : Shade.text,
          ),
        ),
        subtitle: Text(
          track.artist ?? 'Artiste inconnu',
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: TextStyle(fontSize: 12, color: p.secondary),
        ),
        trailing: current
            ? PlayingBars(playing: player.playing, color: p.primary)
            : Text(formatDuration(track.duration), style: Txt.small),
      );
      if (current) return tile;
      return Dismissible(
        key: ValueKey('q$index${items[index]}${items.length}'),
        direction: DismissDirection.endToStart,
        background: Container(
          color: Shade.deleteRed,
          alignment: Alignment.centerRight,
          padding: const EdgeInsets.only(right: 20),
          child: const Text(
            'Retirer',
            style: TextStyle(color: Colors.white, fontWeight: FontWeight.w600),
          ),
        ),
        onDismissed: (_) => player.removeQueued(index),
        child: tile,
      );
    }

    final loop = switch (queue.repeat) {
      Repeat.off => null,
      Repeat.all => 'En boucle',
      Repeat.one => 'Ce morceau en boucle',
    };
    return ClipRRect(
      borderRadius: const BorderRadius.vertical(top: Radius.circular(12)),
      child: ColoredBox(
        color: Shade.surface,
        child: ListView(
          controller: scroll,
          padding: EdgeInsets.only(
            bottom: MediaQuery.paddingOf(context).bottom + 16,
          ),
          children: [
            Center(
              child: Container(
                margin: const EdgeInsets.only(top: 8),
                width: 36,
                height: 5,
                decoration: BoxDecoration(
                  color: const Color(0x73FFFFFF),
                  borderRadius: BorderRadius.circular(3),
                ),
              ),
            ),
            const Padding(
              padding: EdgeInsets.fromLTRB(16, 14, 16, 0),
              child: Text(
                "File d'attente",
                style: TextStyle(
                  fontSize: 20,
                  fontWeight: FontWeight.w700,
                  color: Shade.text,
                ),
              ),
            ),
            if (history.isNotEmpty) ...[
              header('DÉJÀ ÉCOUTÉS'),
              for (final i in history) row(i),
            ],
            if (queue.currentIndex >= 0) ...[
              header('EN COURS'),
              row(queue.currentIndex, current: true),
            ],
            header(
              'À SUIVRE',
              loop == null
                  ? null
                  : Padding(
                      padding: const EdgeInsets.only(right: 8),
                      child: Text(
                        loop,
                        style: TextStyle(fontSize: 12, color: p.primary),
                      ),
                    ),
            ),
            if (upNext.isEmpty)
              const Padding(
                padding: EdgeInsets.fromLTRB(16, 4, 16, 0),
                child: Text('Rien après ce morceau.', style: Txt.small),
              ),
            for (final i in upNext) row(i),
          ],
        ),
      ),
    );
  }
}
