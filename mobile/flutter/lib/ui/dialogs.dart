import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../app/app_state.dart';
import '../library/playlists.dart';
import 'theme.dart';

/// A pushed page with the iOS slide and the swipe back from the edge.
Route<T> iosRoute<T>(WidgetBuilder builder) =>
    CupertinoPageRoute<T>(builder: builder);

/// A short message above the mini player.
void toast(BuildContext context, String message) {
  ScaffoldMessenger.of(context)
    ..hideCurrentSnackBar()
    ..showSnackBar(
      SnackBar(
        content: Text(message, style: const TextStyle(color: Shade.text)),
        backgroundColor: Shade.surfaceHigh,
        behavior: SnackBarBehavior.floating,
        margin: const EdgeInsets.fromLTRB(16, 0, 16, 170),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
      ),
    );
}

/// For what the iPhone version doesn't do yet.
void showSoon(BuildContext context, String what) =>
    toast(context, '$what arrive bientôt sur iPhone.');

/// Asks for a name; null if cancelled.
Future<String?> askName(
  BuildContext context, {
  required String title,
  String initial = '',
  required String confirm,
}) {
  final controller = TextEditingController(text: initial);
  return showCupertinoDialog<String>(
    context: context,
    builder: (context) => CupertinoAlertDialog(
      title: Text(title),
      content: Padding(
        padding: const EdgeInsets.only(top: 12),
        child: CupertinoTextField(
          controller: controller,
          autofocus: true,
          placeholder: 'Nom',
          onSubmitted: (v) =>
              Navigator.pop(context, v.trim().isEmpty ? null : v.trim()),
        ),
      ),
      actions: [
        CupertinoDialogAction(
          onPressed: () => Navigator.pop(context),
          child: const Text('Annuler'),
        ),
        CupertinoDialogAction(
          isDefaultAction: true,
          onPressed: () {
            final v = controller.text.trim();
            Navigator.pop(context, v.isEmpty ? null : v);
          },
          child: Text(confirm),
        ),
      ],
    ),
  );
}

Future<Playlist?> createPlaylist(
  BuildContext context, {
  List<String> trackIds = const [],
}) async {
  final store = context.read<AppState>().playlists;
  final name = await askName(
    context,
    title: 'Nouvelle playlist',
    confirm: 'Créer',
  );
  if (name == null) return null;
  return store.create(name, trackIds);
}

Future<bool> confirm(
  BuildContext context, {
  required String title,
  String? message,
  required String action,
  bool destructive = true,
}) async {
  final result = await showCupertinoDialog<bool>(
    context: context,
    builder: (context) => CupertinoAlertDialog(
      title: Text(title),
      content: message == null ? null : Text(message),
      actions: [
        CupertinoDialogAction(
          onPressed: () => Navigator.pop(context, false),
          child: const Text('Annuler'),
        ),
        CupertinoDialogAction(
          isDestructiveAction: destructive,
          onPressed: () => Navigator.pop(context, true),
          child: Text(action),
        ),
      ],
    ),
  );
  return result ?? false;
}

Future<void> confirmDeletePlaylist(
  BuildContext context,
  Playlist playlist,
) async {
  final app = context.read<AppState>();
  if (await confirm(
    context,
    title: 'Supprimer « ${playlist.name} » ?',
    message: 'Les morceaux restent dans la bibliothèque.',
    action: 'Supprimer la playlist',
  )) {
    app.playlists.delete(playlist.id);
    app.listening.forgetPlaylist(playlist.id);
  }
}
