import 'dart:async';
import 'dart:io';
import 'dart:ui';

import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../app/app_state.dart';
import '../app/share_state.dart';
import '../library/track.dart';
import '../src/rust/api/share.dart';
import 'common.dart';
import 'dialogs.dart';
import 'page.dart';
import 'playlists.dart';
import 'shell.dart';
import 'theme.dart';

// Track sharing (docs/share.md), drawn as the validated mockups (Design
// canvas, section "13 · Partage"): the grouped, blurred sheets of the
// track actions.

// ---------------------------------------------------------------- pieces

class _Group extends StatelessWidget {
  const _Group(this.children);

  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    final sheet = Color.lerp(
      Shade.surface,
      p.primary,
      0.07,
    )!.withValues(alpha: 0.96);
    return ClipRRect(
      borderRadius: BorderRadius.circular(14),
      child: BackdropFilter(
        filter: ImageFilter.blur(sigmaX: 30, sigmaY: 30),
        child: ColoredBox(
          color: sheet,
          child: Material(
            type: MaterialType.transparency,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: children,
            ),
          ),
        ),
      ),
    );
  }
}

class _Divider extends StatelessWidget {
  const _Divider();

  @override
  Widget build(BuildContext context) => Container(
    height: 0.5,
    color: ThighColors.of(context).primary.withValues(alpha: 0.18),
  );
}

Widget _button(
  String label,
  VoidCallback onTap, {
  bool danger = false,
  bool bold = true,
  Color? color,
}) => CupertinoButton(
  minimumSize: const Size(double.infinity, 56),
  onPressed: onTap,
  child: Text(
    label,
    style: TextStyle(
      fontSize: 17,
      fontWeight: bold ? FontWeight.w600 : FontWeight.w400,
      color: color ?? (danger ? Shade.deleteRed : Shade.text),
    ),
  ),
);

/// The sheets' frame: groups stacked at the bottom, above the home bar.
class _Sheet extends StatelessWidget {
  const _Sheet(this.groups);

  final List<Widget> groups;

  @override
  Widget build(BuildContext context) => SafeArea(
    child: Padding(
      padding: EdgeInsets.fromLTRB(
        8,
        0,
        8,
        8 + MediaQuery.viewInsetsOf(context).bottom,
      ),
      child: ConstrainedBox(
        constraints: BoxConstraints(
          maxHeight: MediaQuery.sizeOf(context).height * 0.85,
        ),
        child: SingleChildScrollView(
          reverse: true,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              for (var i = 0; i < groups.length; i++) ...[
                if (i > 0) const SizedBox(height: 8),
                groups[i],
              ],
            ],
          ),
        ),
      ),
    ),
  );
}

Widget _header(Widget thumb, String title, String sub) => Padding(
  padding: const EdgeInsets.fromLTRB(14, 12, 12, 12),
  child: Row(
    children: [
      thumb,
      const SizedBox(width: 14),
      Expanded(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              title,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(
                fontSize: 16,
                fontWeight: FontWeight.w600,
                color: Shade.text,
              ),
            ),
            const SizedBox(height: 3),
            Text(
              sub,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(fontSize: 13, color: Shade.info),
            ),
          ],
        ),
      ),
    ],
  ),
);

class _Tile extends StatelessWidget {
  const _Tile(this.icon, {this.filled = false, this.size = 40});

  final IconData icon;
  final bool filled;
  final double size;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    return Container(
      width: size,
      height: size,
      decoration: BoxDecoration(
        color: filled ? p.primary : p.primary.withValues(alpha: 0.2),
        borderRadius: BorderRadius.circular(size / 4),
      ),
      child: Icon(
        icon,
        size: size / 2,
        color: filled ? contentOn(p.primary) : p.primary,
      ),
    );
  }
}

IconData osIcon(String os) => switch (os) {
  'pc' => Icons.computer,
  'ios' => Icons.phone_iphone,
  _ => Icons.phone_android,
};

String osName(String os) => switch (os) {
  'pc' => 'PC',
  'ios' => 'iPhone',
  _ => 'Android',
};

Widget _groupLabel(BuildContext context, String text) => Padding(
  padding: const EdgeInsets.fromLTRB(14, 10, 14, 8),
  child: Text(
    text,
    style: TextStyle(
      fontSize: 13,
      fontWeight: FontWeight.w600,
      color: ThighColors.of(context).primary,
    ),
  ),
);

class _DeviceRow extends StatelessWidget {
  const _DeviceRow(this.device, {required this.onTap, this.busy = false});

  final NearDevice device;
  final VoidCallback onTap;
  final bool busy;

  @override
  Widget build(BuildContext context) {
    final paired = context.read<ShareState>().isPaired(device);
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        const _Divider(),
        InkWell(
          onTap: busy ? null : onTap,
          child: Padding(
            padding: const EdgeInsets.fromLTRB(14, 10, 10, 10),
            child: Row(
              children: [
                _Tile(osIcon(device.os)),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        device.name,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(fontSize: 17, color: Shade.text),
                      ),
                      const SizedBox(height: 2),
                      Row(
                        children: [
                          Text(
                            osName(device.os),
                            style: const TextStyle(
                              fontSize: 13,
                              color: Shade.info,
                            ),
                          ),
                          if (!paired) ...const [
                            Text(
                              ' · ',
                              style: TextStyle(fontSize: 13, color: Shade.info),
                            ),
                            Icon(Icons.lock, size: 12, color: Shade.info),
                            Text(
                              ' Code à taper',
                              style: TextStyle(fontSize: 13, color: Shade.info),
                            ),
                          ],
                        ],
                      ),
                    ],
                  ),
                ),
                busy
                    ? const CupertinoActivityIndicator()
                    : const Icon(
                        Icons.chevron_right,
                        color: Shade.info,
                        size: 22,
                      ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}

/// Six boxes over a hidden numeric field.
class _CodeEntry extends StatefulWidget {
  const _CodeEntry({super.key, required this.onDone});

  final ValueChanged<String> onDone;

  @override
  State<_CodeEntry> createState() => _CodeEntryState();
}

class _CodeEntryState extends State<_CodeEntry> {
  final _controller = TextEditingController();
  final _focus = FocusNode();

  @override
  void dispose() {
    _controller.dispose();
    _focus.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    final typed = _controller.text;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        GestureDetector(
          onTap: _focus.requestFocus,
          child: Stack(
            children: [
              Offstage(
                offstage: false,
                child: SizedBox(
                  height: 1,
                  child: Opacity(
                    opacity: 0,
                    child: CupertinoTextField(
                      controller: _controller,
                      focusNode: _focus,
                      autofocus: true,
                      keyboardType: TextInputType.number,
                      inputFormatters: [
                        FilteringTextInputFormatter.digitsOnly,
                        LengthLimitingTextInputFormatter(6),
                      ],
                      onChanged: (_) => setState(() {}),
                      onSubmitted: (v) {
                        if (v.length == 6) widget.onDone(v);
                      },
                    ),
                  ),
                ),
              ),
              Row(
                children: [
                  for (var i = 0; i < 6; i++) ...[
                    if (i > 0) const SizedBox(width: 8),
                    Expanded(
                      child: Container(
                        height: 54,
                        alignment: Alignment.center,
                        decoration: BoxDecoration(
                          color: Shade.surfaceHigh,
                          borderRadius: BorderRadius.circular(12),
                          border: Border.all(
                            color: i == typed.length
                                ? p.primary
                                : Shade.outlineVariant,
                            width: i == typed.length ? 2 : 1,
                          ),
                        ),
                        child: Text(
                          i < typed.length ? typed[i] : '',
                          style: const TextStyle(
                            fontSize: 24,
                            fontWeight: FontWeight.w500,
                            color: Shade.text,
                          ),
                        ),
                      ),
                    ),
                  ],
                ],
              ),
            ],
          ),
        ),
        const SizedBox(height: 12),
        const Row(
          children: [
            Icon(Icons.lock, size: 13, color: Shade.info),
            SizedBox(width: 6),
            Expanded(
              child: Text(
                "Il n'est demandé qu'une fois pour cet appareil.",
                style: Txt.small,
              ),
            ),
          ],
        ),
        const SizedBox(height: 18),
        Row(
          children: [
            Expanded(
              child: PillButton(
                icon: Icons.check,
                label: 'Valider',
                filled: true,
                onPressed: typed.length == 6
                    ? () => widget.onDone(typed)
                    : null,
              ),
            ),
          ],
        ),
      ],
    );
  }
}

/// "Code d'association" on the sending side.
Widget _codeGroup(
  BuildContext context,
  String device,
  String? error,
  ValueChanged<String> onDone, {
  bool busy = false,
}) => _Group([
  Padding(
    padding: const EdgeInsets.all(16),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            const _Tile(Icons.lock, size: 44),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text(
                    "Code d'association",
                    style: TextStyle(
                      fontSize: 17,
                      fontWeight: FontWeight.w600,
                      color: Shade.text,
                    ),
                  ),
                  const SizedBox(height: 2),
                  Text('Tape le code affiché sur $device', style: Txt.small),
                ],
              ),
            ),
            if (busy) const CupertinoActivityIndicator(),
          ],
        ),
        if (error != null) ...[
          const SizedBox(height: 10),
          Text(
            error,
            style: const TextStyle(fontSize: 14, color: Shade.deleteRed),
          ),
        ],
        const SizedBox(height: 18),
        // A new entry after a wrong code.
        _CodeEntry(key: ValueKey(error), onDone: onDone),
      ],
    ),
  ),
]);

Widget _bar(BuildContext context, double value, {double height = 8}) {
  final p = ThighColors.of(context);
  return ClipRRect(
    borderRadius: BorderRadius.circular(height / 2),
    child: LinearProgressIndicator(
      value: value.isFinite ? value.clamp(0, 1) : 0,
      minHeight: height,
      color: p.primary,
      backgroundColor: p.primary.withValues(alpha: 0.18),
    ),
  );
}

/// While Bonjour hasn't found anything.
class _Searching extends StatelessWidget {
  const _Searching();

  @override
  Widget build(BuildContext context) => const Padding(
    padding: EdgeInsets.fromLTRB(14, 14, 14, 14),
    child: Row(
      children: [
        CupertinoActivityIndicator(radius: 8),
        SizedBox(width: 10),
        Expanded(
          child: Text(
            'Recherche des appareils sur le Wi-Fi…',
            style: TextStyle(fontSize: 15, color: Shade.info),
          ),
        ),
      ],
    ),
  );
}

String _count(int n, String one, String many) => n == 1 ? '1 $one' : '$n $many';

// ---------------------------------------------------------- Envoyer vers…

/// The device picker, then the code, the transfer and the result, in one
/// sheet. `playlist` is given by "Envoyer la playlist" only.
Future<void> showSendTo(
  BuildContext context,
  List<Track> tracks, {
  String? playlist,
}) {
  if (tracks.isEmpty) return Future.value();
  return showCupertinoModalPopup<void>(
    context: context,
    builder: (_) =>
        _SendSheet(tracks: tracks, playlist: playlist, parent: context),
  );
}

class _SendSheet extends StatefulWidget {
  const _SendSheet({required this.tracks, this.playlist, required this.parent});

  final List<Track> tracks;
  final String? playlist;
  final BuildContext parent;

  @override
  State<_SendSheet> createState() => _SendSheetState();
}

class _SendSheetState extends State<_SendSheet> {
  ShareJob? _job;
  JobStatus? _status;
  NearDevice? _to;
  String? _error;
  Timer? _poll;
  late final int _bytes = widget.tracks.fold(0, (sum, t) {
    try {
      return sum + File(t.path).lengthSync();
    } catch (_) {
      return sum;
    }
  });
  DateTime? _started;

  @override
  void dispose() {
    _poll?.cancel();
    // Leaving the sheet (swipe down) while sending stops the sending.
    if (_job != null && !_over) _job!.cancel();
    super.dispose();
  }

  bool get _over =>
      _status?.phase == JobPhase.done || _status?.phase == JobPhase.failed;

  void _start(NearDevice to) {
    final share = context.read<ShareState>();
    setState(() {
      _to = to;
      _error = null;
      _started = null;
      _status = null;
      _job = share.send(to, widget.tracks, playlist: widget.playlist);
    });
    _poll?.cancel();
    _poll = Timer.periodic(const Duration(milliseconds: 200), (_) => _tick());
  }

  void _tick() {
    final job = _job;
    if (job == null || !mounted) return;
    final s = job.status();
    if (s.phase == JobPhase.transferring) _started ??= DateTime.now();
    setState(() => _status = s);
    if (s.phase == JobPhase.done) {
      _poll?.cancel();
      final to = s.peer ?? _to!.name;
      final parts = [
        _count(s.sent, 'envoyé', 'envoyés'),
        if (s.already > 0) _count(s.already, 'déjà présent', 'déjà présents'),
        if (s.failed > 0) _count(s.failed, 'échec', 'échecs'),
      ];
      Navigator.pop(context);
      toast(widget.parent, 'Envoyé à $to : ${parts.join(', ')}');
    } else if (s.phase == JobPhase.failed) {
      _poll?.cancel();
      if (s.errorKind == 'cancelled') {
        Navigator.pop(context);
        return;
      }
      setState(() {
        _error = shareErrorText(
          s.errorKind,
          s.peer ?? _to!.name,
          message: s.errorMessage,
        );
        _job = null;
      });
    }
  }

  Widget _thumb() {
    final t = widget.tracks;
    if (t.length == 1) return CoverArt(t.first, size: 60);
    return SizedBox(
      width: 60,
      height: 60,
      child: Stack(
        children: [
          Positioned(left: 10, top: 0, child: CoverArt(t[1], size: 48)),
          Positioned(left: 0, top: 10, child: CoverArt(t[0], size: 48)),
        ],
      ),
    );
  }

  (String, String) _titles() {
    final t = widget.tracks;
    final size = formatSize(_bytes);
    if (widget.playlist != null) {
      return (
        'Envoyer « ${widget.playlist} »',
        '${trackCount(t.length)} · $size',
      );
    }
    if (t.length == 1) {
      return (
        'Envoyer vers…',
        [t.first.title, ?t.first.artist, size].join(' · '),
      );
    }
    final names = t.take(3).map((x) => x.title).join(', ');
    final more = t.length > 3 ? ' et ${t.length - 3} autres' : '';
    return ('Envoyer ${t.length} morceaux', '$names$more · $size');
  }

  @override
  Widget build(BuildContext context) {
    final s = _status;
    final job = _job;
    if (job != null &&
        s != null &&
        (s.phase == JobPhase.needsCode || s.phase == JobPhase.pairing)) {
      final error = switch (s.codeError) {
        'wrong_code' => 'Code incorrect.',
        'code_changed' => shareErrorText('code_changed', _to!.name),
        _ => null,
      };
      return _Sheet([
        _codeGroup(
          context,
          _to!.name,
          error,
          (code) => job.submitCode(code: code),
          busy: s.phase == JobPhase.pairing,
        ),
        _Group([_button('Annuler', job.cancel)]),
      ]);
    }
    if (job != null &&
        s != null &&
        (s.phase == JobPhase.waiting || s.phase == JobPhase.transferring)) {
      return _sending(context, s, job);
    }
    return _picker(context, connecting: job != null);
  }

  Widget _picker(BuildContext context, {required bool connecting}) {
    final share = context.watch<ShareState>();
    final (mine, pairing) = share.pickable();
    final (title, sub) = _titles();
    return _Sheet([
      _Group([
        _header(_thumb(), title, sub),
        if (_error != null) ...[
          const _Divider(),
          Padding(
            padding: const EdgeInsets.fromLTRB(14, 10, 14, 10),
            child: Text(
              _error!,
              style: const TextStyle(fontSize: 14, color: Shade.deleteRed),
            ),
          ),
        ],
        if (mine.isNotEmpty) ...[
          const _Divider(),
          _groupLabel(context, 'Mes appareils'),
          for (final d in mine)
            _DeviceRow(d, busy: connecting && _to == d, onTap: () => _start(d)),
        ],
        if (pairing.isNotEmpty) ...[
          const _Divider(),
          _groupLabel(context, 'Associer un nouvel appareil'),
          for (final d in pairing)
            _DeviceRow(d, busy: connecting && _to == d, onTap: () => _start(d)),
        ],
        if (mine.isEmpty && pairing.isEmpty) ...[
          const _Divider(),
          const _Searching(),
        ],
        const _Divider(),
        const Padding(
          padding: EdgeInsets.fromLTRB(14, 10, 14, 12),
          child: Text(
            "Ton appareil n'est pas listé ? Sur lui, ouvre Paramètres › Appareils › Associer un appareil. L'autre appareil accepte chaque envoi.",
            style: Txt.small,
          ),
        ),
      ]),
      _Group([
        _button('Annuler', () {
          _job?.cancel();
          Navigator.pop(context);
        }),
      ]),
    ]);
  }

  Widget _sending(BuildContext context, JobStatus s, ShareJob job) {
    final p = ThighColors.of(context);
    final to = s.peer ?? _to!.name;
    final waiting = s.phase == JobPhase.waiting;
    final playlist = widget.playlist;
    final sub = waiting
        ? "En attente de l'accord de $to"
        : playlist != null
        ? 'Playlist « $playlist » · accepté'
        : 'Accepté';
    final index = s.index;
    final track = index < widget.tracks.length ? widget.tracks[index] : null;
    final done = s.bytesDone.toDouble();
    final total = s.bytes.toDouble();
    String? eta;
    final started = _started;
    if (started != null && done > 0 && total > done) {
      final elapsed = DateTime.now().difference(started).inMilliseconds / 1000;
      final left = (total - done) / (done / elapsed);
      if (elapsed > 1 && left.isFinite) {
        eta = left < 60
            ? 'environ ${left.ceil()} s'
            : 'environ ${(left / 60).ceil()} min';
      }
    }
    return _Sheet([
      _Group([
        Padding(
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  const _Tile(Icons.send, filled: true, size: 44),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          'Envoi vers $to',
                          style: const TextStyle(
                            fontSize: 17,
                            fontWeight: FontWeight.w600,
                            color: Shade.text,
                          ),
                        ),
                        Text(sub, style: Txt.small),
                      ],
                    ),
                  ),
                  if (waiting) const CupertinoActivityIndicator(),
                ],
              ),
              if (!waiting) ...[
                const SizedBox(height: 16),
                Row(
                  children: [
                    CoverArt(track, size: 52),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            track?.title ?? s.title,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                              fontSize: 16,
                              color: Shade.text,
                            ),
                          ),
                          Text(
                            track?.artist ?? '',
                            maxLines: 1,
                            style: TextStyle(fontSize: 13, color: p.secondary),
                          ),
                        ],
                      ),
                    ),
                    Text(
                      '${(s.filesDone + 1).clamp(1, s.files)} / ${s.files}',
                      style: TextStyle(
                        fontSize: 15,
                        fontWeight: FontWeight.w600,
                        color: p.primary,
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 14),
                _bar(context, total == 0 ? 0 : done / total),
                const SizedBox(height: 8),
                Row(
                  children: [
                    Expanded(
                      child: Text(
                        '${formatSize(done).replaceAll(' Mo', '')} / ${formatSize(total)}',
                        style: Txt.small,
                      ),
                    ),
                    if (eta != null) Text(eta, style: Txt.small),
                  ],
                ),
                if (widget.tracks.length > s.files) ...[
                  const SizedBox(height: 10),
                  Row(
                    children: [
                      const Icon(Icons.check, size: 14, color: Shade.info),
                      const SizedBox(width: 6),
                      Expanded(
                        child: Text(
                          '${widget.tracks.length - s.files} déjà présent${widget.tracks.length - s.files > 1 ? 's' : ''} sur $to : pas renvoyé${widget.tracks.length - s.files > 1 ? 's' : ''}',
                          style: Txt.small,
                        ),
                      ),
                    ],
                  ),
                ],
              ],
              const SizedBox(height: 6),
              const Text(
                "Garde l'app ouverte jusqu'à la fin de l'envoi.",
                style: Txt.small,
              ),
            ],
          ),
        ),
      ]),
      _Group([_button('Annuler', job.cancel, danger: true)]),
    ]);
  }
}

// ------------------------------------------------- Demande de réception

/// Shows the incoming prompt (and then the transfer and its result) over
/// whatever page is open, as soon as a paired device sends something.
class IncomingWatcher extends StatefulWidget {
  const IncomingWatcher({super.key, required this.child});

  final Widget child;

  @override
  State<IncomingWatcher> createState() => _IncomingWatcherState();
}

class _IncomingWatcherState extends State<IncomingWatcher> {
  BigInt? _shown;
  ShareState? _share;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final share = context.read<ShareState>();
    if (share != _share) {
      _share?.removeListener(_onShare);
      _share = share..addListener(_onShare);
    }
  }

  @override
  void dispose() {
    _share?.removeListener(_onShare);
    super.dispose();
  }

  void _onShare() {
    final incoming = _share?.incoming;
    if (incoming == null || incoming.id == _shown) return;
    _shown = incoming.id;
    final id = incoming.id;
    WidgetsBinding.instance.addPostFrameCallback((_) async {
      if (!mounted) return;
      await showCupertinoModalPopup<void>(
        context: context,
        barrierDismissible: false,
        builder: (_) => _IncomingSheet(id: id, parent: context),
      );
      final now = _share?.incoming;
      if (now != null && now.id == id && now.stage == IncomingStage.done) {
        _share?.closeIncoming();
      }
    });
  }

  @override
  Widget build(BuildContext context) => widget.child;
}

class _IncomingSheet extends StatefulWidget {
  const _IncomingSheet({required this.id, required this.parent});

  final BigInt id;
  final BuildContext parent;

  @override
  State<_IncomingSheet> createState() => _IncomingSheetState();
}

class _IncomingSheetState extends State<_IncomingSheet> {
  bool _always = false;
  bool _closing = false;
  late final Timer _clock = Timer.periodic(
    const Duration(seconds: 1),
    (_) => setState(() {}),
  );

  @override
  void initState() {
    super.initState();
    _clock;
  }

  @override
  void dispose() {
    _clock.cancel();
    super.dispose();
  }

  void _close() {
    if (_closing) return;
    _closing = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) Navigator.pop(context);
    });
  }

  @override
  Widget build(BuildContext context) {
    final share = context.watch<ShareState>();
    final incoming = share.incoming;
    if (incoming == null || incoming.id != widget.id) {
      _close();
      return const SizedBox();
    }
    return switch (incoming.stage) {
      IncomingStage.prompt => _prompt(context, share, incoming),
      IncomingStage.receiving => _receiving(context, share, incoming),
      IncomingStage.done => _done(context, share, incoming),
    };
  }

  Widget _covers(List<ShareItem> items, double size, double step) {
    final withCover = items.where((i) => i.cover != null).take(5).toList();
    if (withCover.isEmpty) return const SizedBox();
    return SizedBox(
      height: size,
      width: size + (withCover.length - 1) * step,
      child: Stack(
        children: [
          for (var i = 0; i < withCover.length; i++)
            Positioned(
              left: i * step,
              child: ClipRRect(
                borderRadius: BorderRadius.circular(8),
                child: Image.memory(
                  withCover[i].cover!,
                  width: size,
                  height: size,
                  fit: BoxFit.cover,
                ),
              ),
            ),
        ],
      ),
    );
  }

  Widget _prompt(BuildContext context, ShareState share, Incoming incoming) {
    final p = ThighColors.of(context);
    final offer = incoming.offer;
    final items = offer.items;
    final from = incoming.from;
    final have = items.where((i) => i.have).length;
    final left = incoming.deadline
        .difference(DateTime.now())
        .inSeconds
        .clamp(0, 60);
    final shown = items.where((i) => !i.have).take(3).toList();
    final more = items.where((i) => !i.have).length - shown.length;
    return _Sheet([
      _Group([
        Padding(
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  _Tile(osIcon(offer.device?.os ?? 'pc'), size: 44),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Text(
                      from,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 17,
                        fontWeight: FontWeight.w600,
                        color: Shade.text,
                      ),
                    ),
                  ),
                  Text(
                    '$left s',
                    style: TextStyle(
                      fontSize: 13,
                      fontWeight: FontWeight.w600,
                      color: p.primary,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 12),
              Text(
                "$from veut t'envoyer ${trackCount(items.length)} (${formatSize(offer.bytes.toDouble())})",
                style: const TextStyle(
                  fontSize: 20,
                  fontWeight: FontWeight.w600,
                  color: Shade.text,
                ),
              ),
              if (offer.playlist != null) ...[
                const SizedBox(height: 10),
                Row(
                  children: [
                    Icon(Icons.queue_music, size: 16, color: p.primary),
                    const SizedBox(width: 6),
                    Expanded(
                      child: Text(
                        'Playlist « ${offer.playlist} »',
                        style: TextStyle(
                          fontSize: 14,
                          fontWeight: FontWeight.w500,
                          color: p.primary,
                        ),
                      ),
                    ),
                  ],
                ),
              ],
              if (have > 0) ...[
                const SizedBox(height: 4),
                Row(
                  children: [
                    const Icon(Icons.check, size: 14, color: Shade.info),
                    const SizedBox(width: 6),
                    Text(
                      have == 1
                          ? '1 déjà présent, ne sera pas renvoyé'
                          : '$have déjà présents, ne seront pas renvoyés',
                      style: Txt.small,
                    ),
                  ],
                ),
              ],
              const SizedBox(height: 12),
              _covers(items.where((i) => !i.have).toList(), 48, 38),
              const SizedBox(height: 8),
              for (final t in shown)
                Text.rich(
                  TextSpan(
                    children: [
                      TextSpan(
                        text: t.title,
                        style: const TextStyle(color: Shade.text),
                      ),
                      if (t.artist.isNotEmpty)
                        TextSpan(
                          text: ' · ${t.artist}',
                          style: TextStyle(color: p.secondary),
                        ),
                    ],
                  ),
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(fontSize: 14),
                ),
              if (more > 0) Text('et $more autres', style: Txt.small),
              const SizedBox(height: 10),
              _bar(context, left / 60, height: 5),
            ],
          ),
        ),
        const _Divider(),
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 6, 10, 6),
          child: Row(
            children: [
              const Expanded(
                child: Text(
                  'Toujours accepter de cet appareil',
                  style: TextStyle(fontSize: 16, color: Shade.text),
                ),
              ),
              CupertinoSwitch(
                value: _always,
                activeTrackColor: p.primary,
                onChanged: (v) => setState(() => _always = v),
              ),
            ],
          ),
        ),
        const _Divider(),
        SizedBox(
          height: 56,
          child: Row(
            children: [
              Expanded(
                child: _button(
                  'Refuser',
                  () => share.answer(false),
                  danger: true,
                  bold: false,
                ),
              ),
              Container(width: 0.5, color: p.primary.withValues(alpha: 0.18)),
              Expanded(
                child: _button(
                  'Accepter',
                  () => share.answer(true, always: _always),
                  color: p.primary,
                ),
              ),
            ],
          ),
        ),
      ]),
    ]);
  }

  Widget _receiving(BuildContext context, ShareState share, Incoming incoming) {
    final p = ThighColors.of(context);
    final progress = incoming.progress;
    final items = incoming.offer.items;
    final index = progress?.index ?? 0;
    final item = index < items.length ? items[index] : null;
    final done = progress?.bytesDone.toDouble() ?? 0;
    final total = progress?.bytes.toDouble() ?? incoming.offer.bytes.toDouble();
    return _Sheet([
      _Group([
        Padding(
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  _Tile(
                    osIcon(incoming.offer.device?.os ?? 'pc'),
                    filled: true,
                    size: 44,
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          'Réception de ${incoming.from}',
                          style: const TextStyle(
                            fontSize: 17,
                            fontWeight: FontWeight.w600,
                            color: Shade.text,
                          ),
                        ),
                        if (incoming.offer.playlist != null)
                          Text(
                            'Playlist « ${incoming.offer.playlist} »',
                            style: Txt.small,
                          ),
                      ],
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 16),
              Row(
                children: [
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          item?.title ?? '',
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: const TextStyle(
                            fontSize: 16,
                            color: Shade.text,
                          ),
                        ),
                        Text(
                          item?.artist ?? '',
                          maxLines: 1,
                          style: TextStyle(fontSize: 13, color: p.secondary),
                        ),
                      ],
                    ),
                  ),
                  if (progress != null)
                    Text(
                      '${(progress.filesDone + 1).clamp(1, progress.files)} / ${progress.files}',
                      style: TextStyle(
                        fontSize: 15,
                        fontWeight: FontWeight.w600,
                        color: p.primary,
                      ),
                    ),
                ],
              ),
              const SizedBox(height: 14),
              _bar(context, total == 0 ? 0 : done / total),
              const SizedBox(height: 8),
              Text(
                '${formatSize(done).replaceAll(' Mo', '')} / ${formatSize(total)}',
                style: Txt.small,
              ),
              const SizedBox(height: 6),
              const Text(
                "Garde l'app ouverte jusqu'à la fin de l'envoi.",
                style: Txt.small,
              ),
            ],
          ),
        ),
      ]),
      _Group([_button('Annuler', share.cancelIncoming, danger: true)]),
    ]);
  }

  Widget _done(BuildContext context, ShareState share, Incoming incoming) {
    final p = ThighColors.of(context);
    final r = incoming.report;
    final cancelled =
        incoming.errorKind == 'cancelled' || (r?.cancelled ?? false);
    final failed = incoming.errorKind != null && !cancelled;
    final sent = r?.sent ?? 0;
    final already = r?.already ?? 0;
    final summary = [
      _count(sent, 'reçu', 'reçus'),
      if (already > 0) _count(already, 'déjà présent', 'déjà présents'),
      if ((r?.failed ?? 0) > 0) _count(r!.failed, 'échec', 'échecs'),
    ].join(', ');
    final playlist = incoming.offer.playlist;
    final playlistId = incoming.playlistId;
    return _Sheet([
      _Group([
        Padding(
          padding: const EdgeInsets.all(20),
          child: Column(
            children: [
              _Tile(
                cancelled || failed ? Icons.info_outline : Icons.check_circle,
                filled: !(cancelled || failed),
                size: 60,
              ),
              const SizedBox(height: 12),
              Text(
                'Reçu de ${incoming.from}',
                textAlign: TextAlign.center,
                style: const TextStyle(
                  fontSize: 20,
                  fontWeight: FontWeight.w700,
                  color: Shade.text,
                ),
              ),
              const SizedBox(height: 4),
              Text(
                summary,
                style: TextStyle(
                  fontSize: 16,
                  fontWeight: FontWeight.w600,
                  color: p.primary,
                ),
              ),
              if (cancelled || failed) ...[
                const SizedBox(height: 8),
                Text(
                  cancelled
                      ? "L'envoi a été annulé."
                      : shareErrorText(
                          incoming.errorKind,
                          incoming.from,
                          message: incoming.error,
                        ),
                  textAlign: TextAlign.center,
                  style: const TextStyle(fontSize: 14, color: Shade.info),
                ),
              ],
              if (!(cancelled || failed)) ...[
                const SizedBox(height: 14),
                _covers(incoming.offer.items, 44, 34),
                const SizedBox(height: 12),
                Text(
                  playlist != null
                      ? 'Ajoutés à ta bibliothèque et à la playlist « $playlist ».'
                      : 'Ajoutés à ta bibliothèque.',
                  textAlign: TextAlign.center,
                  style: const TextStyle(fontSize: 14, color: Shade.info),
                ),
              ],
              if (playlistId != null) ...[
                const SizedBox(height: 16),
                Row(
                  children: [
                    Expanded(
                      child: PillButton(
                        icon: Icons.queue_music,
                        label: 'Voir la playlist',
                        filled: true,
                        onPressed: () {
                          Navigator.pop(context);
                          share.closeIncoming();
                          Shell.of(widget.parent)
                              .open(1, PlaylistScreen(id: playlistId));
                        },
                      ),
                    ),
                  ],
                ),
              ],
            ],
          ),
        ),
      ]),
      _Group([
        _button('Fermer', () {
          Navigator.pop(context);
          share.closeIncoming();
        }),
      ]),
    ]);
  }
}

// ------------------------------------------------------------- Appareils

/// Paramètres › Appareils: receive or not, pair a device, paired devices.
class DevicesScreen extends StatelessWidget {
  const DevicesScreen({super.key, this.previousTitle = 'Paramètres'});

  final String previousTitle;

  @override
  Widget build(BuildContext context) {
    final app = context.watch<AppState>();
    final share = context.watch<ShareState>();
    final p = ThighColors.of(context);
    final s = app.settings;
    final paired = share.paired;
    Widget section(String text) => Padding(
      padding: const EdgeInsets.fromLTRB(32, 24, 16, 8),
      child: Text(
        text,
        style: TextStyle(
          fontSize: 13,
          fontWeight: FontWeight.w600,
          color: p.primary,
        ),
      ),
    );
    Widget card(List<Widget> children) => Container(
      margin: const EdgeInsets.symmetric(horizontal: 16),
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: Shade.surface,
        borderRadius: BorderRadius.circular(12),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: children,
      ),
    );
    Widget device(ShareDevice d, bool last) => Column(
      children: [
        Row(
          children: [
            _Tile(osIcon(d.os)),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    d.name,
                    style: const TextStyle(fontSize: 16, color: Shade.text),
                  ),
                  Text(osName(d.os), style: Txt.small),
                ],
              ),
            ),
            CupertinoButton(
              padding: const EdgeInsets.symmetric(horizontal: 4),
              onPressed: () async {
                if (await confirm(
                  context,
                  title: 'Oublier « ${d.name} » ?',
                  message: "Il faudra l'associer à nouveau, avec un code, pour échanger des morceaux.",
                  action: 'Oublier',
                )) {
                  await share.forget(d);
                }
              },
              child: const Text(
                'Oublier',
                style: TextStyle(fontSize: 15, color: Shade.deleteRed),
              ),
            ),
          ],
        ),
        const SizedBox(height: 8),
        Row(
          children: [
            const SizedBox(width: 52),
            const Expanded(
              child: Text(
                'Accepter automatiquement',
                style: TextStyle(fontSize: 15, color: Shade.text),
              ),
            ),
            CupertinoSwitch(
              value: d.autoAccept,
              activeTrackColor: p.primary,
              onChanged: (v) => share.setAutoAccept(d, v),
            ),
          ],
        ),
        if (!last)
          const Padding(
            padding: EdgeInsets.symmetric(vertical: 12),
            child: Divider(height: 1, color: Shade.outlineVariant),
          ),
      ],
    );
    return CupertinoPageScaffold(
      backgroundColor: Shade.background,
      child: IosPage(
        title: 'Appareils',
        previousTitle: previousTitle,
        slivers: [
          SliverList.list(
            children: [
              section('RECEVOIR'),
              card([
                const Text(
                  'Recevoir des morceaux',
                  style: TextStyle(
                    fontSize: 16,
                    fontWeight: FontWeight.w600,
                    color: Shade.text,
                  ),
                ),
                const Padding(
                  padding: EdgeInsets.only(top: 2),
                  child: Text(
                    "Seuls tes appareils associés peuvent t'en envoyer, et tu acceptes chaque envoi.",
                    style: Txt.small,
                  ),
                ),
                const SizedBox(height: 12),
                SizedBox(
                  width: double.infinity,
                  child: CupertinoSlidingSegmentedControl<bool>(
                    groupValue: s.receive,
                    thumbColor: p.primary.withValues(alpha: 0.45),
                    backgroundColor: Shade.surfaceHigh,
                    onValueChanged: (v) {
                      if (v != null) s.update((s) => s.receive = v);
                    },
                    children: const {
                      false: Padding(
                        padding: EdgeInsets.symmetric(vertical: 8),
                        child: Text(
                          'Désactivé',
                          style: TextStyle(fontSize: 13, color: Shade.text),
                        ),
                      ),
                      true: Padding(
                        padding: EdgeInsets.symmetric(vertical: 8),
                        child: Text(
                          'Mes appareils',
                          style: TextStyle(fontSize: 13, color: Shade.text),
                        ),
                      ),
                    },
                  ),
                ),
                const SizedBox(height: 8),
                const Text(
                  "Cet iPhone reçoit seulement quand l'app est ouverte, au premier plan.",
                  style: Txt.small,
                ),
                const SizedBox(height: 16),
                Row(
                  children: [
                    Expanded(
                      child: PillButton(
                        icon: Icons.add,
                        label: 'Associer un appareil',
                        filled: true,
                        // Pairing needs the receiver (nobody sees this
                        // iPhone while "Recevoir" is off).
                        onPressed: s.receive
                            ? () => showPairing(context)
                            : null,
                      ),
                    ),
                  ],
                ),
              ]),
              section('APPAREILS ASSOCIÉS · ${paired.length}'),
              card([
                if (paired.isEmpty)
                  const Text(
                    "Aucun appareil associé pour l'instant.",
                    style: TextStyle(fontSize: 15, color: Shade.info),
                  ),
                for (var i = 0; i < paired.length; i++)
                  device(paired[i], i == paired.length - 1),
              ]),
            ],
          ),
        ],
      ),
    );
  }
}

/// Pairing mode on this iPhone: the big code and the countdown.
Future<void> showPairing(BuildContext context) async {
  final share = context.read<ShareState>();
  final code = await share.openPairing();
  if (code == null || !context.mounted) {
    if (context.mounted) toast(context, "Impossible d'ouvrir l'association.");
    return;
  }
  await showCupertinoModalPopup<void>(
    context: context,
    builder: (_) => const _PairingSheet(),
  );
  // Closes pairing mode (and the receiver, if it ran only for this).
  share.closePairing();
  final paired = share.justPaired;
  if (paired != null && context.mounted) {
    toast(context, 'Associé à ${paired.name}');
    share.justPaired = null;
  }
}

class _PairingSheet extends StatefulWidget {
  const _PairingSheet();

  @override
  State<_PairingSheet> createState() => _PairingSheetState();
}

class _PairingSheetState extends State<_PairingSheet> {
  bool _closing = false;

  @override
  Widget build(BuildContext context) {
    final share = context.watch<ShareState>();
    final p = ThighColors.of(context);
    final code = share.pairingCode;
    if (code == null) {
      if (!_closing) {
        _closing = true;
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (mounted) Navigator.pop(context);
        });
      }
      return const SizedBox();
    }
    final left = share.pairingLeft;
    final name = context.read<AppState>().settings.networkName;
    return _Sheet([
      _Group([
        Padding(
          padding: const EdgeInsets.all(18),
          child: Column(
            children: [
              const _Tile(Icons.link, size: 48),
              const SizedBox(height: 12),
              const Text(
                'Associer un appareil',
                style: TextStyle(
                  fontSize: 20,
                  fontWeight: FontWeight.w700,
                  color: Shade.text,
                ),
              ),
              const SizedBox(height: 6),
              Text(
                "Sur l'autre appareil, choisis « $name » dans Envoyer vers…, puis tape ce code :",
                textAlign: TextAlign.center,
                style: const TextStyle(fontSize: 14, color: Shade.info),
              ),
              const SizedBox(height: 16),
              Container(
                padding: const EdgeInsets.fromLTRB(16, 12, 14, 12),
                decoration: BoxDecoration(
                  color: p.primary.withValues(alpha: 0.12),
                  borderRadius: BorderRadius.circular(14),
                ),
                child: Row(
                  children: [
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          const Text("Code d'association", style: Txt.small),
                          FittedBox(
                            fit: BoxFit.scaleDown,
                            child: Text(
                              code.length == 6
                                  ? '${code.substring(0, 3)} ${code.substring(3)}'
                                  : code,
                              style: const TextStyle(
                                fontSize: 40,
                                fontWeight: FontWeight.w700,
                                letterSpacing: 4,
                                color: Shade.text,
                              ),
                            ),
                          ),
                        ],
                      ),
                    ),
                    SizedBox(
                      width: 54,
                      height: 54,
                      child: Stack(
                        alignment: Alignment.center,
                        children: [
                          SizedBox.expand(
                            child: CircularProgressIndicator(
                              value: left / 120,
                              strokeWidth: 4,
                              color: p.primary,
                              backgroundColor: p.primary.withValues(
                                alpha: 0.18,
                              ),
                              strokeCap: StrokeCap.round,
                            ),
                          ),
                          Text(
                            '${left ~/ 60}:${(left % 60).toString().padLeft(2, '0')}',
                            style: const TextStyle(
                              fontSize: 13,
                              fontWeight: FontWeight.w600,
                              color: Shade.text,
                            ),
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 10),
              const Text(
                "Se ferme dans 2 minutes ou dès qu'un appareil est associé. Garde l'app ouverte.",
                textAlign: TextAlign.center,
                style: Txt.small,
              ),
            ],
          ),
        ),
      ]),
      _Group([
        _button('Annuler', () {
          share.closePairing();
        }),
      ]),
    ]);
  }
}

// ----------------------------------------------------------------- relais

/// "Télécharger via": the devices that download links (relay=1).
Future<NearDevice?> pickRelayDevice(
  BuildContext context,
) => showCupertinoModalPopup<NearDevice>(
  context: context,
  builder: (context) {
    final share = context.watch<ShareState>();
    final (mine, pairing) = share.pickable(relayOnly: true);
    return _Sheet([
      _Group([
        _header(
          const _Tile(Icons.wifi_tethering, size: 48),
          'Télécharger via',
          "Un appareil sur le même Wi-Fi télécharge le lien et te l'envoie.",
        ),
        for (final d in [...mine, ...pairing])
          _DeviceRow(d, onTap: () => Navigator.pop(context, d)),
        if (mine.isEmpty && pairing.isEmpty) ...[
          const _Divider(),
          const Padding(
            padding: EdgeInsets.fromLTRB(14, 10, 14, 12),
            child: Text(
              "Aucun appareil trouvé. Ouvre thigh-high sur ton PC ou ton téléphone Android, sur le même Wi-Fi, puis associe-le dans Paramètres › Appareils.",
              style: Txt.small,
            ),
          ),
        ],
      ]),
      _Group([_button('Annuler', () => Navigator.pop(context))]),
    ]);
  },
);

/// The code of the device asked to relay, when it isn't paired yet.
Future<void> askRelayCode(BuildContext context, RelayTask task) =>
    showCupertinoModalPopup<void>(
      context: context,
      builder: (context) {
        final share = context.watch<ShareState>();
        final s = task.status;
        if (s == null || s.phase != JobPhase.needsCode) {
          if (s?.phase != JobPhase.pairing) {
            WidgetsBinding.instance.addPostFrameCallback((_) {
              if (context.mounted) Navigator.pop(context);
            });
          }
        }
        final error = switch (s?.codeError) {
          'wrong_code' => 'Code incorrect.',
          'code_changed' => shareErrorText('code_changed', task.device.name),
          _ => null,
        };
        return _Sheet([
          _codeGroup(
            context,
            task.device.name,
            error,
            (code) => task.job.submitCode(code: code),
            busy: s?.phase == JobPhase.pairing,
          ),
          _Group([
            _button('Annuler', () {
              share.cancelRelay(task);
              Navigator.pop(context);
            }),
          ]),
        ]);
      },
    );

// -------------------------------------------------------------- sélection

/// "N sélectionné(s)" (the page's own title while nothing is checked).
String selectionTitle(int n, String title) =>
    n == 0 ? title : '$n sélectionné${n > 1 ? 's' : ''}';

/// "Tout" and "OK" in the navigation bar while selecting.
List<Widget> selectionActions(
  BuildContext context, {
  required VoidCallback onAll,
  required VoidCallback onDone,
}) {
  final p = ThighColors.of(context);
  return [
    CupertinoButton(
      padding: const EdgeInsets.symmetric(horizontal: 8),
      onPressed: onAll,
      child: Text('Tout', style: TextStyle(fontSize: 17, color: p.primary)),
    ),
    CupertinoButton(
      padding: const EdgeInsets.only(left: 8, right: 4),
      onPressed: onDone,
      child: Text(
        'OK',
        style: TextStyle(
          fontSize: 17,
          fontWeight: FontWeight.w600,
          color: p.primary,
        ),
      ),
    ),
  ];
}

/// The bottom bar of the selection: "Envoyer vers… (N)", above the tabs.
class SelectionBar extends StatelessWidget {
  const SelectionBar({super.key, required this.count, required this.onSend});

  final int count;
  final VoidCallback onSend;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    return Positioned(
      left: 0,
      right: 0,
      bottom: BottomPad.of(context) - 8,
      child: ClipRect(
        child: BackdropFilter(
          filter: ImageFilter.blur(sigmaX: 20, sigmaY: 20),
          child: Container(
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 12),
            decoration: BoxDecoration(
              color: Color.lerp(
                Shade.surface,
                p.primary,
                0.07,
              )!.withValues(alpha: 0.96),
              border: Border(
                top: BorderSide(
                  color: p.primary.withValues(alpha: 0.18),
                  width: 0.5,
                ),
              ),
            ),
            child: Row(
              children: [
                Expanded(
                  child: PillButton(
                    icon: Icons.send,
                    label: count == 0
                        ? 'Envoyer vers…'
                        : 'Envoyer vers… ($count)',
                    filled: true,
                    onPressed: count == 0 ? null : onSend,
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
