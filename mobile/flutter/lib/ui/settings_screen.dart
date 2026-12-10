import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../app/app_state.dart';
import '../app/settings.dart';
import 'app_icon.dart';
import 'dialogs.dart';
import 'page.dart';
import 'share.dart';
import 'theme.dart';

/// Version shown in "À propos" (pubspec's version).
const appVersion = '0.1.0';

class SettingsScreen extends StatelessWidget {
  const SettingsScreen({super.key});

  @override
  Widget build(BuildContext context) {
    final app = context.watch<AppState>();
    final s = app.settings;
    final p = ThighColors.of(context);
    final fixed = s.themeTrackId == null
        ? null
        : app.trackById(s.themeTrackId!);
    return CupertinoPageScaffold(
      backgroundColor: Shade.background,
      child: IosPage(
        title: 'Paramètres',
        previousTitle: 'Accueil',
        slivers: [
          SliverList.list(
            children: [
              const _Section('Lecteur'),
              _Card(
                children: [
                  const _Title(
                    "L'animation suit",
                    'Ce qui fait battre les boutons et la pochette du lecteur.',
                  ),
                  const SizedBox(height: 12),
                  Wrap(
                    spacing: 8,
                    runSpacing: 8,
                    children: [
                      for (final source in PulseSource.values)
                        _Chip(
                          icon: _pulseIcon(source),
                          label: _pulseLabel(source).$1,
                          selected: s.pulse == source,
                          onTap: () => s.update((s) => s.pulse = source),
                        ),
                    ],
                  ),
                  const SizedBox(height: 8),
                  Text(_pulseLabel(s.pulse).$2, style: Txt.small),
                  const _Divider(),
                  const _Title('Barre de lecture', null),
                  const SizedBox(height: 12),
                  Row(
                    children: [
                      Expanded(
                        child: _Option(
                          icon: Icons.graphic_eq,
                          label: 'Onde',
                          detail: 'Le volume de chaque tranche',
                          selected: s.seek == SeekStyle.waveform,
                          onTap: () =>
                              s.update((s) => s.seek = SeekStyle.waveform),
                        ),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: _Option(
                          icon: Icons.equalizer,
                          label: 'Fréquences',
                          detail: 'Basses à gauche, aigus à droite',
                          selected: s.seek == SeekStyle.spectrum,
                          onTap: () =>
                              s.update((s) => s.seek = SeekStyle.spectrum),
                        ),
                      ),
                    ],
                  ),
                ],
              ),
              const _Section('Apparence'),
              _Card(
                children: [
                  const _Title('Thème', null),
                  const SizedBox(height: 12),
                  Row(
                    children: [
                      Expanded(
                        child: _Option(
                          leading: _Swatches(p),
                          label: 'Dynamique',
                          detail: 'Suit la pochette en cours',
                          selected: fixed == null,
                          onTap: () => app.useAsTheme(null),
                        ),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: _Option(
                          icon: Icons.push_pin_outlined,
                          label: 'Morceau fixe',
                          detail: fixed?.title ?? 'Appui long sur un morceau',
                          selected: fixed != null,
                          onTap: () {
                            if (fixed != null) return;
                            final current = app.player.current;
                            if (current != null) {
                              app.useAsTheme(current);
                            } else {
                              toast(
                                context,
                                'Appuie longuement sur un morceau, puis « Utiliser comme thème ».',
                              );
                            }
                          },
                        ),
                      ),
                    ],
                  ),
                  const _Divider(),
                  Row(
                    children: [
                      const Expanded(
                        child: _Title(
                          'Pochette en fond',
                          'Derrière le lecteur, floutée et discrète',
                        ),
                      ),
                      CupertinoSwitch(
                        value: s.backdrop,
                        activeTrackColor: p.primary,
                        onChanged: (v) => s.update((s) => s.backdrop = v),
                      ),
                    ],
                  ),
                  if (s.backdrop) ...[
                    const SizedBox(height: 16),
                    const _Title('Animation de la pochette', null),
                    const SizedBox(height: 10),
                    SizedBox(
                      width: double.infinity,
                      child: CupertinoSlidingSegmentedControl<BackdropMotion>(
                        groupValue: s.motion,
                        thumbColor: p.primary.withValues(alpha: 0.45),
                        backgroundColor: Shade.surfaceHigh,
                        onValueChanged: (v) {
                          if (v != null) s.update((s) => s.motion = v);
                        },
                        children: const {
                          BackdropMotion.drift: _Segment('Dérive lente'),
                          BackdropMotion.breathe: _Segment('Respiration'),
                          BackdropMotion.still: _Segment('Immobile'),
                        },
                      ),
                    ),
                    const SizedBox(height: 16),
                    Row(
                      children: [
                        const Expanded(child: _Title('Intensité', null)),
                        Text(
                          s.intensity < 0.3
                              ? 'Discret'
                              : s.intensity < 0.42
                              ? 'Moyen'
                              : 'Marqué',
                          style: Txt.small,
                        ),
                      ],
                    ),
                    SizedBox(
                      width: double.infinity,
                      child: CupertinoSlider(
                        value: s.intensity,
                        min: 0.12,
                        max: 0.5,
                        activeColor: p.primary,
                        onChanged: (v) => s.update((s) => s.intensity = v),
                      ),
                    ),
                    const Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: [
                        Text('Discret', style: Txt.small),
                        Text('Marqué', style: Txt.small),
                      ],
                    ),
                  ],
                ],
              ),
              const SizedBox(height: 16),
              _Card(
                children: [
                  const _Title(
                    "Icône de l'application",
                    "Celle de l'écran d'accueil",
                  ),
                  const SizedBox(height: 12),
                  GridView.count(
                    crossAxisCount: 3,
                    shrinkWrap: true,
                    physics: const NeverScrollableScrollPhysics(),
                    mainAxisSpacing: 12,
                    crossAxisSpacing: 12,
                    childAspectRatio: 0.82,
                    children: [
                      for (final bg in IconBackground.values)
                        _IconChoice(
                          background: bg,
                          selected: s.icon == bg,
                          onTap: () async {
                            s.update((s) => s.icon = bg);
                            try {
                              await setAppIcon(bg);
                            } on PlatformException {
                              if (context.mounted) {
                                toast(
                                  context,
                                  "L'icône n'a pas pu être changée.",
                                );
                              }
                            }
                          },
                        ),
                    ],
                  ),
                  const SizedBox(height: 10),
                  const Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Icon(Icons.info_outline, size: 16, color: Shade.info),
                      SizedBox(width: 8),
                      Expanded(
                        child: Text(
                          "iOS confirme le changement par un message : c'est normal.",
                          style: Txt.small,
                        ),
                      ),
                    ],
                  ),
                ],
              ),
              const _Section('Diffusion'),
              _Card(
                padding: EdgeInsets.zero,
                children: [
                  _Row(
                    icon: Icons.badge_outlined,
                    label: 'Nom sur le réseau',
                    value: s.networkName,
                    onTap: () async {
                      final name = await askName(
                        context,
                        title: 'Nom sur le réseau',
                        initial: s.networkName,
                        confirm: 'Enregistrer',
                      );
                      if (name != null) s.update((s) => s.networkName = name);
                    },
                  ),
                ],
              ),
              const _Section('Partage'),
              _Card(
                padding: EdgeInsets.zero,
                children: [
                  _Row(
                    icon: Icons.devices,
                    label: 'Appareils',
                    value: s.receive ? 'Mes appareils' : 'Désactivé',
                    onTap: () =>
                        Navigator.of(context)
                            .push(iosRoute((_) => const DevicesScreen())),
                  ),
                ],
              ),
              const _Section('À propos'),
              const _Card(
                padding: EdgeInsets.zero,
                children: [
                  _Row(
                    icon: Icons.info_outline,
                    label: 'Version',
                    value: appVersion,
                  ),
                ],
              ),
            ],
          ),
        ],
      ),
    );
  }
}

IconData _pulseIcon(PulseSource s) => switch (s) {
  PulseSource.bass => Icons.speaker,
  PulseSource.drums => Icons.album,
  PulseSource.voice => Icons.mic,
  PulseSource.highs => Icons.graphic_eq,
  PulseSource.all => Icons.equalizer,
};

(String, String) _pulseLabel(PulseSource s) => switch (s) {
  PulseSource.bass => ('Basses', 'La ligne de basse et la grosse caisse'),
  PulseSource.drums => (
    'Batterie',
    'Chaque coup : grosse caisse, caisse claire, cymbales',
  ),
  PulseSource.voice => (
    'Voix',
    'Les médiums, où se trouvent les voix (et guitares, piano)',
  ),
  PulseSource.highs => ('Aigus', 'Cymbales, charleston, sifflantes'),
  PulseSource.all => ('Tout', 'Le volume global'),
};

class _Section extends StatelessWidget {
  const _Section(this.text);

  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.fromLTRB(32, 24, 16, 8),
    child: Text(
      text,
      style: TextStyle(
        fontSize: 13,
        fontWeight: FontWeight.w600,
        color: ThighColors.of(context).primary,
      ),
    ),
  );
}

class _Card extends StatelessWidget {
  const _Card({
    required this.children,
    this.padding = const EdgeInsets.all(16),
  });

  final List<Widget> children;
  final EdgeInsets padding;

  @override
  Widget build(BuildContext context) => Container(
    margin: const EdgeInsets.symmetric(horizontal: 16),
    padding: padding,
    decoration: BoxDecoration(
      color: Shade.surface,
      borderRadius: BorderRadius.circular(12),
    ),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: children,
    ),
  );
}

class _Title extends StatelessWidget {
  const _Title(this.title, this.hint);

  final String title;
  final String? hint;

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      Text(
        title,
        style: const TextStyle(
          fontSize: 16,
          fontWeight: FontWeight.w600,
          color: Shade.text,
        ),
      ),
      if (hint != null)
        Padding(
          padding: const EdgeInsets.only(top: 2),
          child: Text(hint!, style: Txt.small),
        ),
    ],
  );
}

class _Divider extends StatelessWidget {
  const _Divider();

  @override
  Widget build(BuildContext context) => const Padding(
    padding: EdgeInsets.symmetric(vertical: 16),
    child: Divider(height: 1, color: Shade.outlineVariant),
  );
}

class _Segment extends StatelessWidget {
  const _Segment(this.text);

  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.symmetric(vertical: 8),
    child: Text(text, style: const TextStyle(fontSize: 13, color: Shade.text)),
  );
}

class _Chip extends StatelessWidget {
  const _Chip({
    required this.icon,
    required this.label,
    required this.selected,
    required this.onTap,
  });

  final IconData icon;
  final String label;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    return Semantics(
      button: true,
      selected: selected,
      child: GestureDetector(
        onTap: onTap,
        child: AnimatedContainer(
          duration: const Duration(milliseconds: 180),
          height: 36,
          padding: const EdgeInsets.symmetric(horizontal: 12),
          decoration: BoxDecoration(
            color: selected
                ? p.primary.withValues(alpha: 0.25)
                : Shade.surfaceHigh,
            borderRadius: BorderRadius.circular(18),
            border: Border.all(
              color: selected ? p.primary : Colors.transparent,
              width: 1.2,
            ),
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(icon, size: 16, color: selected ? p.primary : Shade.info),
              const SizedBox(width: 6),
              Text(
                label,
                style: TextStyle(
                  fontSize: 14,
                  color: Shade.text,
                  fontWeight: selected ? FontWeight.w600 : FontWeight.w500,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// A big choice card: icon, name and a line on what it does.
class _Option extends StatelessWidget {
  const _Option({
    this.icon,
    this.leading,
    required this.label,
    required this.detail,
    required this.selected,
    required this.onTap,
  });

  final IconData? icon;
  final Widget? leading;
  final String label;
  final String detail;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    return Semantics(
      button: true,
      selected: selected,
      child: GestureDetector(
        onTap: onTap,
        child: AnimatedContainer(
          duration: const Duration(milliseconds: 180),
          padding: const EdgeInsets.all(12),
          decoration: BoxDecoration(
            color: selected
                ? p.primary.withValues(alpha: 0.18)
                : Shade.surfaceHigh,
            borderRadius: BorderRadius.circular(12),
            border: Border.all(
              color: selected ? p.primary : Colors.transparent,
              width: 1.5,
            ),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              leading ??
                  Icon(
                    icon,
                    size: 22,
                    color: selected ? p.primary : Shade.info,
                  ),
              const SizedBox(height: 8),
              Text(
                label,
                style: const TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w600,
                  color: Shade.text,
                ),
              ),
              const SizedBox(height: 2),
              Text(
                detail,
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
                style: Txt.small,
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _Swatches extends StatelessWidget {
  const _Swatches(this.p);

  final Palette p;

  @override
  Widget build(BuildContext context) => SizedBox(
    height: 22,
    child: Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        for (final c in [p.primary, p.secondary, p.tertiary])
          Container(
            width: 14,
            height: 14,
            margin: const EdgeInsets.only(right: 4),
            decoration: BoxDecoration(color: c, shape: BoxShape.circle),
          ),
      ],
    ),
  );
}

class _IconChoice extends StatelessWidget {
  const _IconChoice({
    required this.background,
    required this.selected,
    required this.onTap,
  });

  final IconBackground background;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final p = ThighColors.of(context);
    return Semantics(
      button: true,
      selected: selected,
      label: iconName(background),
      child: GestureDetector(
        onTap: onTap,
        child: Column(
          children: [
            Expanded(
              child: AspectRatio(
                aspectRatio: 1,
                child: Container(
                  padding: const EdgeInsets.all(3),
                  decoration: BoxDecoration(
                    borderRadius: BorderRadius.circular(18),
                    border: Border.all(
                      color: selected ? p.primary : Colors.transparent,
                      width: 2,
                    ),
                  ),
                  child: AppIconPreview(background),
                ),
              ),
            ),
            const SizedBox(height: 6),
            ExcludeSemantics(
              child: Text(
                iconName(background),
                style: TextStyle(
                  fontSize: 12,
                  color: selected ? Shade.text : Shade.info,
                  fontWeight: selected ? FontWeight.w600 : FontWeight.w400,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _Row extends StatelessWidget {
  const _Row({
    required this.icon,
    required this.label,
    required this.value,
    this.onTap,
  });

  final IconData icon;
  final String label;
  final String value;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) => InkWell(
    onTap: onTap,
    borderRadius: BorderRadius.circular(12),
    child: Padding(
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
      child: Row(
        children: [
          Icon(icon, size: 22, color: Shade.info),
          const SizedBox(width: 12),
          Expanded(
            child: Text(
              label,
              style: const TextStyle(fontSize: 16, color: Shade.text),
            ),
          ),
          Text(value, style: const TextStyle(fontSize: 15, color: Shade.info)),
          if (onTap != null)
            const Padding(
              padding: EdgeInsets.only(left: 4),
              child: Icon(Icons.chevron_right, color: Shade.info),
            ),
        ],
      ),
    ),
  );
}
