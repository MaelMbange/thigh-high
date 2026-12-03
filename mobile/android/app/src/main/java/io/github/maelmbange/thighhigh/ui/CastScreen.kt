package io.github.maelmbange.thighhigh.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Wifi
import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.maelmbange.thighhigh.R
import io.github.maelmbange.thighhigh.cast.CastNotice
import io.github.maelmbange.thighhigh.cast.CastUi
import io.github.maelmbange.thighhigh.cast.Found
import io.github.maelmbange.thighhigh.cast.CastListener
import io.github.maelmbange.thighhigh.cast.PairedDevice
import io.github.maelmbange.thighhigh.cast.RadioOption
import androidx.compose.material.icons.filled.Radio
import io.github.maelmbange.thighhigh.playback.PulseSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Groups
import io.github.maelmbange.thighhigh.library.Track

/**
 * The broadcast screen: "Diffuser" makes this phone a radio for the
 * network, "S'abonner" listens to one. Everything else (finding devices,
 * the code, the audio) is in CastController.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastScreen(
    ui: CastUi,
    notice: CastNotice?,
    hasTrack: Boolean,
    heardMs: () -> Long,
    onClose: () -> Unit,
    onBroadcast: () -> Unit,
    onStartBroadcast: () -> Unit,
    /** The back arrow before the start: back to Diffuser / S'abonner. */
    onCancelBroadcast: () -> Unit,
    onListen: () -> Unit,
    onSetOpen: (Boolean) -> Unit,
    onForgetPaired: (String) -> Unit,
    onForgetAllPaired: () -> Unit,
    onStopBroadcast: () -> Unit,
    onConnect: (Found) -> Unit,
    onSubmitCode: (String) -> Unit,
    onCancel: () -> Unit,
    onStopListening: () -> Unit,
    onSwitchChannel: () -> Unit,
    onBack: () -> Unit,
    pulseSource: PulseSource = PulseSource.Bass,
    /** The playlists that can be broadcast as radios. */
    radios: List<RadioOption> = emptyList(),
    onSetRadio: (String, Boolean) -> Unit = { _, _ -> },
    /** Hears another channel of the device listened to. */
    onTune: (Int) -> Unit = {},
    /** "Jam": a broadcast every listener can add tracks to. */
    onJam: () -> Unit = {},
    /** This phone's tracks, to add to a jam. */
    library: List<Track> = emptyList(),
    onJamAdd: (List<Track>) -> Unit = {},
    onJamRemove: (Int) -> Unit = {},
    onJamSkip: () -> Unit = {},
    onJamPause: () -> Unit = {},
    /** This phone's name on the network. */
    deviceName: String = "",
) {
    // Listening takes the whole screen: the player's, without its controls.
    if (ui is CastUi.Listening) {
        val jam = ui.jam?.let { pool ->
            JamControls(
                pool, ui.sending, library, host = false, paused = !ui.playing, onAdd = onJamAdd, onRemove = onJamRemove,
                me = deviceName, people = pool.entries.map { it.addedBy } + deviceName,
            )
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Listening(ui, heardMs, onStopListening, onSwitchChannel, onTune, pulseSource, jam)
        }
        return
    }
    // Hosting a jam: its player, with the code and devices one tap away.
    var jamSettings by rememberSaveable { mutableStateOf(false) }
    if (ui is CastUi.Broadcasting && ui.jam && !jamSettings) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            LivePlayerScreen(
                from = ui.name,
                track = ui.jamTrack,
                playing = !ui.jamPaused && ui.jamTrack != null,
                positionMs = heardMs,
                onStop = onStopBroadcast,
                onSwitch = {},
                pulseSource = pulseSource,
                jam = JamControls(
                    ui.pool, 0, library, host = true, paused = ui.jamPaused,
                    onAdd = onJamAdd, onRemove = onJamRemove, onSkip = onJamSkip, onTogglePause = onJamPause,
                    onSettings = { jamSettings = true },
                    me = ui.name, people = ui.listeners.map { it.name },
                    code = ui.code.takeIf { !ui.open },
                ),
            )
        }
        return
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            TopAppBar(
                title = { Text(stringResource(R.string.cast), color = TextColors.title) },
                navigationIcon = {
                    // Within a step, back does what its "Annuler" does.
                    IconButton(
                        onClick = when (ui) {
                            is CastUi.ReadyToBroadcast -> onCancelBroadcast
                            is CastUi.Browsing -> onBack
                            else -> onClose
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
            notice?.let {
                Text(
                    noticeText(it),
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp).testTag("castNotice"),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            // Slides between steps; within a step, its content just updates.
            // Preparing and running a broadcast are one page: starting it only
            // changes what is shown on it, the page itself stays.
            AnimatedContent(
                ui,
                contentKey = { if (it is CastUi.ReadyToBroadcast || it is CastUi.Broadcasting) CastUi.Broadcasting::class else it::class },
                label = "cast",
                modifier = Modifier.fillMaxSize(),
            ) { state ->
                when (state) {
                    CastUi.Idle -> Choice(onBroadcast, onListen, onJam)
                    is CastUi.ReadyToBroadcast if state.jam ->
                        JamStart(state, onSetOpen, onStart = { jamSettings = false; onStartBroadcast() }, onJoin = onListen)
                    is CastUi.ReadyToBroadcast, is CastUi.Broadcasting ->
                        Broadcast(
                            state, hasTrack, onSetOpen,
                            onStart = { jamSettings = false; onStartBroadcast() },
                            onForgetPaired, onForgetAllPaired, onStopBroadcast, radios, onSetRadio,
                            onBackToJam = { jamSettings = false },
                        )
                    is CastUi.Browsing -> Browsing(state, onConnect, onBack)
                    is CastUi.Connecting -> Waiting(stringResource(R.string.cast_connecting, state.name), onCancel)
                    is CastUi.AskingCode -> AskCode(state, onSubmitCode, onCancel)
                    // Drawn above, over the whole screen.
                    is CastUi.Listening -> Unit
                }
            }
        }
    }
}

@Composable
private fun noticeText(notice: CastNotice): String = stringResource(
    when (notice) {
        CastNotice.WrongCode -> R.string.cast_wrong_code
        CastNotice.CodeChanged -> R.string.cast_code_changed
        CastNotice.Full -> R.string.cast_full
        CastNotice.OtherVersion -> R.string.cast_other_version
        CastNotice.Unreachable -> R.string.cast_unreachable
        CastNotice.Ended -> R.string.cast_ended
        CastNotice.Lost -> R.string.cast_lost
        CastNotice.CantStart -> R.string.cast_cant_start
        CastNotice.NeedsCodeAgain -> R.string.cast_needs_code_again
        CastNotice.JamRefused -> R.string.jam_refused
        CastNotice.JamSendFailed -> R.string.jam_send_failed
    }
)

/** The two big buttons. */
@Composable
private fun Choice(onBroadcast: () -> Unit, onListen: () -> Unit, onJam: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text(stringResource(R.string.cast_intro), color = TextColors.info, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        BigButton(Icons.Default.Podcasts, stringResource(R.string.cast_broadcast), stringResource(R.string.cast_broadcast_hint), onBroadcast)
        BigButton(Icons.Default.Headphones, stringResource(R.string.cast_listen), stringResource(R.string.cast_listen_hint), onListen)
        BigButton(Icons.Default.Groups, stringResource(R.string.jam), stringResource(R.string.jam_hint), onJam)
        Text(
            stringResource(R.string.cast_privacy),
            color = TextColors.info,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun BigButton(icon: ImageVector, title: String, hint: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(20.dp))
            Column {
                Text(title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
                Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}

@Composable
private fun OpenSwitch(open: Boolean, onSetOpen: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onSetOpen(!open) }
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (open) Icons.Default.LockOpen else Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.secondary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            // On: open to everyone. Off: a code is asked.
            Text(
                stringResource(if (open) R.string.cast_open else R.string.cast_mode_code),
                color = TextColors.title,
                style = MaterialTheme.typography.titleMedium,
            )
            // Says plainly what the switch does in its current position.
            Text(
                stringResource(if (open) R.string.cast_open_no_code else R.string.cast_open_needs_code),
                color = TextColors.info,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(open, onCheckedChange = onSetOpen, modifier = Modifier.testTag("castOpen"))
    }
}

/**
 * Diffuser, before and after the start: who may listen, then an explicit
 * start; once running, the code, who listens and the paired devices appear
 * below the same header.
 */
@Composable
private fun Broadcast(
    state: CastUi,
    hasTrack: Boolean,
    onSetOpen: (Boolean) -> Unit,
    onStart: () -> Unit,
    onForgetPaired: (String) -> Unit,
    onForgetAll: () -> Unit,
    onStop: () -> Unit,
    radios: List<RadioOption>,
    onSetRadio: (String, Boolean) -> Unit,
    onBackToJam: () -> Unit = {},
) {
    val running = state as? CastUi.Broadcasting
    val name = running?.name ?: (state as CastUi.ReadyToBroadcast).name
    val open = running?.open ?: (state as CastUi.ReadyToBroadcast).open
    val jam = running?.jam ?: (state as CastUi.ReadyToBroadcast).jam
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(if (jam) Icons.Default.Groups else Icons.Default.Podcasts, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            if (jam) {
                Text(stringResource(R.string.jam_explain), color = TextColors.info, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                stringResource(if (running != null) R.string.cast_visible_as else R.string.cast_will_appear_as, name),
                color = TextColors.title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            if (running != null && !running.visible) {
                Text(stringResource(R.string.cast_not_visible), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
            OpenSwitch(open, onSetOpen)
            if (running != null) {
                if (!open) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer).padding(16.dp).testTag("castCode"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            stringResource(R.string.cast_code_label),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            running.code.chunked(3).joinToString(" "),
                            fontSize = 44.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
            if (!hasTrack && !jam) {
                Text(stringResource(R.string.cast_play_something), color = TextColors.info, textAlign = TextAlign.Center)
            }
            if (!jam) RadioList(radios, running?.listeners, onSetRadio)
            if (running != null) DeviceList(running.paired, running.listeners, onForgetPaired, onForgetAll)
        }
        if (running != null) {
            if (jam) {
                Button(onClick = onBackToJam, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(stringResource(R.string.jam_back)) }
                OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.jam_stop)) }
            } else {
                Button(onClick = onStop, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(stringResource(R.string.cast_stop_broadcast)) }
            }
        } else {
            // No "Annuler" here: the back arrow leaves without broadcasting.
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth().padding(top = 12.dp).testTag("castStart")) {
                Text(stringResource(if (jam) R.string.jam_start else R.string.cast_start_broadcast))
            }
        }
    }
}

/**
 * Starting a jam: two lines on what it is, who may join (open or with a
 * code), the name others will see, then "Lancer le jam". Below, a way to
 * join someone else's jam instead.
 */
@Composable
private fun JamStart(state: CastUi.ReadyToBroadcast, onSetOpen: (Boolean) -> Unit, onStart: () -> Unit, onJoin: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(20.dp),
        ) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Groups, null, tint = MaterialTheme.colorScheme.primary) }
            Text(
                stringResource(R.string.jam_together),
                Modifier.padding(top = 14.dp),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextColors.title,
            )
            Text(stringResource(R.string.jam_together_hint), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = TextColors.info)

            Text(stringResource(R.string.jam_who_joins), Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleSmall, color = TextColors.title)
            val options = listOf(true to R.string.cast_open, false to R.string.cast_mode_code)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 10.dp).testTag("castOpen")) {
                options.forEachIndexed { i, (open, label) ->
                    SegmentedButton(
                        selected = state.open == open,
                        onClick = { onSetOpen(open) },
                        shape = SegmentedButtonDefaults.itemShape(i, options.size),
                        icon = { Icon(if (open) Icons.Default.LockOpen else Icons.Default.Lock, null, Modifier.size(18.dp)) },
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                            activeContentColor = MaterialTheme.colorScheme.primary,
                            inactiveContainerColor = Color.Transparent,
                        ),
                        label = { Text(stringResource(label)) },
                    )
                }
            }
            Text(
                stringResource(if (state.open) R.string.jam_open_hint else R.string.jam_code_hint),
                Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = TextColors.info,
            )
            Row(
                Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Wifi, null, Modifier.size(18.dp), tint = TextColors.info)
                Text(
                    stringResource(R.string.jam_visible_as, state.name),
                    Modifier.padding(start = 10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextColors.info,
                )
            }
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth().padding(top = 18.dp).height(48.dp).testTag("castStart")) {
                Icon(Icons.Default.PlayArrow, null)
                Text(stringResource(R.string.jam_start), Modifier.padding(start = 6.dp))
            }
        }
        Text(
            stringResource(R.string.jam_join_title),
            Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp),
            style = MaterialTheme.typography.titleMedium,
            color = TextColors.title,
        )
        Surface(
            onClick = onJoin,
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(stringResource(R.string.jam_join_search), color = TextColors.title, style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.jam_join_hint), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextColors.info)
            }
        }
    }
}

/**
 * The playlists, each with a switch: on, it is offered as a radio that
 * listeners can tune to instead of what this phone plays.
 */
@Composable
private fun RadioList(radios: List<RadioOption>, listening: List<CastListener>?, onSetRadio: (String, Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(vertical = 8.dp)) {
        Text(
            stringResource(R.string.cast_radios_title),
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            color = TextColors.title,
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            stringResource(if (radios.isEmpty()) R.string.cast_radios_none else R.string.cast_radios_hint),
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            color = TextColors.info,
            style = MaterialTheme.typography.bodySmall,
        )
        radios.forEach { radio ->
            val heard = listening?.count { it.radio == radio.name && radio.on } ?: 0
            Row(
                Modifier.fillMaxWidth().height(56.dp)
                    .clickable(enabled = radio.trackCount > 0) { onSetRadio(radio.playlistId, !radio.on) }
                    .padding(start = 16.dp, end = 16.dp).testTag("castRadioRow"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Radio, null, tint = if (heard > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(radio.name, color = TextColors.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (heard > 0) stringResource(R.string.cast_radio_listeners, radio.trackCount, heard)
                        else stringResource(R.string.cast_radio_tracks, radio.trackCount),
                        color = if (heard > 0) TextColors.genre else TextColors.info,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    radio.on,
                    onCheckedChange = { onSetRadio(radio.playlistId, it) },
                    enabled = radio.trackCount > 0,
                    modifier = Modifier.testTag("castRadio"),
                )
            }
        }
    }
}

/**
 * Every device of this broadcast in one list: the paired ones (listening or
 * not), each with its own "forget", then those listening without the code
 * (open), marked "(ouvert)". A paired device listening keeps its one line.
 */
@Composable
private fun DeviceList(
    paired: List<PairedDevice>,
    listening: List<CastListener>,
    onForget: (String) -> Unit,
    onForgetAll: () -> Unit,
) {
    val listeningIds = listening.mapNotNull { it.pairedId }.toSet()
    val radioOf = listening.filter { it.pairedId != null }.associate { it.pairedId to it.radio }
    val guests = listening.filter { it.pairedId == null || paired.none { p -> p.id == it.pairedId } }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(vertical = 8.dp)) {
        Text(
            stringResource(R.string.cast_devices_title),
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            color = TextColors.title,
            style = MaterialTheme.typography.titleSmall,
        )
        if (paired.isEmpty() && guests.isEmpty()) {
            Text(
                stringResource(R.string.cast_devices_none),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = TextColors.info,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        paired.forEach { device ->
            val radio = radioOf[device.id]
            DeviceRow(
                device.name,
                when {
                    radio != null -> stringResource(R.string.cast_device_listening_radio, radio)
                    device.id in listeningIds -> stringResource(R.string.cast_device_listening)
                    else -> stringResource(R.string.cast_device_paired)
                },
                listening = device.id in listeningIds,
                onForget = { onForget(device.id) },
            )
        }
        guests.forEach { guest ->
            DeviceRow(
                guest.name,
                guest.radio?.let { stringResource(R.string.cast_device_listening_radio_open, it) }
                    ?: stringResource(R.string.cast_device_listening_open),
                listening = true,
                onForget = null,
            )
        }
        if (paired.isNotEmpty()) {
            TextButton(onClick = onForgetAll, modifier = Modifier.padding(horizontal = 8.dp).testTag("castForgetAll")) {
                Text(stringResource(R.string.cast_forget_all))
            }
        }
    }
}

@Composable
private fun DeviceRow(name: String, status: String, listening: Boolean, onForget: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp, end = 4.dp).testTag("castDeviceRow"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Smartphone, null, tint = if (listening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name.ifEmpty { "?" }, color = TextColors.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(status, color = if (listening) TextColors.genre else TextColors.info, style = MaterialTheme.typography.bodySmall)
        }
        if (onForget != null) {
            IconButton(onClick = onForget) {
                Icon(Icons.Default.Delete, stringResource(R.string.cast_forget_one, name))
            }
        }
    }
}

@Composable
private fun Browsing(ui: CastUi.Browsing, onConnect: (Found) -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(vertical = 8.dp)) {
        Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.cast_searching), color = TextColors.info)
        }
        LazyColumn(Modifier.weight(1f)) {
            items(ui.found, key = { it.key }) { device ->
                ListItem(
                    headlineContent = { Text(device.name, color = TextColors.title) },
                    supportingContent = {
                        Text(
                            stringResource(
                                when {
                                    !device.compatible -> R.string.cast_device_other_version
                                    device.jam && device.open -> R.string.cast_device_jam_open
                                    device.jam -> R.string.cast_device_jam_code
                                    device.open -> R.string.cast_device_open
                                    else -> R.string.cast_device_code
                                }
                            ),
                            color = TextColors.genre,
                        )
                    },
                    leadingContent = { Icon(if (device.jam) Icons.Default.Groups else Icons.Default.Podcasts, null, tint = MaterialTheme.colorScheme.primary) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                    modifier = Modifier.clickable { onConnect(device) }.testTag("castDevice"),
                )
            }
        }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().padding(24.dp)) {
            Text(stringResource(R.string.cast_cancel))
        }
    }
}

@Composable
private fun Waiting(text: String, onCancel: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Text(text, color = TextColors.info, textAlign = TextAlign.Center)
        OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.cast_cancel)) }
    }
}

@Composable
private fun AskCode(ui: CastUi.AskingCode, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.cast_enter_code, ui.name), color = TextColors.title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        OutlinedTextField(
            value = code,
            onValueChange = { typed -> code = typed.filter(Char::isDigit).take(6) },
            singleLine = true,
            textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center, letterSpacing = 6.sp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.width(220.dp).testTag("castCodeInput"),
        )
        ui.error?.let { Text(noticeText(it), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
        Text(stringResource(R.string.cast_code_once), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.cast_cancel)) }
            Button(onClick = { onSubmit(code) }, enabled = code.length == 6) { Text(stringResource(R.string.cast_send_code)) }
        }
    }
}

@Composable
private fun Listening(
    ui: CastUi.Listening,
    heardMs: () -> Long,
    onStop: () -> Unit,
    onSwitch: () -> Unit,
    onTune: (Int) -> Unit,
    pulseSource: PulseSource,
    jam: JamControls? = null,
) {
    // What is heard here can't be captured in a screenshot or screen recording.
    val activity = LocalContext.current as? Activity
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    LivePlayerScreen(
        from = ui.name,
        track = ui.track,
        playing = ui.playing,
        positionMs = heardMs,
        onStop = onStop,
        onSwitch = onSwitch,
        pulseSource = pulseSource,
        radios = ui.radios,
        channel = ui.tuning ?: ui.channel,
        liveListeners = ui.liveListeners,
        onTune = onTune,
        jam = jam,
    )
}
