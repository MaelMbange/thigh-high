import 'package:material_ui/material_ui.dart';

/// Colors of the app, the same values as the Android app's ThighHighTheme.
abstract final class Shade {
  static const background = Color(0xFF121212);
  static const surfaceLowest = Color(0xFF0D0D0D);
  static const surfaceLow = Color(0xFF181818);
  static const surface = Color(0xFF1E1E1E); // cards
  static const surfaceHigh = Color(0xFF262626);
  static const surfaceHighest = Color(0xFF2E2E2E);
  static const outline = Color(0xFF5C5C5C);
  static const outlineVariant = Color(0xFF333333);
  static const text = Color(0xFFEDEDED);

  /// Durations, times, statuses and hints.
  static const info = Color(0xFF9A9A9A);

  /// The delete action, the one color that never follows the cover.
  static const deleteRed = Color(0xFFE5534B);
}

/// Three colors from a cover: accents, artists, genres.
@immutable
class Palette {
  const Palette(this.primary, this.secondary, this.tertiary);

  /// Until a track with a cover plays (same as the terminal app).
  static const fallback = Palette(
    Color(0xFFC850C8),
    Color(0xFF50B4FF),
    Color(0xFFFFB450),
  );

  final Color primary;
  final Color secondary;
  final Color tertiary;

  static Palette lerp(Palette a, Palette b, double t) => Palette(
    Color.lerp(a.primary, b.primary, t)!,
    Color.lerp(a.secondary, b.secondary, t)!,
    Color.lerp(a.tertiary, b.tertiary, t)!,
  );

  @override
  bool operator ==(Object other) =>
      other is Palette &&
      other.primary == primary &&
      other.secondary == secondary &&
      other.tertiary == tertiary;

  @override
  int get hashCode => Object.hash(primary, secondary, tertiary);
}

/// Black or white, whichever reads best on [background].
Color contentOn(Color background) => background.computeLuminance() > 0.4
    ? const Color(0xFF101010)
    : Colors.white;

/// The whole interface follows the playing cover's palette; this carries it
/// down the tree. Colors fade over 600 ms when the track changes.
class ThighColors extends InheritedWidget {
  const ThighColors({super.key, required this.palette, required super.child});

  final Palette palette;

  static Palette of(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<ThighColors>()?.palette ??
      Palette.fallback;

  @override
  bool updateShouldNotify(ThighColors oldWidget) =>
      oldWidget.palette != palette;
}

class AnimatedThighColors extends StatelessWidget {
  const AnimatedThighColors({
    super.key,
    required this.palette,
    required this.child,
  });

  final Palette palette;
  final Widget child;

  @override
  Widget build(BuildContext context) => TweenAnimationBuilder<Palette>(
    tween: _PaletteTween(end: palette),
    duration: const Duration(milliseconds: 600),
    builder: (context, value, child) => ThighColors(
      palette: value,
      child: Theme(data: themeFor(value), child: child!),
    ),
    child: child,
  );
}

class _PaletteTween extends Tween<Palette> {
  _PaletteTween({super.end});

  @override
  Palette lerp(double t) => Palette.lerp(begin ?? end!, end!, t);
}

/// The top bar and tab bar color: the background lightly tinted by the cover.
Color barTint(Palette p) => Color.lerp(Shade.background, p.primary, 0.16)!;

/// Text styles: iOS system font sizes, with the Android app's roles.
abstract final class Txt {
  static const largeTitle = TextStyle(
    fontSize: 34,
    height: 41 / 34,
    fontWeight: FontWeight.w700,
    color: Shade.text,
  );
  static const title = TextStyle(
    fontSize: 15,
    fontWeight: FontWeight.w500,
    color: Shade.text,
  );
  static const body = TextStyle(fontSize: 14, color: Shade.text);
  static const small = TextStyle(fontSize: 12, color: Shade.info);
  static const label = TextStyle(fontSize: 14, fontWeight: FontWeight.w500);
}

ThemeData themeFor(Palette p) {
  final scheme = ColorScheme.dark(
    primary: p.primary,
    onPrimary: contentOn(p.primary),
    secondary: p.secondary,
    onSecondary: contentOn(p.secondary),
    tertiary: p.tertiary,
    onTertiary: contentOn(p.tertiary),
    primaryContainer: Color.lerp(Shade.background, p.primary, 0.32),
    onPrimaryContainer: Colors.white,
    secondaryContainer: p.primary.withValues(alpha: 0.25),
    onSecondaryContainer: Colors.white,
    error: Shade.deleteRed,
    surface: Shade.background,
    surfaceContainerLowest: Shade.surfaceLowest,
    surfaceContainerLow: Shade.surfaceLow,
    surfaceContainer: Shade.surface,
    surfaceContainerHigh: Shade.surfaceHigh,
    surfaceContainerHighest: Shade.surfaceHighest,
    outline: Shade.outline,
    outlineVariant: Shade.outlineVariant,
    onSurface: Shade.text,
    onSurfaceVariant: Shade.info,
  );
  return ThemeData(
    colorScheme: scheme,
    scaffoldBackgroundColor: Shade.background,
    platform: TargetPlatform.iOS,
    splashFactory: NoSplash.splashFactory,
    highlightColor: Colors.transparent,
    textSelectionTheme: TextSelectionThemeData(cursorColor: p.primary),
  );
}
