import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:file_picker/file_picker.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../app/app_state.dart';
import '../app/share_state.dart';
import '../src/rust/api/share.dart';
import 'common.dart';
import 'dialogs.dart';
import 'page.dart';
import 'share.dart';
import 'theme.dart';

/// "Ajouter": a link downloaded by the PC or the Android phone (relay),
/// files from the Files app, and the exchange with the other devices.
class AddMusicScreen extends StatefulWidget {
  const AddMusicScreen({super.key});

  @override
  State<AddMusicScreen> createState() => _AddMusicScreenState();
}

class _AddMusicScreenState extends State<AddMusicScreen> {
  final _link = TextEditingController();
  bool _importing = false;
  final _added = <String>[];

  /// The device chosen in "Télécharger via" (by name, as Bonjour lists it).
  String? _via;

  NearDevice? _relayDevice(ShareState share) {
    final mine = share.pickable(relayOnly: true);
    return mine.where((d) => d.name == _via).firstOrNull ?? mine.firstOrNull;
  }

  void _download(ShareState share, NearDevice to) {
    final url = _link.text.trim();
    if (url.isEmpty) return;
    final task = share.relay(to, url);
    setState(() => _link.clear());
    // A device in pairing mode asks for its code first.
    if (!share.isPaired(to)) {
      Future.delayed(const Duration(milliseconds: 600), () {
        if (mounted && task.status?.phase == JobPhase.needsCode) {
          askRelayCode(context, task);
        }
      });
    }
  }

  @override
  void dispose() {
    _link.dispose();
    super.dispose();
  }

  Future<void> _paste() async {
    final data = await Clipboard.getData(Clipboard.kTextPlain);
    final text = data?.text?.trim();
    if (text != null && text.isNotEmpty) setState(() => _link.text = text);
  }

  Future<void> _import() async {
    final app = context.read<AppState>();
    final files = await FilePicker.pickFiles(
      dialogTitle: 'Importer de la musique',
      type: FileType.custom,
      allowedExtensions: const [
        'mp3',
        'm4a',
        'opus',
        'ogg',
        'flac',
        'wav',
        'aac',
        'webm',
      ],
    );
    final paths = [for (final f in files) ?f.path];
    if (paths.isEmpty) return;
    setState(() => _importing = true);
    try {
      final tracks = await app.import(paths);
      setState(() => _added.insertAll(0, tracks.map((t) => t.title)));
      if (mounted) {
        toast(
          context,
          tracks.isEmpty
              ? 'Aucun fichier audio dans la sélection.'
              : '${trackCount(tracks.length)} ajouté${tracks.length > 1 ? 's' : ''} à la bibliothèque',
        );
      }
    } catch (e) {
      if (mounted) toast(context, "L'import a échoué : $e");
    } finally {
      if (mounted) setState(() => _importing = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    final share = context.watch<ShareState>();
    final via = _relayDevice(share);
    return CupertinoPageScaffold(
      backgroundColor: Shade.background,
      child: IosPage(
        title: 'Ajouter de la musique',
        slivers: [
          SliverPadding(
            padding: const EdgeInsets.fromLTRB(16, 8, 16, 0),
            sliver: SliverList.list(
              children: [
                _Card(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Row(
                        children: [
                          Icon(Icons.link, color: p.primary),
                          const SizedBox(width: 10),
                          Expanded(
                            child: CupertinoTextField(
                              controller: _link,
                              placeholder:
                                  'Colle un lien (morceau ou playlist)',
                              placeholderStyle: const TextStyle(
                                color: Shade.info,
                              ),
                              style: const TextStyle(
                                color: Shade.text,
                                fontSize: 15,
                              ),
                              keyboardType: TextInputType.url,
                              decoration: BoxDecoration(
                                color: Shade.surfaceHigh,
                                borderRadius: BorderRadius.circular(10),
                              ),
                              padding: const EdgeInsets.symmetric(
                                horizontal: 12,
                                vertical: 11,
                              ),
                              onChanged: (_) => setState(() {}),
                            ),
                          ),
                        ],
                      ),
                      const SizedBox(height: 16),
                      if (via == null)
                        const _RelayEmpty()
                      else
                        _RelayVia(
                          device: via,
                          onChange: () async {
                            final d = await pickRelayDevice(context);
                            if (d != null) setState(() => _via = d.name);
                          },
                        ),
                      const SizedBox(height: 16),
                      Row(
                        children: [
                          Expanded(
                            child: PillButton(
                              icon: Icons.download,
                              label: 'Télécharger',
                              filled: true,
                              onPressed:
                                  via == null || _link.text.trim().isEmpty
                                  ? null
                                  : () => _download(share, via),
                            ),
                          ),
                          const SizedBox(width: 10),
                          Expanded(
                            child: PillButton(
                              icon: Icons.content_paste,
                              label: 'Coller',
                              onPressed: _paste,
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
                if (share.relays.isNotEmpty) ...[
                  Padding(
                    padding: const EdgeInsets.fromLTRB(4, 20, 0, 6),
                    child: Row(
                      children: [
                        const Expanded(
                          child: Text(
                            'En cours',
                            style: TextStyle(
                              fontSize: 15,
                              fontWeight: FontWeight.w600,
                              color: Shade.text,
                            ),
                          ),
                        ),
                        if (share.relays.any((r) => r.over))
                          CupertinoButton(
                            padding: EdgeInsets.zero,
                            onPressed: share.clearRelays,
                            child: Text(
                              'Effacer',
                              style: TextStyle(color: p.primary),
                            ),
                          ),
                      ],
                    ),
                  ),
                  for (final r in share.relays.take(20))
                    Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: _RelayCard(task: r),
                    ),
                ],
                if (_added.isNotEmpty) ...[
                  Padding(
                    padding: const EdgeInsets.fromLTRB(4, 20, 0, 6),
                    child: Row(
                      children: [
                        const Expanded(
                          child: Text(
                            'Terminés',
                            style: TextStyle(
                              fontSize: 15,
                              fontWeight: FontWeight.w600,
                              color: Shade.text,
                            ),
                          ),
                        ),
                        CupertinoButton(
                          padding: EdgeInsets.zero,
                          onPressed: () => setState(_added.clear),
                          child: Text(
                            'Effacer',
                            style: TextStyle(color: p.primary),
                          ),
                        ),
                      ],
                    ),
                  ),
                  for (final title in _added.take(20))
                    Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: _Card(
                        child: Row(
                          children: [
                            Expanded(
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Text(
                                    title,
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    style: Txt.title,
                                  ),
                                  const SizedBox(height: 2),
                                  Row(
                                    children: [
                                      Icon(
                                        Icons.check,
                                        size: 14,
                                        color: p.primary,
                                      ),
                                      const SizedBox(width: 4),
                                      const Text(
                                        'Ajouté à la bibliothèque',
                                        style: Txt.small,
                                      ),
                                    ],
                                  ),
                                ],
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                ],
                const SizedBox(height: 16),
                Row(
                  children: [
                    Expanded(
                      child: _BigButton(
                        icon: Icons.folder_open,
                        title: 'Importer depuis Fichiers',
                        detail: _importing
                            ? 'Import en cours…'
                            : 'plusieurs à la fois',
                        busy: _importing,
                        onTap: _importing ? null : _import,
                      ),
                    ),
                    const SizedBox(width: 10),
                    Expanded(
                      child: _BigButton(
                        icon: Icons.devices,
                        title: 'Échanger avec un appareil',
                        detail: 'envoyer et recevoir',
                        onTap: () => Navigator.of(context).push(
                          iosRoute(
                            (_) =>
                                const DevicesScreen(previousTitle: 'Ajouter'),
                          ),
                        ),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 12),
                _Card(
                  onTap: () => showSoon(context, 'Les jams'),
                  child: Row(
                    children: [
                      Icon(Icons.groups_outlined, color: p.primary),
                      const SizedBox(width: 12),
                      const Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text('Rejoindre un jam', style: Txt.title),
                            SizedBox(height: 2),
                            Text(
                              'Les jams et diffusions à proximité',
                              style: Txt.small,
                            ),
                          ],
                        ),
                      ),
                      const Icon(Icons.chevron_right, color: Shade.info),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// No device to download the link yet: says what to open.
class _RelayEmpty extends StatelessWidget {
  const _RelayEmpty();

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.symmetric(vertical: 18, horizontal: 16),
      decoration: BoxDecoration(
        color: Shade.surfaceHigh,
        borderRadius: BorderRadius.circular(12),
      ),
      child: Column(
        children: [
          Icon(Icons.wifi_tethering, size: 30, color: p.primary),
          const SizedBox(height: 10),
          const Text(
            'Téléchargement via ton PC ou ton téléphone',
            textAlign: TextAlign.center,
            style: TextStyle(
              fontSize: 15,
              fontWeight: FontWeight.w600,
              color: Shade.text,
            ),
          ),
          const SizedBox(height: 4),
          const Text(
            "Ouvre thigh-high sur ton PC ou ton téléphone Android, sur le même Wi-Fi : il télécharge le lien et te l'envoie. Associe-le d'abord dans Paramètres › Appareils.",
            textAlign: TextAlign.center,
            style: Txt.small,
          ),
        ],
      ),
    );
  }
}

/// "Télécharger via · Wetwork · PC · Changer".
class _RelayVia extends StatelessWidget {
  const _RelayVia({required this.device, required this.onChange});

  final NearDevice device;
  final VoidCallback onChange;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    return GestureDetector(
      onTap: onChange,
      child: Container(
        padding: const EdgeInsets.fromLTRB(12, 10, 8, 10),
        decoration: BoxDecoration(
          color: Shade.surfaceHigh,
          borderRadius: BorderRadius.circular(12),
        ),
        child: Row(
          children: [
            Icon(Icons.wifi_tethering, color: p.primary),
            const SizedBox(width: 10),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text('Télécharger via', style: Txt.small),
                  Text(
                    '${device.name} · ${osName(device.os)}',
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(
                      fontSize: 15,
                      fontWeight: FontWeight.w600,
                      color: Shade.text,
                    ),
                  ),
                ],
              ),
            ),
            Text('Changer', style: TextStyle(fontSize: 15, color: p.primary)),
            const Icon(Icons.chevron_right, color: Shade.info),
          ],
        ),
      ),
    );
  }
}

/// A relayed link: waiting for the other owner, downloading, added or failed.
class _RelayCard extends StatelessWidget {
  const _RelayCard({required this.task});

  final RelayTask task;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    final s = task.status;
    final name = s?.peer ?? task.device.name;
    final phase = s?.phase ?? JobPhase.connecting;
    Widget line(Widget icon, String text) => Row(
      children: [
        SizedBox(width: 14, height: 14, child: Center(child: icon)),
        const SizedBox(width: 6),
        Expanded(child: Text(text, style: Txt.small)),
      ],
    );
    final spinner = const CupertinoActivityIndicator(radius: 6);
    final (Widget status, double? progress) = switch (phase) {
      JobPhase.connecting ||
      JobPhase.pairing ||
      // A relay never asks to compare codes (only "Envoyer une demande").
      JobPhase.compare ||
      JobPhase.confirmed => (line(spinner, 'Connexion à $name…'), null),
      JobPhase.needsCode => (
        GestureDetector(
          onTap: () => askRelayCode(context, task),
          child: line(
            Icon(Icons.lock, size: 14, color: p.primary),
            "Tape le code affiché sur $name",
          ),
        ),
        null,
      ),
      JobPhase.waiting => (
        line(spinner, "En attente de l'accord de $name"),
        null,
      ),
      JobPhase.downloading || JobPhase.transferring => (
        line(
          Icon(osIcon(task.device.os), size: 14, color: p.primary),
          '$name télécharge · ${s!.percent} %',
        ),
        s.percent / 100,
      ),
      JobPhase.done => (
        line(
          Icon(Icons.check, size: 14, color: p.primary),
          'Ajouté à la bibliothèque',
        ),
        null,
      ),
      JobPhase.failed => (
        line(
          const Icon(Icons.error_outline, size: 14, color: Shade.deleteRed),
          s!.errorKind == 'failed'
              ? 'Échec : ${s.errorMessage ?? ''}'
              : shareErrorText(s.errorKind, name, message: s.errorMessage),
        ),
        null,
      ),
    };
    return _Card(
      child: Row(
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  task.title ?? task.url,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: Txt.title,
                ),
                const SizedBox(height: 2),
                status,
                if (progress != null) ...[
                  const SizedBox(height: 10),
                  ClipRRect(
                    borderRadius: BorderRadius.circular(3),
                    child: LinearProgressIndicator(
                      value: progress.clamp(0, 1),
                      minHeight: 5,
                      color: p.primary,
                      backgroundColor: p.primary.withValues(alpha: 0.18),
                    ),
                  ),
                ],
              ],
            ),
          ),
          if (!task.over)
            CupertinoButton(
              padding: const EdgeInsets.only(left: 8),
              onPressed: () => context.read<ShareState>().cancelRelay(task),
              child: const Icon(
                Icons.close,
                color: Shade.info,
                semanticLabel: 'Annuler',
              ),
            ),
        ],
      ),
    );
  }
}

class _Card extends StatelessWidget {
  const _Card({required this.child, this.onTap});

  final Widget child;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) => Material(
    color: Shade.surface,
    borderRadius: BorderRadius.circular(16),
    child: InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(16),
      child: Padding(padding: const EdgeInsets.all(16), child: child),
    ),
  );
}

class _BigButton extends StatelessWidget {
  const _BigButton({
    required this.icon,
    required this.title,
    required this.detail,
    required this.onTap,
    this.busy = false,
  });

  final IconData icon;
  final String title;
  final String detail;
  final VoidCallback? onTap;
  final bool busy;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    return _Card(
      onTap: onTap,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Container(
            width: 40,
            height: 40,
            decoration: BoxDecoration(
              color: p.primary.withValues(alpha: 0.2),
              borderRadius: BorderRadius.circular(10),
            ),
            child: busy
                ? CupertinoActivityIndicator(color: p.primary)
                : Icon(icon, color: p.primary),
          ),
          const SizedBox(height: 10),
          Text(title, style: Txt.title),
          const SizedBox(height: 2),
          Text(detail, style: Txt.small),
        ],
      ),
    );
  }
}
