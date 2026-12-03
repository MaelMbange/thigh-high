package io.github.maelmbange.thighhigh.ui

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import io.github.maelmbange.thighhigh.AppIcon
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.maelmbange.thighhigh.R
import io.github.maelmbange.thighhigh.playback.PulseSource
import io.github.maelmbange.thighhigh.playback.SeekStyle
import io.github.maelmbange.thighhigh.ThemeTrack
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

/** The app's settings: what the player's animation follows, the seek bar style and the theme. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    pulseSource: PulseSource,
    onPulseSource: (PulseSource) -> Unit,
    onDismiss: () -> Unit,
    seekStyle: SeekStyle = SeekStyle.Waveform,
    onSeekStyle: (SeekStyle) -> Unit = {},
    themeFixed: Boolean = false,
    themeTrack: ThemeTrack? = null,
    onThemeFixed: (Boolean) -> Unit = {},
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Stops under the status bar and the camera, however tall it gets.
        modifier = Modifier.statusBarsPadding(),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                stringResource(R.string.settings),
                Modifier.padding(horizontal = 24.dp),
                style = MaterialTheme.typography.titleLarge,
                color = TextColors.title,
            )
            Section(stringResource(R.string.pulse_title), stringResource(R.string.pulse_hint))
            Column(Modifier.selectableGroup()) {
                PulseSource.entries.forEach { source ->
                    val (name, detail) = labels(source)
                    Choice(source == pulseSource, stringResource(name), stringResource(detail)) { onPulseSource(source) }
                }
            }
            Section(stringResource(R.string.seek_style_title), stringResource(R.string.seek_style_hint))
            Column(Modifier.selectableGroup()) {
                Choice(seekStyle == SeekStyle.Waveform, stringResource(R.string.seek_style_waveform), stringResource(R.string.seek_style_waveform_detail)) {
                    onSeekStyle(SeekStyle.Waveform)
                }
                Choice(seekStyle == SeekStyle.Spectrum, stringResource(R.string.seek_style_spectrum), stringResource(R.string.seek_style_spectrum_detail)) {
                    onSeekStyle(SeekStyle.Spectrum)
                }
            }
            Section(stringResource(R.string.theme_title), stringResource(R.string.theme_hint))
            Column(Modifier.selectableGroup()) {
                Choice(!themeFixed, stringResource(R.string.theme_dynamic), stringResource(R.string.theme_dynamic_detail)) {
                    onThemeFixed(false)
                }
                Choice(
                    themeFixed,
                    stringResource(R.string.theme_fixed),
                    themeTrack?.let { stringResource(R.string.theme_fixed_detail, it.title) }
                        ?: stringResource(R.string.theme_fixed_none),
                    enabled = themeTrack != null,
                    leading = themeTrack?.let { { TrackThumb(it.trackId, size = 32.dp) } },
                ) { onThemeFixed(true) }
            }
            Section(stringResource(R.string.app_icon_title), stringResource(R.string.app_icon_hint))
            AppIconPicker()
        }
    }
}

/** The six launcher icons in a 3 x 2 grid; a tap applies one straight away. */
@Composable
private fun AppIconPicker() {
    val context = LocalContext.current
    var current by remember { mutableStateOf(AppIcon.current(context)) }
    Column(
        Modifier.padding(horizontal = 24.dp, vertical = 8.dp).selectableGroup(),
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
    val shape = RoundedCornerShape(14.dp)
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
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(13.dp)).background(brush), contentAlignment = Alignment.Center) {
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

@Composable
private fun Section(title: String, hint: String) {
    Text(
        title,
        Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
    Text(
        hint,
        Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodySmall,
        color = TextColors.info,
    )
}

@Composable
private fun Choice(
    selected: Boolean,
    name: String,
    detail: String,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    ListItem(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 8.dp),
        leadingContent = { RadioButton(selected = selected, onClick = null, enabled = enabled) },
        headlineContent = { Text(name) },
        supportingContent = { Text(detail) },
        trailingContent = leading,
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            headlineColor = if (enabled) TextColors.title else TextColors.info,
            supportingColor = TextColors.info,
        ),
    )
}

private fun labels(source: PulseSource): Pair<Int, Int> = when (source) {
    PulseSource.Bass -> R.string.pulse_bass to R.string.pulse_bass_detail
    PulseSource.Drums -> R.string.pulse_drums to R.string.pulse_drums_detail
    PulseSource.Voice -> R.string.pulse_voice to R.string.pulse_voice_detail
    PulseSource.Highs -> R.string.pulse_highs to R.string.pulse_highs_detail
    PulseSource.All -> R.string.pulse_all to R.string.pulse_all_detail
}
