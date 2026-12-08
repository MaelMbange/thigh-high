import 'package:material_ui/material_ui.dart';

import 'src/rust/frb_generated.dart';

// Placeholder until the mockups (canvas section « 9 · iOS (Flutter) ») are
// validated: the real screens are built from them.
Future<void> main() async {
  await RustLib.init();
  runApp(const MaterialApp(home: Scaffold(body: SizedBox.shrink())));
}
