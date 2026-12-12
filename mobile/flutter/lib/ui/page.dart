import 'package:cupertino_ui/cupertino_ui.dart';

import 'theme.dart';

/// Room taken at the bottom by what floats over the tabs (mini player and
/// tab bar): lists end with this much space.
class BottomPad extends InheritedWidget {
  const BottomPad({super.key, required this.height, required super.child});

  final double height;

  static double of(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<BottomPad>()?.height ?? 0;

  @override
  bool updateShouldNotify(BottomPad old) => old.height != height;
}

/// An iOS page: large title that folds into the bar while scrolling, back
/// button with the previous page's name, and the cover-tinted glow behind
/// the top (barTint fading into the background, as on Android).
class IosPage extends StatelessWidget {
  const IosPage({
    super.key,
    required this.title,
    this.previousTitle,
    this.subtitle,
    this.actions = const [],
    required this.slivers,
    this.onRefresh,
    this.controller,
  });

  final String title;
  final String? previousTitle;
  final Widget? subtitle;
  final List<Widget> actions;
  final List<Widget> slivers;
  final Future<void> Function()? onRefresh;
  final ScrollController? controller;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    final tint = barTint(p);
    return Stack(
      children: [
        Positioned(
          left: 0,
          right: 0,
          top: 0,
          height: 418,
          child: DecoratedBox(
            decoration: BoxDecoration(
              gradient: LinearGradient(
                begin: Alignment.topCenter,
                end: Alignment.bottomCenter,
                colors: [tint, tint, Shade.background],
                stops: const [0, 98 / 418, 1],
              ),
            ),
          ),
        ),
        CustomScrollView(
          controller: controller,
          physics: const BouncingScrollPhysics(
            parent: AlwaysScrollableScrollPhysics(),
          ),
          slivers: [
            CupertinoSliverNavigationBar(
              largeTitle: Text(title),
              previousPageTitle: previousTitle,
              transitionBetweenRoutes: false,
              backgroundColor: tint.withValues(alpha: 0.94),
              border: null,
              automaticBackgroundVisibility: true,
              trailing: Row(mainAxisSize: MainAxisSize.min, children: actions),
            ),
            if (onRefresh != null)
              CupertinoSliverRefreshControl(onRefresh: onRefresh),
            if (subtitle != null)
              SliverToBoxAdapter(
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(16, 0, 16, 0),
                  child: DefaultTextStyle(style: Txt.small, child: subtitle!),
                ),
              ),
            ...slivers,
            SliverToBoxAdapter(
              child: SizedBox(height: BottomPad.of(context) + 16),
            ),
          ],
        ),
      ],
    );
  }
}

/// The iOS dark theme, with the cover's main color as the accent.
CupertinoThemeData cupertinoThemeFor(Palette p) => CupertinoThemeData(
  brightness: Brightness.dark,
  primaryColor: p.primary,
  scaffoldBackgroundColor: Shade.background,
  barBackgroundColor: barTint(p),
  textTheme: const CupertinoTextThemeData(
    primaryColor: Shade.text,
    navLargeTitleTextStyle: Txt.largeTitle,
    navTitleTextStyle: TextStyle(
      fontSize: 17,
      fontWeight: FontWeight.w600,
      color: Shade.text,
    ),
  ),
);
