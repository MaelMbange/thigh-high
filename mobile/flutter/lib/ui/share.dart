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
import 'library_screen.dart';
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
    final isDefault = context.read<ShareState>().defaultId == device.shortId;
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
                          Flexible(
                            child: Text(
                              osName(device.os),
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: const TextStyle(
                                fontSize: 13,
                                color: Shade.info,
                              ),
                            ),
                          ),
                          if (isDefault) const _DefaultBadge(),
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

/// "★ Par défaut": the device a swipe to the right sends to.
class _DefaultBadge extends StatelessWidget {
  const _DefaultBadge();

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    return Container(
      margin: const EdgeInsets.only(left: 8),
      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
      decoration: BoxDecoration(
        color: p.primary.withValues(alpha: 0.18),
        borderRadius: BorderRadius.circular(6),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(Icons.star_rounded, size: 12, color: p.primary),
          const SizedBox(width: 3),
          Text(
            'Par défaut',
            style: TextStyle(
              fontSize: 11,
              fontWeight: FontWeight.w600,
              color: p.primary,
            ),
          ),
        ],
      ),
    );
  }
}

/// The 6 digits as "482 913".
String _spaced(String code) =>
    code.length == 6 ? '${code.substring(0, 3)} ${code.substring(3)}' : code;

/// The big code both screens show.
class _BigCode extends StatelessWidget {
  const _BigCode(this.code);

  final String code;

  @override
  Widget build(BuildContext context) => Container(
    width: double.infinity,
    margin: const EdgeInsets.only(top: 12),
    padding: const EdgeInsets.symmetric(vertical: 12),
    decoration: BoxDecoration(
      color: ThighColors.of(context).primary.withValues(alpha: 0.12),
      borderRadius: BorderRadius.circular(14),
    ),
    alignment: Alignment.center,
    child: FittedBox(
      fit: BoxFit.scaleDown,
      child: Text(
        _spaced(code),
        style: const TextStyle(
          fontSize: 40,
          fontWeight: FontWeight.w700,
          letterSpacing: 4,
          color: Shade.text,
        ),
      ),
    ),
  );
}

/// The 60 s a prompt stays open.
Widget _countdown(BuildContext context, DateTime deadline) {
  final left = deadline.difference(DateTime.now()).inSeconds.clamp(0, 60);
  return Padding(
    padding: const EdgeInsets.only(top: 14),
    child: Row(
      children: [
        Expanded(child: _bar(context, left / 60)),
        const SizedBox(width: 10),
        Text(
          '$left s',
          style: const TextStyle(fontSize: 12, color: Shade.info),
        ),
      ],
    ),
  );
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
  bool fromSwipe = false,
}) {
  if (tracks.isEmpty) return Future.value();
  return showCupertinoModalPopup<void>(
    context: context,
    builder: (_) => _SendSheet(
      tracks: tracks,
      playlist: playlist,
      fromSwipe: fromSwipe,
      parent: context,
    ),
  );
}

/// Swipe to the right on a track row: straight to the default device, or
/// Envoyer vers… when there is none on the Wi-Fi.
void quickSend(BuildContext context, Track track) {
  final share = context.read<ShareState>();
  if (share.quickSend(track)) return;
  showSendTo(context, [track], fromSwipe: share.defaultId == null);
}

class _SendSheet extends StatefulWidget {
  const _SendSheet({
    required this.tracks,
    this.playlist,
    this.fromSwipe = false,
    required this.parent,
  });

  final List<Track> tracks;
  final String? playlist;

  /// Opened by a swipe with no default device: say the pick becomes it.
  final bool fromSwipe;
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
      // The last device sent to is the default of the swipe.
      context.read<ShareState>().setDefault(_to!.shortId);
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
    final mine = share.pickable();
    final (title, sub) = _titles();
    return _Sheet([
      _Group([
        _header(_thumb(), title, sub),
        if (widget.fromSwipe) ...[
          const _Divider(),
          const Padding(
            padding: EdgeInsets.fromLTRB(14, 10, 14, 10),
            child: Row(
              children: [
                Icon(Icons.info_outline, size: 15, color: Shade.info),
                SizedBox(width: 6),
                Expanded(
                  child: Text(
                    "L'appareil choisi recevra aussi les prochains glissés vers la droite.",
                    style: TextStyle(fontSize: 13, color: Shade.info),
                  ),
                ),
              ],
            ),
          ),
        ],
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
        if (mine.isEmpty) ...[const _Divider(), const _Searching()],
        const _Divider(),
        _PairRow(
          onTap: () {
            _job?.cancel();
            Navigator.pop(context);
            Navigator.of(widget.parent).push(
              iosRoute((_) => const DevicesScreen(previousTitle: 'Retour')),
            );
          },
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

/// "Associer un appareil…", last row of the pickers: opens Appareils.
class _PairRow extends StatelessWidget {
  const _PairRow({required this.onTap});

  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => InkWell(
    onTap: onTap,
    child: const Padding(
      padding: EdgeInsets.fromLTRB(14, 10, 10, 10),
      child: Row(
        children: [
          _Tile(Icons.add, size: 32),
          SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  'Associer un appareil…',
                  style: TextStyle(fontSize: 17, color: Shade.text),
                ),
                Text(
                  'Paramètres › Appareils',
                  style: TextStyle(fontSize: 13, color: Shade.info),
                ),
              ],
            ),
          ),
          Icon(Icons.chevron_right, color: Shade.info, size: 22),
        ],
      ),
    ),
  );
}

// ------------------------------------------------- Demande de réception

/// Shows the consent prompts (an offer, a pairing request) over whatever
/// page is open, and the notices at the bottom. Receiving itself never
/// opens anything (v1.3): it goes on behind a notice.
class IncomingWatcher extends StatefulWidget {
  const IncomingWatcher({super.key, required this.child, this.bottom = 170});

  final Widget child;

  /// Where the notices sit: above the mini player and the tab bar.
  final double bottom;

  @override
  State<IncomingWatcher> createState() => _IncomingWatcherState();
}

class _IncomingWatcherState extends State<IncomingWatcher> {
  BigInt? _shown;
  BigInt? _shownAsk;
  ShareState? _share;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final share = context.read<ShareState>();
    if (share != _share) {
      _share?.removeListener(_onShare);
      _share = share..addListener(_onShare);
      share.openReceived = _openReceived;
    }
  }

  @override
  void dispose() {
    _share?.removeListener(_onShare);
    _share?.openReceived = null;
    super.dispose();
  }

  void _openReceived(String? playlistId) {
    _share?.showNotice(null);
    final shell = Shell.of(context);
    playlistId != null
        ? shell.open(1, PlaylistScreen(id: playlistId))
        : shell.open(0, const LibraryScreen());
  }

  void _onShare() {
    final incoming = _share?.incoming;
    if (incoming != null &&
        incoming.stage == IncomingStage.prompt &&
        incoming.id != _shown) {
      _shown = incoming.id;
      final id = incoming.id;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted) return;
        showCupertinoModalPopup<void>(
          context: context,
          barrierDismissible: false,
          builder: (_) => _IncomingSheet(id: id),
        );
      });
    }
    final ask = _share?.pairAsk;
    if (ask != null && ask.id != _shownAsk) {
      _shownAsk = ask.id;
      final id = ask.id;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted) return;
        showCupertinoModalPopup<void>(
          context: context,
          barrierDismissible: false,
          builder: (_) => _PairAskSheet(id: id),
        );
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final notice = context.select<ShareState, ShareNotice?>((s) => s.notice);
    return Stack(
      children: [
        widget.child,
        Positioned(
          left: 16,
          right: 16,
          bottom: widget.bottom,
          child: AnimatedSwitcher(
            duration: const Duration(milliseconds: 200),
            child: notice == null
                ? const SizedBox()
                : _NoticeBox(notice, key: ObjectKey(notice)),
          ),
        ),
      ],
    );
  }
}

/// The toast of the mockups, with a lead and an action.
class _NoticeBox extends StatelessWidget {
  const _NoticeBox(this.notice, {super.key});

  final ShareNotice notice;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    final n = notice;
    final Widget? lead = switch (n.lead) {
      NoticeLead.none => null,
      NoticeLead.spinner => const CupertinoActivityIndicator(),
      NoticeLead.done => Icon(Icons.check_circle, color: p.primary, size: 22),
      NoticeLead.error => const Icon(
        Icons.info_outline,
        color: Shade.info,
        size: 22,
      ),
      NoticeLead.cover => ClipRRect(
        borderRadius: BorderRadius.circular(6),
        child: Image.memory(
          Uint8List.fromList(n.cover!),
          width: 32,
          height: 32,
          fit: BoxFit.cover,
        ),
      ),
    };
    return Material(
      color: Shade.surfaceHigh,
      elevation: 6,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
      child: Padding(
        padding: const EdgeInsets.fromLTRB(16, 4, 4, 4),
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 44),
          child: Row(
            children: [
              if (lead != null) ...[lead, const SizedBox(width: 12)],
              Expanded(
                child: Padding(
                  padding: const EdgeInsets.symmetric(vertical: 10),
                  child: Text(
                    n.text,
                    style: const TextStyle(fontSize: 14, color: Shade.text),
                  ),
                ),
              ),
              if (n.action != null)
                CupertinoButton(
                  padding: const EdgeInsets.symmetric(horizontal: 12),
                  onPressed: n.onAction,
                  child: Text(
                    n.action!,
                    style: TextStyle(
                      fontSize: 14,
                      fontWeight: FontWeight.w600,
                      color: p.primary,
                    ),
                  ),
                )
              else
                const SizedBox(width: 12),
            ],
          ),
        ),
      ),
    );
  }
}

/// "%s veut t'envoyer N morceaux": closes once answered (the transfer goes
/// on behind a notice), on timeout, or if the sender gave up.
class _IncomingSheet extends StatefulWidget {
  const _IncomingSheet({required this.id});

  final BigInt id;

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
    if (incoming == null ||
        incoming.id != widget.id ||
        incoming.stage != IncomingStage.prompt) {
      _close();
      return const SizedBox();
    }
    return _prompt(context, share, incoming);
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
}

/// "%s veut s'associer à cet appareil": the code to compare, [Refuser]
/// [Associer], 60 s.
class _PairAskSheet extends StatefulWidget {
  const _PairAskSheet({required this.id});

  final BigInt id;

  @override
  State<_PairAskSheet> createState() => _PairAskSheetState();
}

class _PairAskSheetState extends State<_PairAskSheet> {
  bool _closing = false;
  bool _accepted = false;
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
    final ask = share.pairAsk;
    if (ask == null || ask.id != widget.id) {
      _close();
      return const SizedBox();
    }
    final p = ThighColors.of(context);
    final from = ask.from;
    return _Sheet([
      _Group([
        _header(
          _Tile(osIcon(ask.os), size: 48),
          from,
          '${osName(ask.os)} · pas encore associé',
        ),
        const _Divider(),
        Padding(
          padding: const EdgeInsets.fromLTRB(14, 14, 14, 16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                "$from veut s'associer à cet iPhone",
                style: const TextStyle(
                  fontSize: 20,
                  fontWeight: FontWeight.w600,
                  color: Shade.text,
                ),
              ),
              _BigCode(ask.code),
              const SizedBox(height: 8),
              Text(
                _accepted
                    ? 'En attente de $from…'
                    : "Vérifie que le même code s'affiche sur $from. Ensuite, il pourra t'envoyer des morceaux (tu acceptes chaque envoi).",
                style: const TextStyle(fontSize: 14, color: Shade.info),
              ),
              _countdown(context, ask.deadline),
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
                  () => share.answerPair(false),
                  danger: true,
                  bold: false,
                ),
              ),
              Container(width: 0.5, color: p.primary.withValues(alpha: 0.18)),
              Expanded(
                child: _accepted
                    ? const Center(child: CupertinoActivityIndicator())
                    : _button('Associer', () {
                        setState(() => _accepted = true);
                        share.answerPair(true);
                      }, color: p.primary),
              ),
            ],
          ),
        ),
      ]),
    ]);
  }
}

// ------------------------------------------------------------- Appareils

/// Paramètres › Appareils, the one place for pairing (v1.3): receive or
/// not, "Afficher mon code", Mes appareils, À proximité.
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
    final nearby = share.nearUnpaired;
    Widget section(String text, {Widget? trailing}) => Padding(
      padding: const EdgeInsets.fromLTRB(32, 24, 16, 8),
      child: Row(
        children: [
          Expanded(
            child: Text(
              text,
              style: TextStyle(
                fontSize: 13,
                fontWeight: FontWeight.w600,
                color: p.primary,
              ),
            ),
          ),
          ?trailing,
        ],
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
    const sep = Padding(
      padding: EdgeInsets.symmetric(vertical: 12),
      child: Divider(height: 1, color: Shade.outlineVariant),
    );
    Widget device(ShareDevice d, bool last) {
      final isDefault = share.defaultId == d.shortId;
      return Column(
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
                    Row(
                      children: [
                        Flexible(
                          child: Text(
                            osName(d.os),
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: Txt.small,
                          ),
                        ),
                        if (isDefault) const _DefaultBadge(),
                      ],
                    ),
                  ],
                ),
              ),
              CupertinoButton(
                padding: const EdgeInsets.symmetric(horizontal: 4),
                onPressed: () async {
                  if (await confirm(
                    context,
                    title: 'Oublier « ${d.name} » ?',
                    message: "Il faudra l'associer à nouveau pour échanger des morceaux.",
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
          const SizedBox(height: 4),
          GestureDetector(
            behavior: HitTestBehavior.opaque,
            onTap: () => share.setDefault(isDefault ? null : d.shortId),
            child: SizedBox(
              height: 36,
              child: Row(
                children: [
                  const SizedBox(width: 52),
                  const Expanded(
                    child: Text(
                      'Appareil par défaut',
                      style: TextStyle(fontSize: 15, color: Shade.text),
                    ),
                  ),
                  Padding(
                    padding: const EdgeInsets.only(right: 14),
                    child: Icon(
                      isDefault ? Icons.check_rounded : null,
                      color: p.primary,
                    ),
                  ),
                ],
              ),
            ),
          ),
          if (!last) sep,
        ],
      );
    }

    Widget near(NearDevice d, bool last) => Column(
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
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(fontSize: 16, color: Shade.text),
                  ),
                  Text(
                    d.pairing
                        ? '${osName(d.os)} · affiche un code'
                        : osName(d.os),
                    style: Txt.small,
                  ),
                ],
              ),
            ),
            CupertinoButton(
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 7),
              minimumSize: Size.zero,
              color: p.primary.withValues(alpha: 0.25),
              borderRadius: BorderRadius.circular(20),
              disabledColor: p.primary.withValues(alpha: 0.1),
              // Pairing is off with "Recevoir" off, as "Afficher mon code".
              onPressed: s.receive ? () => pairWith(context, d) : null,
              child: Text(
                'Associer',
                style: TextStyle(
                  fontSize: 15,
                  fontWeight: FontWeight.w600,
                  color: s.receive ? Colors.white : Shade.info,
                ),
              ),
            ),
          ],
        ),
        if (!last) sep,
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
                        icon: Icons.lock,
                        label: 'Afficher mon code',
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
              section('MES APPAREILS · ${paired.length}'),
              card([
                if (paired.isEmpty)
                  const Text(
                    "Aucun appareil associé pour l'instant.",
                    style: TextStyle(fontSize: 15, color: Shade.info),
                  ),
                for (var i = 0; i < paired.length; i++)
                  device(paired[i], i == paired.length - 1),
              ]),
              section(
                'À PROXIMITÉ',
                trailing: const CupertinoActivityIndicator(radius: 7),
              ),
              card([
                if (nearby.isEmpty)
                  const Text(
                    'Recherche des appareils sur le Wi-Fi…',
                    style: TextStyle(fontSize: 15, color: Shade.info),
                  ),
                for (var i = 0; i < nearby.length; i++)
                  near(nearby[i], i == nearby.length - 1),
              ]),
            ],
          ),
        ],
      ),
    );
  }
}

/// "Associer" on a nearby device: "Envoyer une demande" or "J'ai un code".
/// Both connect the same way; the core compares codes, or asks for the
/// code when the other device shows one.
Future<void> pairWith(BuildContext context, NearDevice d) async {
  final go = await showCupertinoModalPopup<bool>(
    context: context,
    builder: (context) => CupertinoActionSheet(
      title: Text('Associer ${d.name}'),
      message: Text(
        "Envoie une demande : le même code s'affiche sur les deux appareils, vérifie et confirme. Ou, si ${d.name} affiche déjà son code (Afficher mon code), tape-le.",
      ),
      actions: [
        CupertinoActionSheetAction(
          onPressed: () => Navigator.pop(context, true),
          child: const Text('Envoyer une demande'),
        ),
        CupertinoActionSheetAction(
          onPressed: () => Navigator.pop(context, true),
          child: const Text("J'ai un code"),
        ),
      ],
      cancelButton: CupertinoActionSheetAction(
        onPressed: () => Navigator.pop(context),
        child: const Text('Annuler'),
      ),
    ),
  );
  if (go != true || !context.mounted) return;
  final share = context.read<ShareState>();
  final job = share.pair(d);
  await showCupertinoModalPopup<void>(
    context: context,
    barrierDismissible: false,
    builder: (_) => _PairJobSheet(device: d, job: job, parent: context),
  );
}

/// The requesting side: compare the code, wait for the other owner, or
/// type the code it shows.
class _PairJobSheet extends StatefulWidget {
  const _PairJobSheet({
    required this.device,
    required this.job,
    required this.parent,
  });

  final NearDevice device;
  final ShareJob job;
  final BuildContext parent;

  @override
  State<_PairJobSheet> createState() => _PairJobSheetState();
}

class _PairJobSheetState extends State<_PairJobSheet> {
  late JobStatus _s = widget.job.status();
  late final Timer _poll = Timer.periodic(
    const Duration(milliseconds: 200),
    (_) => _tick(),
  );
  DateTime? _deadline;
  bool _closed = false;

  @override
  void initState() {
    super.initState();
    _poll;
  }

  @override
  void dispose() {
    _poll.cancel();
    if (!_over) widget.job.cancel();
    super.dispose();
  }

  bool get _over => _s.phase == JobPhase.done || _s.phase == JobPhase.failed;

  void _tick() {
    if (!mounted) return;
    final s = widget.job.status();
    if (s.phase == JobPhase.compare) {
      _deadline ??= DateTime.now().add(const Duration(seconds: 60));
    }
    setState(() => _s = s);
    if (s.phase == JobPhase.done && !_closed) {
      _closed = true;
      final share = context.read<ShareState>();
      share.refreshPaired();
      share.showNotice(
        ShareNotice('Associé à ${widget.device.name}', lead: NoticeLead.done),
      );
      Navigator.pop(context);
    } else if (s.phase == JobPhase.failed && s.errorKind == 'cancelled') {
      if (!_closed) {
        _closed = true;
        Navigator.pop(context);
      }
    }
  }

  void _cancel() {
    widget.job.cancel();
    if (!_closed) {
      _closed = true;
      Navigator.pop(context);
    }
  }

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    final s = _s;
    final name = widget.device.name;
    if (s.phase == JobPhase.needsCode || s.phase == JobPhase.pairing) {
      final error = switch (s.codeError) {
        'wrong_code' => 'Code incorrect.',
        'code_changed' => shareErrorText('code_changed', name),
        _ => null,
      };
      return _Sheet([
        _codeGroup(
          context,
          name,
          error,
          (code) => widget.job.submitCode(code: code),
          busy: s.phase == JobPhase.pairing,
        ),
        _Group([_button('Annuler', _cancel)]),
      ]);
    }
    final code = s.compareCode ?? '';
    final deadline = _deadline;
    final Widget body;
    if (s.phase == JobPhase.compare) {
      body = Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            'Vérifie que $name affiche ce code',
            style: const TextStyle(fontSize: 16, color: Shade.text),
          ),
          _BigCode(code),
          const SizedBox(height: 8),
          const Text(
            "S'il est différent, annule : ce n'est pas le bon appareil.",
            style: TextStyle(fontSize: 13, color: Shade.info),
          ),
          if (deadline != null) _countdown(context, deadline),
        ],
      );
    } else if (s.phase == JobPhase.failed) {
      body = Text(switch (s.errorKind) {
        'declined' => "$name a refusé l'association.",
        'not_paired' =>
          "$name ne prend pas de demande pour l'instant : sur lui, touche Afficher mon code.",
        final kind => shareErrorText(kind, name, message: s.errorMessage),
      }, style: const TextStyle(fontSize: 15, color: Shade.deleteRed));
    } else if (s.phase == JobPhase.confirmed) {
      body = Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const CupertinoActivityIndicator(),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  'En attente de $name…',
                  style: const TextStyle(fontSize: 16, color: Shade.text),
                ),
              ),
            ],
          ),
          const SizedBox(height: 8),
          Text(
            'Code ${_spaced(code)} confirmé ici. $name doit maintenant toucher Associer.',
            style: const TextStyle(fontSize: 13, color: Shade.info),
          ),
          if (deadline != null) _countdown(context, deadline),
        ],
      );
    } else {
      // Connecting (the other side computes the code).
      body = Row(
        children: [
          const CupertinoActivityIndicator(),
          const SizedBox(width: 10),
          Expanded(
            child: Text(
              'Connexion à $name…',
              style: const TextStyle(fontSize: 16, color: Shade.text),
            ),
          ),
        ],
      );
    }
    final failed = s.phase == JobPhase.failed;
    return _Sheet([
      _Group([
        _header(
          _Tile(osIcon(widget.device.os), size: 48),
          name,
          "Demande d'association",
        ),
        const _Divider(),
        Padding(
          padding: const EdgeInsets.fromLTRB(14, 14, 14, 16),
          child: body,
        ),
        if (s.phase == JobPhase.compare) ...[
          const _Divider(),
          SizedBox(
            height: 56,
            child: Row(
              children: [
                Expanded(child: _button('Annuler', _cancel, bold: false)),
                Container(width: 0.5, color: p.primary.withValues(alpha: 0.18)),
                Expanded(
                  child: _button(
                    'Confirmer',
                    widget.job.confirmPair,
                    color: p.primary,
                  ),
                ),
              ],
            ),
          ),
        ],
      ]),
      if (s.phase != JobPhase.compare)
        _Group([_button(failed ? 'Fermer' : 'Annuler', _cancel)]),
    ]);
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
                "Sur l'autre appareil, ouvre Appareils, touche Associer à côté de « $name », puis J'ai un code, et tape ce code :",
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
    final mine = share.pickable(relayOnly: true);
    return _Sheet([
      _Group([
        _header(
          const _Tile(Icons.wifi_tethering, size: 48),
          'Télécharger via',
          "Un appareil sur le même Wi-Fi télécharge le lien et te l'envoie.",
        ),
        for (final d in mine)
          _DeviceRow(d, onTap: () => Navigator.pop(context, d)),
        if (mine.isEmpty) ...[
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

// ------------------------------------------------------------ envoi rapide

/// A track row that slides right to send it to the default device (v1.3:
/// it springs back, a notice follows) and, with `onRemove`, left over a red
/// "Retirer" button (playlists).
class Swipeable extends StatelessWidget {
  const Swipeable({
    required super.key,
    required this.onSend,
    this.onRemove,
    required this.child,
  });

  final VoidCallback onSend;
  final VoidCallback? onRemove;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    final on = contentOn(p.primary);
    final name = context.select<ShareState, String?>((s) => s.defaultName);
    final send = Container(
      color: p.primary,
      alignment: Alignment.centerLeft,
      child: SizedBox(
        width: 96,
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Icon(Icons.send_rounded, color: on),
            const SizedBox(height: 3),
            Text(
              name ?? 'Envoyer',
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: TextStyle(
                color: on,
                fontSize: 13,
                fontWeight: FontWeight.w500,
              ),
            ),
          ],
        ),
      ),
    );
    const remove = ColoredBox(
      color: Shade.deleteRed,
      child: Align(
        alignment: Alignment.centerRight,
        child: SizedBox(
          width: 96,
          child: Column(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Icon(Icons.remove_circle_outline, color: Colors.white),
              SizedBox(height: 3),
              Text(
                'Retirer',
                style: TextStyle(
                  color: Colors.white,
                  fontSize: 13,
                  fontWeight: FontWeight.w500,
                ),
              ),
            ],
          ),
        ),
      ),
    );
    return Dismissible(
      key: key!,
      direction: onRemove != null
          ? DismissDirection.horizontal
          : DismissDirection.startToEnd,
      dismissThresholds: const {
        DismissDirection.startToEnd: 0.3,
        DismissDirection.endToStart: 0.3,
      },
      confirmDismiss: (direction) async {
        if (direction == DismissDirection.startToEnd) {
          onSend();
          return false;
        }
        return true;
      },
      onDismissed: (_) => onRemove?.call(),
      background: send,
      secondaryBackground: onRemove != null ? remove : null,
      child: ColoredBox(color: Shade.background, child: child),
    );
  }
}
