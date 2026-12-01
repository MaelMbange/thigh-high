package io.github.maelmbange.thighhigh.ui

import androidx.compose.foundation.layout.Column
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
        }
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
