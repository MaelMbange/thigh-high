package io.github.maelmbange.thighhigh.ui

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.maelmbange.thighhigh.AppIcon
import io.github.maelmbange.thighhigh.R
import io.github.maelmbange.thighhigh.ThemeTrack
import io.github.maelmbange.thighhigh.playback.PulseSource
import io.github.maelmbange.thighhigh.playback.SeekStyle

/**
 * The settings page: Lecteur, Apparence, Diffusion and À propos, each a card.
 * The choices are drawn (chips, previews) rather than described.
 */
@Composable
fun SettingsScreen(
    pulseSource: PulseSource,
    onPulseSource: (PulseSource) -> Unit,
    seekStyle: SeekStyle,
    onSeekStyle: (SeekStyle) -> Unit,
    themeFixed: Boolean,
    themeTrack: ThemeTrack?,
    onThemeFixed: (Boolean) -> Unit,
    backdrop: Backdrop,
    onBackdrop: (Backdrop) -> Unit,
    deviceName: String,
    onBack: () -> Unit,
    onUiStyle: (UiStyle) -> Unit = {},
    onPaperGrain: (Boolean) -> Unit = {},
    onBrushStrength: (Float) -> Unit = {},
    onUiMode: (UiMode) -> Unit = {},
    /** "Appareils": how many devices are paired for sharing. */
    pairedDevices: Int = 0,
    onOpenDevices: () -> Unit = {},
) {
    val background = MaterialTheme.colorScheme.background
    Column(Modifier.fillMaxSize().background(background)) {
        // The same plain bar whatever the scroll: no tinted "scrolled" state.
        Row(
            Modifier.fillMaxWidth().background(background).statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = TextColors.title)
            }
            Text(stringResource(R.string.settings), style = MaterialTheme.typography.titleLarge, color = TextColors.title)
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            Group(stringResource(R.string.settings_player))
            Card {
                Title(stringResource(R.string.pulse_title), stringResource(R.string.pulse_hint))
                PulseChips(pulseSource, onPulseSource)
                Text(
                    stringResource(labels(pulseSource).second),
                    Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextColors.info,
                )
                Divider()
                Title(stringResource(R.string.seek_style_title), null)
                Row(Modifier.padding(top = 12.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PreviewChoice(
                        seekStyle == SeekStyle.Waveform,
                        stringResource(R.string.seek_style_waveform),
                        stringResource(R.string.seek_style_waveform_short),
                        Modifier.weight(1f),
                        preview = { BarsPreview(WAVE) },
                    ) { onSeekStyle(SeekStyle.Waveform) }
                    PreviewChoice(
                        seekStyle == SeekStyle.Spectrum,
                        stringResource(R.string.seek_style_spectrum),
                        stringResource(R.string.seek_style_spectrum_short),
                        Modifier.weight(1f),
                        preview = { BarsPreview(SPECTRUM) },
                    ) { onSeekStyle(SeekStyle.Spectrum) }
                }
            }

            Group(stringResource(R.string.settings_appearance))
            Card {
                Title(stringResource(R.string.style_title), null)
                Row(Modifier.padding(top = 12.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PreviewChoice(
                        !Painterly.on,
                        stringResource(R.string.style_classic),
                        stringResource(R.string.style_classic_short),
                        Modifier.weight(1f),
                        preview = { StylePreview(painterly = false) },
                    ) { onUiStyle(UiStyle.Classic) }
                    PreviewChoice(
                        Painterly.on,
                        stringResource(R.string.style_painterly),
                        stringResource(R.string.style_painterly_short),
                        Modifier.weight(1f),
                        preview = { StylePreview(painterly = true) },
                    ) { onUiStyle(UiStyle.Painterly) }
                }
                Text(stringResource(R.string.mode_title), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleSmall, color = TextColors.title)
                Text(stringResource(R.string.mode_hint), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = TextColors.info)
                ModePicker(Painterly.mode, onUiMode)
                if (Painterly.on) {
                    Divider()
                    SwitchRow(
                        stringResource(R.string.paper_grain_title),
                        stringResource(R.string.paper_grain_hint),
                        Painterly.grain,
                    ) { onPaperGrain(it) }
                    Text(stringResource(R.string.brush_strength_title), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge, color = TextColors.title)
                    Slider(
                        value = Painterly.strength,
                        onValueChange = onBrushStrength,
                        colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                    )
                    Row {
                        Text(stringResource(R.string.brush_clean), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = TextColors.info)
                        Text(stringResource(R.string.brush_painted), style = MaterialTheme.typography.labelSmall, color = TextColors.info)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Card {
                Title(stringResource(R.string.theme_title), null)
                Row(Modifier.padding(top = 12.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val colors = MaterialTheme.colorScheme
                    PreviewChoice(
                        !themeFixed,
                        stringResource(R.string.theme_dynamic),
                        stringResource(R.string.theme_dynamic_short),
                        Modifier.weight(1f),
                        preview = { Swatches(listOf(colors.primary, colors.secondary, colors.tertiary)) },
                    ) { onThemeFixed(false) }
                    PreviewChoice(
                        themeFixed,
                        stringResource(R.string.theme_fixed),
                        themeTrack?.let { stringResource(R.string.theme_fixed_detail, it.title) }
                            ?: stringResource(R.string.theme_fixed_short),
                        Modifier.weight(1f),
                        enabled = themeTrack != null,
                        preview = {
                            if (themeTrack != null) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TrackThumb(themeTrack.trackId, size = 40.dp)
                                    Swatches(listOf(themeTrack.palette.primary, themeTrack.palette.secondary, themeTrack.palette.tertiary))
                                }
                            } else {
                                EmptyThumb()
                            }
                        },
                    ) { onThemeFixed(true) }
                }
                Divider()
                SwitchRow(
                    stringResource(R.string.backdrop_title),
                    stringResource(R.string.backdrop_hint),
                    backdrop.enabled,
                ) { onBackdrop(backdrop.copy(enabled = it)) }
                Column(Modifier.alpha(if (backdrop.enabled) 1f else 0.4f)) {
                    Text(stringResource(R.string.backdrop_motion), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge, color = TextColors.title)
                    MotionPicker(backdrop.motion, backdrop.enabled) { onBackdrop(backdrop.copy(motion = it)) }
                    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.backdrop_intensity), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = TextColors.title)
                        Text(
                            stringResource(if (backdrop.intensity < 0.5f) R.string.backdrop_soft else R.string.backdrop_strong),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Slider(
                        value = backdrop.intensity,
                        onValueChange = { onBackdrop(backdrop.copy(intensity = it)) },
                        enabled = backdrop.enabled,
                        colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                    )
                    Row {
                        Text(stringResource(R.string.backdrop_soft), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = TextColors.info)
                        Text(stringResource(R.string.backdrop_strong), style = MaterialTheme.typography.labelSmall, color = TextColors.info)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Card {
                Title(stringResource(R.string.app_icon_title), stringResource(R.string.app_icon_short))
                AppIconPicker(Modifier.padding(top = 14.dp))
                Row(
                    Modifier.padding(top = 14.dp).fillMaxWidth().clip(appShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Default.Info, null, Modifier.size(18.dp), tint = TextColors.info)
                    Text(stringResource(R.string.app_icon_note), style = MaterialTheme.typography.bodySmall, color = TextColors.info)
                }
            }

            Group(stringResource(R.string.settings_cast))
            val context = LocalContext.current
            Card(padding = 4.dp) {
                InfoRow(Icons.Default.Smartphone, stringResource(R.string.settings_device_name), deviceName, chevron = true) {
                    // The name comes from the phone's own settings (À propos du téléphone).
                    runCatching { context.startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }
                }
                InfoRow(
                    Icons.Default.Devices,
                    stringResource(R.string.share_devices),
                    androidx.compose.ui.res.pluralStringResource(R.plurals.share_paired_short, pairedDevices, pairedDevices),
                    chevron = true,
                    onClick = onOpenDevices,
                )
            }

            Group(stringResource(R.string.settings_about))
            val version = remember {
                runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
            }
            Card(padding = 4.dp) {
                InfoRow(Icons.Default.Info, stringResource(R.string.settings_version), version)
            }
        }
    }
}

@Composable
private fun Group(title: String) {
    Text(
        title,
        Modifier.padding(start = 4.dp, end = 4.dp, top = 20.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun Card(padding: androidx.compose.ui.unit.Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().inkOutline(16.dp, 0.55f).clip(appShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(padding),
        content = content,
    )
}

@Composable
private fun Title(title: String, hint: String?) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = TextColors.title)
    if (hint != null) Text(hint, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = TextColors.info)
}

@Composable
private fun Divider() {
    HorizontalDivider(Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun PulseChips(selected: PulseSource, onPick: (PulseSource) -> Unit) {
    Row(
        Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PulseSource.entries.forEach { source ->
            val on = source == selected
            val accent = MaterialTheme.colorScheme.primary
            Row(
                Modifier
                    .clip(appShape(10.dp))
                    .background(if (on) accent.copy(alpha = 0.22f) else Color.Transparent)
                    .border(1.dp, if (on) Color.Transparent else MaterialTheme.colorScheme.outline, appShape(10.dp))
                    .selectable(on, role = Role.RadioButton) { onPick(source) }
                    .heightIn(min = 36.dp)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(if (on) Icons.Default.Check else pulseIcon(source), null, Modifier.size(16.dp), tint = if (on) accent else TextColors.info)
                Text(
                    stringResource(if (source == PulseSource.All) R.string.pulse_all_short else labels(source).first),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) accent else TextColors.title,
                )
            }
        }
    }
}

private fun pulseIcon(source: PulseSource): ImageVector = when (source) {
    PulseSource.Bass -> Icons.Default.Speaker
    PulseSource.Drums -> Icons.Default.Album
    PulseSource.Voice -> Icons.Default.Mic
    PulseSource.Highs -> Icons.Default.GraphicEq
    PulseSource.All -> Icons.Default.Equalizer
}

private fun labels(source: PulseSource): Pair<Int, Int> = when (source) {
    PulseSource.Bass -> R.string.pulse_bass to R.string.pulse_bass_detail
    PulseSource.Drums -> R.string.pulse_drums to R.string.pulse_drums_detail
    PulseSource.Voice -> R.string.pulse_voice to R.string.pulse_voice_detail
    PulseSource.Highs -> R.string.pulse_highs to R.string.pulse_highs_detail
    PulseSource.All -> R.string.pulse_all to R.string.pulse_all_detail
}

/** A choice shown as a drawn preview, its name and one line; outlined in the accent when picked. */
@Composable
private fun PreviewChoice(
    selected: Boolean,
    name: String,
    detail: String,
    modifier: Modifier,
    enabled: Boolean = true,
    preview: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val shape = appShape(12.dp)
    Column(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(2.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, shape)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(10.dp)
            .alpha(if (enabled) 1f else 0.6f),
    ) {
        Box(Modifier.height(40.dp), contentAlignment = Alignment.CenterStart) { preview() }
        Text(name, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall, color = TextColors.title)
        Text(detail, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = TextColors.info)
    }
}

/** A tiny drawing of each style: a dark card with a crisp chip, or paper with painted blobs. */
@Composable
private fun StylePreview(painterly: Boolean) {
    if (!painterly) {
        Row(
            Modifier.size(width = 120.dp, height = 36.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF1E1E1E)).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFE8A54B)))
            Box(Modifier.width(60.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF9A9A9A)))
        }
    } else {
        val s = Painterly.strength.coerceAtLeast(0.4f)
        Row(
            Modifier.size(width = 120.dp, height = 36.dp).clip(WobblyShape(10.dp, s, 21)).background(Painterly.Paper).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            listOf(Painterly.Pink, Painterly.Sky, Painterly.Lavender).forEachIndexed { i, c ->
                Box(Modifier.size(22.dp).clip(WobblyShape(8.dp, s, 30 + i)).background(c).border(1.5.dp, Painterly.Ink.copy(alpha = 0.6f), WobblyShape(8.dp, s, 40 + i)))
            }
        }
    }
}

private val WAVE = listOf(14, 22, 30, 18, 26, 34, 20, 12, 24, 32, 16, 28, 22, 10)
private val SPECTRUM = listOf(32, 34, 28, 24, 26, 20, 17, 19, 14, 12, 10, 8, 7, 5)

@Composable
private fun BarsPreview(heights: List<Int>) {
    val color = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
    Canvas(Modifier.width(130.dp).height(36.dp)) {
        val w = 6.dp.toPx()
        val step = 9.dp.toPx()
        heights.forEachIndexed { i, h ->
            val hp = h.dp.toPx().coerceAtMost(size.height)
            drawRoundRect(color, Offset(i * step, size.height - hp), Size(w, hp), CornerRadius(2.dp.toPx()))
        }
    }
}

@Composable
private fun Swatches(colors: List<Color>) {
    val ring = MaterialTheme.colorScheme.surfaceContainerHigh
    Row {
        colors.forEachIndexed { i, c ->
            Box(
                Modifier.offset(x = (-6 * i).dp).size(18.dp).clip(CircleShape).background(ring).padding(2.dp).clip(CircleShape).background(c),
            )
        }
    }
}

@Composable
private fun EmptyThumb() {
    val outline = MaterialTheme.colorScheme.outline
    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawRoundRect(
                outline,
                cornerRadius = CornerRadius(8.dp.toPx()),
                style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))),
            )
        }
        Icon(Icons.Default.MusicNote, null, Modifier.size(18.dp), tint = TextColors.info)
    }
}

@Composable
private fun SwitchRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = TextColors.title)
            Text(hint, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = TextColors.info)
        }
        Switch(checked = checked, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModePicker(selected: UiMode, onPick: (UiMode) -> Unit) {
    val names = listOf(
        Triple(UiMode.System, R.string.mode_system, Icons.Default.Smartphone),
        Triple(UiMode.Light, R.string.mode_light, Icons.Default.LightMode),
        Triple(UiMode.Dark, R.string.mode_dark, Icons.Default.DarkMode),
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        names.forEachIndexed { i, (mode, name, icon) ->
            SegmentedButton(
                selected = mode == selected,
                onClick = { onPick(mode) },
                shape = SegmentedButtonDefaults.itemShape(i, names.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                    activeContentColor = MaterialTheme.colorScheme.primary,
                    inactiveContainerColor = Color.Transparent,
                ),
                icon = { Icon(icon, null, Modifier.size(18.dp)) },
                label = { Text(stringResource(name), maxLines = 1, style = MaterialTheme.typography.labelMedium) },
            )
        }
    }
}

@Composable
private fun MotionPicker(selected: CoverMotion, enabled: Boolean, onPick: (CoverMotion) -> Unit) {
    val names = listOf(
        CoverMotion.Drift to R.string.backdrop_drift,
        CoverMotion.Breathe to R.string.backdrop_breathe,
        CoverMotion.Still to R.string.backdrop_still,
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        names.forEachIndexed { i, (motion, name) ->
            SegmentedButton(
                selected = motion == selected,
                onClick = { onPick(motion) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(i, names.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                    activeContentColor = MaterialTheme.colorScheme.primary,
                    inactiveContainerColor = Color.Transparent,
                ),
                label = { Text(stringResource(name), maxLines = 1, style = MaterialTheme.typography.labelMedium) },
            )
        }
    }
}

@Composable
private fun InfoRow(icon: ImageVector, title: String, value: String, chevron: Boolean = false, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clip(appShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 56.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, tint = TextColors.info)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = TextColors.title)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = TextColors.info, textAlign = TextAlign.End)
        if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextColors.info)
    }
}

/** The six launcher icons in a 3 x 2 grid; a tap applies one straight away. */
@Composable
internal fun AppIconPicker(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var current by remember { mutableStateOf(AppIcon.current(context)) }
    Column(
        modifier.selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AppIcon.entries.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { icon ->
                    val label = stringResource(icon.label)
                    IconTile(icon, label, icon == current, Modifier.weight(1f)) {
                        if (icon != current) {
                            AppIcon.set(context, icon)
                            current = icon
                            Toast.makeText(context, context.getString(R.string.app_icon_set, label), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IconTile(icon: AppIcon, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val shape = appShape(14.dp)
    Column(
        modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(2.dp, if (selected) accent else Color.Transparent, shape)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(top = 12.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val brush = if (icon.diagonal) {
            Brush.linearGradient(listOf(icon.top, icon.bottom))
        } else {
            Brush.verticalGradient(listOf(icon.top, icon.bottom))
        }
        Box(Modifier.size(56.dp).clip(appShape(13.dp)).background(brush), contentAlignment = Alignment.Center) {
            // The foreground is drawn on a 108 dp canvas whose visible part is the middle 72 dp.
            Image(
                painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.requiredSize(84.dp),
            )
        }
        Text(
            label,
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) accent else TextColors.title,
        )
    }
}

