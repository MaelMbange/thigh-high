import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../app/app_state.dart';
import '../library/filter.dart';
import '../library/search.dart';
import '../src/rust/api/text.dart';
import '../playback/controller.dart';
import 'common.dart';
import 'page.dart';
import 'share.dart';
import 'shell.dart';
import 'theme.dart';
import 'track_actions.dart';

/// "Tout": the whole library with search, quick chips, the filter sheet and
/// the genre detection banner.
class LibraryScreen extends StatefulWidget {
  const LibraryScreen({super.key});

  @override
  State<LibraryScreen> createState() => _LibraryScreenState();
}

class _LibraryScreenState extends State<LibraryScreen> {
  String _query = '';
  Filter? _filter;

  /// Checked tracks while selecting (long press), by id; null otherwise.
  Set<String>? _selection;

  void _toggle(String id) => setState(() {
    final s = _selection!;
    s.contains(id) ? s.remove(id) : s.add(id);
  });

  @override
  Widget build(BuildContext context) {
    final app = context.watch<AppState>();
    final p = ThighColors.of(context);
    final all = app.library;
    final filter = _filter;
    final tracks = all
        .where((t) => filter == null || filter.matches(t))
        .where((t) => matchesSearch(t, _query))
        .toList();
    final genres =
        filterValues(
            all,
            FilterField.genre,
          ).where((v) => v.$1 != FilterField.unknown).toList()
          ..sort((a, b) => b.$2.compareTo(a.$2));
    final artists =
        filterValues(
            all,
            FilterField.artist,
          ).where((v) => v.$1 != FilterField.unknown).toList()
          ..sort((a, b) => b.$2.compareTo(a.$2));
    final chips = [
      for (final g in genres.take(3)) Filter(FilterField.genre, g.$1),
      for (final a in artists.take(3)) Filter(FilterField.artist, a.$1),
    ];
    final selection = _selection;
    return CupertinoPageScaffold(
      backgroundColor: Shade.background,
      child: Stack(
        children: [
          IosPage(
            title: selectionTitle(selection?.length ?? 0, 'Tout'),
            previousTitle: 'Accueil',
            onRefresh: selection == null ? app.refresh : null,
            subtitle: Text(
              filter == null
                  ? trackCount(all.length)
                  : '${tracks.length} sur ${trackCount(all.length)}',
            ),
            actions: selection != null
                ? selectionActions(
                    context,
                    onAll: () => setState(
                      () => _selection = {for (final t in tracks) t.id},
                    ),
                    onDone: () => setState(() => _selection = null),
                  )
                : [
                    Stack(
                      children: [
                        BarButton(
                          icon: Icons.filter_list,
                          label: 'Filtrer',
                          onPressed: () async {
                            final picked = await showFilterSheet(
                              context,
                              _filter,
                            );
                            if (picked != null) {
                              setState(
                                () => _filter = picked.field == null
                                    ? null
                                    : picked.filter,
                              );
                            }
                          },
                        ),
                        if (filter != null)
                          Positioned(
                            right: 10,
                            top: 10,
                            child: Container(
                              width: 7,
                              height: 7,
                              decoration: BoxDecoration(
                                color: p.primary,
                                shape: BoxShape.circle,
                              ),
                            ),
                          ),
                      ],
                    ),
                    BarButton(
                      icon: Icons.add,
                      label: 'Ajouter de la musique',
                      color: p.primary,
                      onPressed: () => Shell.of(context).selectTab(2),
                    ),
                    BarButton(
                      icon: Icons.more_horiz,
                      label: "Plus d'options",
                      onPressed: () => _menu(context),
                    ),
                  ],
            slivers: [
              SliverToBoxAdapter(
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(16, 8, 16, 0),
                  child: CupertinoSearchTextField(
                    placeholder: 'Rechercher un titre, un artiste…',
                    onChanged: (v) => setState(() => _query = v),
                  ),
                ),
              ),
              SliverToBoxAdapter(
                child: SizedBox(
                  height: 44,
                  child: ListView(
                    scrollDirection: Axis.horizontal,
                    padding: const EdgeInsets.fromLTRB(16, 8, 16, 4),
                    children: [
                      if (filter != null && !chips.any((c) => _same(c, filter)))
                        _Chip(
                          label: _filterLabel(filter),
                          selected: true,
                          onTap: () => setState(() => _filter = null),
                          trailing: Icons.close,
                        ),
                      _Chip(
                        label: 'Tous',
                        selected: filter == null,
                        leading: filter == null ? Icons.check : null,
                        onTap: () => setState(() => _filter = null),
                      ),
                      for (final c in chips)
                        _Chip(
                          label: c.value,
                          dot: c.field == FilterField.genre
                              ? p.tertiary
                              : p.secondary,
                          selected: filter != null && _same(c, filter),
                          onTap: () => setState(
                            () => _filter = filter != null && _same(c, filter)
                                ? null
                                : c,
                          ),
                        ),
                    ],
                  ),
                ),
              ),
              if (app.genreTotal > 0 && !app.genreHidden)
                SliverToBoxAdapter(child: _GenreBanner(app: app)),
              SliverToBoxAdapter(
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(20, 6, 16, 4),
                  child: Row(
                    children: [
                      Expanded(
                        child: Text(
                          trackCount(tracks.length),
                          style: Txt.label.copyWith(color: p.primary),
                        ),
                      ),
                      PillButton(
                        icon: Icons.shuffle,
                        label: 'Aléatoire',
                        onPressed: tracks.isEmpty
                            ? null
                            : () =>
                                  app.player.shufflePlay(tracks, librarySource),
                      ),
                    ],
                  ),
                ),
              ),
              if (app.tracks != null && all.isEmpty)
                const SliverToBoxAdapter(
                  child: Padding(
                    padding: EdgeInsets.all(24),
                    child: Text(
                      'Aucun morceau pour l\'instant. Ajoute de la musique avec le +.',
                      style: TextStyle(color: Shade.info, fontSize: 14),
                    ),
                  ),
                ),
              SliverList.builder(
                itemCount: tracks.length,
                itemBuilder: (context, i) {
                  final row = TrackRow(
                    track: tracks[i],
                    selected: selection?.contains(tracks[i].id),
                    onTap: selection != null
                        ? () => _toggle(tracks[i].id)
                        : () => app.player.playList(
                            tracks,
                            tracks[i],
                            librarySource,
                          ),
                    onActions: () => showTrackActions(context, tracks[i]),
                    onLongPress: () =>
                        setState(() => _selection = {tracks[i].id}),
                  );
                  // No swipe while selecting.
                  if (selection != null) return row;
                  return Swipeable(
                    key: ValueKey(tracks[i].id),
                    onSend: () => quickSend(context, tracks[i]),
                    child: row,
                  );
                },
              ),
              if (selection != null)
                const SliverToBoxAdapter(child: SizedBox(height: 64)),
            ],
          ),
          if (selection != null)
            SelectionBar(
              count: selection.length,
              onSend: () => showSendTo(context, [
                for (final t in all)
                  if (selection.contains(t.id)) t,
              ]),
            ),
        ],
      ),
    );
  }

  bool _same(Filter a, Filter b) =>
      a.field == b.field && a.value.toLowerCase() == b.value.toLowerCase();

  Future<void> _menu(BuildContext context) async {
    final app = context.read<AppState>();
    final choice = await showCupertinoModalPopup<String>(
      context: context,
      builder: (context) => CupertinoActionSheet(
        actions: [
          CupertinoActionSheetAction(
            onPressed: () => Navigator.pop(context, 'refresh'),
            child: const Text('Actualiser'),
          ),
          CupertinoActionSheetAction(
            onPressed: () => Navigator.pop(context, 'genres'),
            child: const Text('Détecter les genres manquants'),
          ),
        ],
        cancelButton: CupertinoActionSheetAction(
          onPressed: () => Navigator.pop(context),
          child: const Text('Annuler'),
        ),
      ),
    );
    switch (choice) {
      case 'refresh':
        await app.refresh();
      case 'genres':
        await app.detectMissingGenres();
    }
  }
}

String _filterLabel(Filter f) {
  final value = f.value == FilterField.unknown ? 'Inconnu' : f.value;
  return switch (f.field) {
    FilterField.artist => 'Artiste : $value',
    FilterField.genre => 'Genre : $value',
    FilterField.album => 'Album : $value',
  };
}

class _Chip extends StatelessWidget {
  const _Chip({
    required this.label,
    required this.selected,
    required this.onTap,
    this.dot,
    this.leading,
    this.trailing,
  });

  final String label;
  final bool selected;
  final VoidCallback onTap;
  final Color? dot;
  final IconData? leading;
  final IconData? trailing;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    return Padding(
      padding: const EdgeInsets.only(right: 8),
      child: GestureDetector(
        onTap: onTap,
        child: Container(
          height: 32,
          padding: EdgeInsets.only(left: leading != null ? 8 : 12, right: 12),
          decoration: BoxDecoration(
            color: selected ? p.primary.withValues(alpha: 0.24) : null,
            borderRadius: BorderRadius.circular(10),
            border: selected ? null : Border.all(color: Shade.outlineVariant),
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              if (leading != null) ...[
                Icon(leading, size: 18, color: Shade.text),
                const SizedBox(width: 6),
              ],
              if (dot != null) ...[
                Container(
                  width: 8,
                  height: 8,
                  decoration: BoxDecoration(color: dot, shape: BoxShape.circle),
                ),
                const SizedBox(width: 6),
              ],
              Text(
                label,
                style: const TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w500,
                  color: Shade.text,
                ),
              ),
              if (trailing != null) ...[
                const SizedBox(width: 6),
                Icon(trailing, size: 16, color: Shade.text),
              ],
            ],
          ),
        ),
      ),
    );
  }
}

class _GenreBanner extends StatelessWidget {
  const _GenreBanner({required this.app});

  final AppState app;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    final t = p.tertiary;
    final progress = app.genreTotal == 0 ? 0.0 : app.genreDone / app.genreTotal;
    return Container(
      margin: const EdgeInsets.symmetric(horizontal: 16, vertical: 6),
      padding: const EdgeInsets.fromLTRB(12, 8, 4, 8),
      decoration: BoxDecoration(
        color: t.withValues(alpha: 0.1),
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: t.withValues(alpha: 0.25)),
      ),
      child: Row(
        children: [
          SizedBox(
            width: 28,
            height: 28,
            child: Stack(
              alignment: Alignment.center,
              children: [
                SizedBox(
                  width: 28,
                  height: 28,
                  child: CircularProgressIndicator(strokeWidth: 2, color: t),
                ),
                Icon(Icons.graphic_eq, size: 16, color: t),
              ],
            ),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  'Détection des genres : ${app.genreDone} / ${app.genreTotal}',
                  style: Txt.label.copyWith(color: Shade.text),
                ),
                const SizedBox(height: 6),
                ClipRRect(
                  borderRadius: BorderRadius.circular(2),
                  child: LinearProgressIndicator(
                    value: progress,
                    minHeight: 3,
                    color: t,
                    backgroundColor: t.withValues(alpha: 0.2),
                  ),
                ),
              ],
            ),
          ),
          IconButton(
            onPressed: app.hideGenreBanner,
            icon: const Icon(
              Icons.close,
              color: Shade.info,
              semanticLabel: 'Masquer',
            ),
          ),
        ],
      ),
    );
  }
}

/// What the filter sheet returns: a filter, or "Tout afficher" (field null).
class FilterChoice {
  const FilterChoice(this.filter)
    : field = filter == null ? null : FilterField.artist;

  final Filter? filter;
  final FilterField? field;
}

/// The filter sheet: Artiste / Genre / Album with counts, a search, A–Z or
/// "Plus de morceaux", and "Tout afficher".
Future<FilterChoice?> showFilterSheet(BuildContext context, Filter? current) =>
    showCupertinoModalPopup<FilterChoice>(
      context: context,
      builder: (_) => _FilterSheet(current: current),
    );

class _FilterSheet extends StatefulWidget {
  const _FilterSheet({this.current});

  final Filter? current;

  @override
  State<_FilterSheet> createState() => _FilterSheetState();
}

class _FilterSheetState extends State<_FilterSheet> {
  late FilterField _field = widget.current?.field ?? FilterField.artist;
  String _query = '';
  bool _byCount = false;

  @override
  Widget build(BuildContext context) {
    final app = context.watch<AppState>();
    final p = ThighColors.of(context);
    final all = app.library;
    var values = filterValues(all, _field)
        .where((v) => searchKey(text: v.$1).contains(searchKey(text: _query)))
        .toList();
    if (_byCount) {
      values = [...values]
        ..sort((a, b) {
          if (a.$1 == FilterField.unknown) return 1;
          if (b.$1 == FilterField.unknown) return -1;
          return b.$2.compareTo(a.$2);
        });
    }
    final height = MediaQuery.of(context).size.height * 0.75;
    return Container(
      height: height,
      decoration: BoxDecoration(
        color: Color.lerp(Shade.surfaceLow, p.primary, 0.06),
        borderRadius: const BorderRadius.vertical(top: Radius.circular(16)),
      ),
      child: Material(
        type: MaterialType.transparency,
        child: Column(
          children: [
            const SizedBox(height: 8),
            Container(
              width: 36,
              height: 5,
              decoration: BoxDecoration(
                color: Colors.white.withValues(alpha: 0.3),
                borderRadius: BorderRadius.circular(3),
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 12, 16, 8),
              child: CupertinoSlidingSegmentedControl<FilterField>(
                groupValue: _field,
                thumbColor: p.primary.withValues(alpha: 0.5),
                onValueChanged: (f) => setState(() => _field = f ?? _field),
                children: {
                  for (final f in FilterField.values)
                    f: Text(
                      '${_name(f)} ${filterValues(all, f).length}',
                      style: const TextStyle(fontSize: 13, color: Shade.text),
                    ),
                },
              ),
            ),
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              child: CupertinoSearchTextField(
                placeholder: 'Rechercher',
                onChanged: (v) => setState(() => _query = v),
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(8, 4, 8, 0),
              child: Row(
                children: [
                  CupertinoButton(
                    onPressed: () => setState(() => _byCount = !_byCount),
                    child: Text(
                      _byCount ? 'Plus de morceaux' : 'A–Z',
                      style: TextStyle(color: p.primary, fontSize: 15),
                    ),
                  ),
                  const Spacer(),
                  CupertinoButton(
                    onPressed: () =>
                        Navigator.pop(context, const FilterChoice(null)),
                    child: Text(
                      'Tout afficher',
                      style: TextStyle(color: p.primary, fontSize: 15),
                    ),
                  ),
                ],
              ),
            ),
            Expanded(
              child: ListView.builder(
                itemCount: values.length,
                itemBuilder: (context, i) {
                  final (value, count) = values[i];
                  final unknown = value == FilterField.unknown;
                  final selected =
                      widget.current?.field == _field &&
                      widget.current?.value.toLowerCase() ==
                          value.toLowerCase();
                  final mark = _field == FilterField.genre
                      ? p.tertiary
                      : p.secondary;
                  return GestureDetector(
                    behavior: HitTestBehavior.opaque,
                    onTap: () => Navigator.pop(
                      context,
                      FilterChoice(Filter(_field, value)),
                    ),
                    child: Container(
                      height: 56,
                      margin: const EdgeInsets.symmetric(horizontal: 8),
                      padding: const EdgeInsets.symmetric(horizontal: 8),
                      decoration: selected
                          ? BoxDecoration(
                              color: p.primary.withValues(alpha: 0.13),
                              borderRadius: BorderRadius.circular(12),
                            )
                          : null,
                      child: Row(
                        children: [
                          if (_field == FilterField.album)
                            CoverArt(
                              all
                                  .where(
                                    (t) =>
                                        FilterField.album
                                            .value(t)
                                            .toLowerCase() ==
                                        value.toLowerCase(),
                                  )
                                  .firstOrNull,
                              size: 40,
                            )
                          else
                            Container(
                              width: 40,
                              height: 40,
                              alignment: Alignment.center,
                              decoration: BoxDecoration(
                                color: mark.withValues(
                                  alpha: unknown ? 0.08 : 0.2,
                                ),
                                shape: BoxShape.circle,
                              ),
                              child: Text(
                                unknown
                                    ? '?'
                                    : value.characters.first.toUpperCase(),
                                style: TextStyle(
                                  color: unknown ? Shade.info : mark,
                                  fontWeight: FontWeight.w600,
                                ),
                              ),
                            ),
                          const SizedBox(width: 12),
                          Expanded(
                            child: Text(
                              unknown ? 'Inconnu' : value,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: TextStyle(
                                fontSize: 16,
                                color: unknown ? Shade.info : Shade.text,
                                fontStyle: unknown
                                    ? FontStyle.italic
                                    : FontStyle.normal,
                              ),
                            ),
                          ),
                          Text('$count', style: Txt.small),
                          if (selected) ...[
                            const SizedBox(width: 8),
                            Icon(Icons.check, color: p.primary, size: 20),
                          ],
                        ],
                      ),
                    ),
                  );
                },
              ),
            ),
          ],
        ),
      ),
    );
  }

  String _name(FilterField f) => switch (f) {
    FilterField.artist => 'Artiste',
    FilterField.genre => 'Genre',
    FilterField.album => 'Album',
  };
}
