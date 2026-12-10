import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:file_picker/file_picker.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../app/app_state.dart';
import 'common.dart';
import 'dialogs.dart';
import 'page.dart';
import 'theme.dart';

/// "Ajouter": a link downloaded by the PC or the Android phone (relay, to
/// come), files from the Files app, and the sync with the PC.
class AddMusicScreen extends StatefulWidget {
  const AddMusicScreen({super.key});

  @override
  State<AddMusicScreen> createState() => _AddMusicScreenState();
}

class _AddMusicScreenState extends State<AddMusicScreen> {
  final _link = TextEditingController();
  bool _importing = false;
  final _added = <String>[];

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
                      const _RelayEmpty(),
                      const SizedBox(height: 16),
                      Row(
                        children: [
                          Expanded(
                            child: PillButton(
                              icon: Icons.download,
                              label: 'Télécharger',
                              filled: true,
                              onPressed: null,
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
                        icon: Icons.sync,
                        title: 'Synchroniser avec le PC',
                        detail: 'bientôt',
                        onTap: () => showSoon(context, 'La synchronisation'),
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

/// Until the relay exists: says who will download the link.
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
            "thigh-high sur le PC ou sur Android, sur le même Wi-Fi, téléchargera le lien et l'enverra ici. Arrive bientôt sur iPhone.",
            textAlign: TextAlign.center,
            style: Txt.small,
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
