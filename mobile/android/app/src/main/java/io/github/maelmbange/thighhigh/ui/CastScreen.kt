package io.github.maelmbange.thighhigh.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Stop
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.focusRequester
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
    /** The track playing here, shown as what would be broadcast. */
    now: Track? = null,
    nowCover: Bitmap? = null,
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
        // No edge under the bar: its tint carries on and fades out further down.
        val density = androidx.compose.ui.platform.LocalDensity.current
        val statusTop = androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val barBottom = with(density) { (statusTop + 64.dp).toPx() }
        val glow = androidx.compose.ui.graphics.Brush.verticalGradient(
            listOf(barTint(), MaterialTheme.colorScheme.background),
            startY = barBottom,
            endY = barBottom + with(density) { 320.dp.toPx() },
        )
        Column(Modifier.fillMaxSize().background(glow).navigationBarsPadding()) {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            stringResource(if (ui is CastUi.Browsing || ui is CastUi.AskingCode || ui is CastUi.Connecting) R.string.cast_listen else R.string.cast),
                            color = TextColors.title,
                        )
                        // While broadcasting: a live dot and the track heard.
                        if (ui is CastUi.Broadcasting) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(7.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                                Text(
                                    stringResource(R.string.cast_live) + (now?.let { " · ${it.title}" } ?: ""),
                                    Modifier.padding(start = 6.dp),
                                    color = TextColors.info,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                },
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
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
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
                    CastUi.Idle -> Choice(onBroadcast, onListen, onJam, now, nowCover)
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

/** A rounded card on the dark background, the block every Diffusion section sits in. */
@Composable
private fun CastCard(modifier: Modifier = Modifier, padding: androidx.compose.ui.unit.Dp = 16.dp, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(padding),
        content = content,
    )
}

/** A square tile holding an icon, tinted by the cover: filled for the main action. */
@Composable
private fun IconTile(icon: ImageVector, filled: Boolean = false, size: Int = 48) {
    val primary = MaterialTheme.colorScheme.primary
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape((size / 3.4f).dp)).background(if (filled) primary else primary.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size((size / 2).dp), tint = if (filled) MaterialTheme.colorScheme.onPrimary else primary) }
}

/** A small primary title above a section, with an optional hint on the right. */
@Composable
private fun SectionLabel(text: String, hint: String? = null, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        if (hint != null) Text(hint, color = TextColors.info, style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * The first page: what would be broadcast (the track playing), then three
 * cards (Diffuser as the main one, S'abonner, Jam) and the privacy line.
 */
@Composable
private fun Choice(onBroadcast: () -> Unit, onListen: () -> Unit, onJam: () -> Unit, now: Track?, nowCover: Bitmap?) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 12.dp)) {
        if (now != null) {
            SectionLabel(stringResource(R.string.cast_now_title), modifier = Modifier.padding(top = 0.dp))
            CastCard(padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TrackThumb(now.id, size = 76.dp)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(now.title, color = TextColors.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(now.artist.orEmpty(), color = TextColors.artist, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Check, null, Modifier.size(14.dp), tint = TextColors.info)
                            Text(stringResource(R.string.cast_now_sent), Modifier.padding(start = 4.dp), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    PlayingBars(animate = true, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        Text(
            stringResource(R.string.cast_intro),
            Modifier.padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 16.dp),
            color = TextColors.info,
            style = MaterialTheme.typography.bodyMedium,
        )
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OptionCard(Icons.Default.Podcasts, stringResource(R.string.cast_broadcast), stringResource(R.string.cast_broadcast_hint), primary = true, onClick = onBroadcast)
            OptionCard(Icons.Default.Headphones, stringResource(R.string.cast_listen), stringResource(R.string.cast_listen_hint), onClick = onListen)
            OptionCard(Icons.Default.Groups, stringResource(R.string.jam), stringResource(R.string.jam_hint), onClick = onJam)
        }
        Row(
            Modifier.padding(top = 16.dp, bottom = 24.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(Icons.Default.Lock, size = 32)
            Text(stringResource(R.string.cast_privacy), Modifier.padding(start = 12.dp), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun OptionCard(icon: ImageVector, title: String, hint: String, primary: Boolean = false, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = if (primary) androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surfaceContainer, accent, 0.14f) else MaterialTheme.colorScheme.surfaceContainer,
        border = if (primary) androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.35f)) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon, filled = primary, size = 52)
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = TextColors.title, fontWeight = FontWeight.SemiBold)
                Text(hint, style = MaterialTheme.typography.bodyMedium, color = TextColors.info)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextColors.info)
        }
    }
}

/**
 * Ouverte / Avec code, side by side. The tag sits on the choice not taken,
 * so a tap on it is the switch.
 */
@Composable
private fun OpenChoice(open: Boolean, onSetOpen: (Boolean) -> Unit) {
    val options = listOf(true to R.string.cast_open, false to R.string.cast_mode_code)
    val shape = RoundedCornerShape(24.dp)
    Row(Modifier.fillMaxWidth().height(48.dp).clip(shape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)) {
        options.forEachIndexed { i, (value, label) ->
            val selected = open == value
            Row(
                Modifier.weight(1f).fillMaxSize()
                    .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.24f) else Color.Transparent)
                    .then(if (i > 0) Modifier.border(0.5.dp, MaterialTheme.colorScheme.outlineVariant) else Modifier)
                    .clickable { onSetOpen(value) }
                    .then(if (!selected) Modifier.testTag("castOpen") else Modifier),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (selected) Icons.Default.Check else if (value) Icons.Default.Public else Icons.Default.Lock,
                    null,
                    Modifier.size(18.dp),
                    tint = if (selected) MaterialTheme.colorScheme.primary else TextColors.info,
                )
                Text(stringResource(label), Modifier.padding(start = 8.dp), color = TextColors.title, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    Text(
        stringResource(if (open) R.string.cast_open_no_code else R.string.cast_open_needs_code),
        Modifier.padding(top = 8.dp, start = 4.dp),
        color = TextColors.info,
        style = MaterialTheme.typography.bodySmall,
    )
}

/**
 * Diffuser, before and after the start. One card holds the visible name,
 * Ouverte / Avec code and, once running, the code to give. Then who
 * listens, the radios, and the start or stop button fixed at the bottom.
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
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 12.dp).animateContentSize()) {
            CastCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(if (jam) Icons.Default.Groups else Icons.Default.Podcasts, size = 44)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(
                            stringResource(if (running != null) R.string.cast_name_visible else R.string.cast_name_will_appear),
                            color = TextColors.info,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(name, color = TextColors.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (jam) {
                    Text(stringResource(R.string.jam_explain), Modifier.padding(top = 12.dp), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
                }
                if (running != null && !running.visible) {
                    Text(stringResource(R.string.cast_not_visible), Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(16.dp))
                OpenChoice(open, onSetOpen)
                if (running != null && !open) {
                    Row(
                        Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)).padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp)
                            .testTag("castCode"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.cast_code_label), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
                            Text(
                                running.code.chunked(3).joinToString(" "),
                                fontSize = 40.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 4.sp,
                                color = TextColors.title,
                            )
                        }
                        IconButton(
                            onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(running.code)) },
                            modifier = Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                        ) { Icon(Icons.Default.ContentCopy, stringResource(R.string.cast_copy_code), tint = MaterialTheme.colorScheme.primary) }
                    }
                }
            }
            if (!hasTrack && !jam) {
                Text(stringResource(R.string.cast_play_something), Modifier.padding(top = 12.dp, start = 4.dp), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
            }
            if (running != null) DeviceList(running.paired, running.listeners, onForgetPaired, onForgetAll)
            if (!jam) RadioList(radios, running?.listeners, onSetRadio)
            Spacer(Modifier.height(12.dp))
        }
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (running != null) {
                if (jam) {
                    Button(onClick = onBackToJam, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.jam_back)) }
                }
                OutlinedButton(
                    onClick = onStop,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, DeleteRed.copy(alpha = 0.6f)),
                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(containerColor = DeleteRed.copy(alpha = 0.08f), contentColor = DeleteRed),
                ) {
                    Icon(Icons.Default.Stop, null, Modifier.size(20.dp))
                    Text(stringResource(if (jam) R.string.jam_stop else R.string.cast_stop_broadcast), Modifier.padding(start = 8.dp))
                }
            } else {
                // No "Annuler" here: the back arrow leaves without broadcasting.
                Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(52.dp).testTag("castStart")) {
                    Icon(if (jam) Icons.Default.PlayArrow else Icons.Default.Podcasts, null, Modifier.size(20.dp))
                    Text(stringResource(if (jam) R.string.jam_start else R.string.cast_start_broadcast), Modifier.padding(start = 8.dp))
                }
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
    SectionLabel(stringResource(R.string.cast_radios_title), stringResource(R.string.cast_radios_side))
    CastCard(padding = 0.dp) {
        Text(
            stringResource(if (radios.isEmpty()) R.string.cast_radios_none else R.string.cast_radios_hint),
            Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
            color = TextColors.info,
            style = MaterialTheme.typography.bodySmall,
        )
        radios.forEach { radio ->
            val heard = listening?.count { it.radio == radio.name && radio.on } ?: 0
            Row(
                Modifier.fillMaxWidth().height(64.dp)
                    .clickable(enabled = radio.trackCount > 0) { onSetRadio(radio.playlistId, !radio.on) }
                    .padding(start = 14.dp, end = 14.dp).testTag("castRadioRow"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconTile(Icons.Default.Radio, filled = heard > 0, size = 44)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(radio.name, color = TextColors.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (heard > 0) stringResource(R.string.cast_radio_listeners, radio.trackCount, heard)
                        else stringResource(R.string.cast_radio_tracks, radio.trackCount),
                        color = TextColors.info,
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
        Spacer(Modifier.height(6.dp))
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
    SectionLabel(
        stringResource(R.string.cast_devices_title) + if (listening.isNotEmpty()) " · ${listening.size}" else "",
        if (paired.isNotEmpty()) null else null,
    )
    CastCard(padding = 0.dp) {
        if (paired.isEmpty() && guests.isEmpty()) {
            Text(
                stringResource(R.string.cast_devices_none),
                Modifier.padding(16.dp),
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
                radio = radio != null,
                onForget = { onForget(device.id) },
            )
        }
        guests.forEach { guest ->
            DeviceRow(
                guest.name,
                guest.radio?.let { stringResource(R.string.cast_device_listening_radio_open, it) }
                    ?: stringResource(R.string.cast_device_listening_open),
                listening = true,
                radio = guest.radio != null,
                onForget = null,
            )
        }
        if (paired.isNotEmpty()) {
            TextButton(onClick = onForgetAll, modifier = Modifier.padding(horizontal = 6.dp).testTag("castForgetAll")) {
                Text(stringResource(R.string.cast_forget_all))
            }
        }
    }
}

@Composable
private fun DeviceRow(name: String, status: String, listening: Boolean, radio: Boolean, onForget: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().height(60.dp).padding(start = 14.dp, end = 4.dp).testTag("castDeviceRow"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Initial(name.ifEmpty { "?" }, size = 40)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(name.ifEmpty { "?" }, color = TextColors.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (listening) {
                    if (radio) Icon(Icons.Default.Radio, null, Modifier.size(13.dp), tint = TextColors.genre)
                    else Box(Modifier.size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    status,
                    color = when {
                        !listening -> TextColors.info
                        radio -> TextColors.genre
                        else -> MaterialTheme.colorScheme.primary
                    },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onForget != null) {
            IconButton(onClick = onForget) {
                Icon(Icons.Default.Delete, stringResource(R.string.cast_forget_one, name), tint = TextColors.info)
            }
        } else {
            Icon(Icons.Default.Smartphone, null, Modifier.padding(end = 12.dp).size(20.dp), tint = TextColors.info)
        }
    }
}

/** Rings growing out of an icon, centered on it: the search is running. */
@Composable
private fun SearchingRings(icon: ImageVector, size: Int = 88) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "rings")
    val phase by t.animateFloat(
        0f, 1f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(2400, easing = androidx.compose.animation.core.LinearEasing)),
        label = "phase",
    )
    val primary = MaterialTheme.colorScheme.primary
    Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
            val center = this.center
            for (k in 0..1) {
                val p = (phase + k * 0.5f) % 1f
                drawCircle(primary.copy(alpha = 0.6f * (1f - p)), radius = this.size.minDimension / 2 * (0.4f + 0.6f * p), center = center, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            }
        }
        Box(Modifier.size((size * 0.5f).dp).clip(CircleShape).background(primary), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size((size * 0.25f).dp), tint = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

@Composable
private fun Browsing(ui: CastUi.Browsing, onConnect: (Found) -> Unit, onBack: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SearchingRings(Icons.Default.Wifi)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(stringResource(R.string.cast_searching_short), color = TextColors.title, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.cast_searching_hint), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (ui.found.isNotEmpty()) SectionLabel(stringResource(R.string.cast_found, ui.found.size), modifier = Modifier.padding(top = 0.dp))
        }
        items(ui.found, key = { it.key }) { device ->
            Surface(
                onClick = { onConnect(device) },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().testTag("castDevice"),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(if (device.jam) Icons.Default.Groups else Icons.Default.Podcasts, size = 44)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(device.name, color = TextColors.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(if (device.jam) R.string.jam else R.string.cast_kind_broadcast),
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(" · ", color = TextColors.info, style = MaterialTheme.typography.bodySmall)
                            if (device.compatible) {
                                Icon(if (device.open) Icons.Default.Public else Icons.Default.Lock, null, Modifier.size(13.dp), tint = TextColors.info)
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(
                                stringResource(
                                    when {
                                        !device.compatible -> R.string.cast_device_other_version
                                        device.open -> R.string.cast_open
                                        else -> R.string.cast_mode_code
                                    }
                                ),
                                color = TextColors.info,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextColors.info)
                }
            }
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
        SearchingRings(Icons.Default.Wifi, size = 120)
        Text(text, color = TextColors.info, textAlign = TextAlign.Center)
        OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.cast_cancel)) }
    }
}

/** Six boxes for the code; a hidden field behind them takes the digits. */
@Composable
private fun AskCode(ui: CastUi.AskingCode, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.Center) {
        CastCard(padding = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Default.Lock, size = 44)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(ui.name, color = TextColors.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.cast_enter_code, ui.name), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
                }
            }
            Box(Modifier.padding(top = 20.dp).fillMaxWidth()) {
                androidx.compose.foundation.text.BasicTextField(
                    value = code,
                    onValueChange = { typed -> code = typed.filter(Char::isDigit).take(6) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    textStyle = androidx.compose.ui.text.TextStyle(color = Color.Transparent),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.Transparent),
                    modifier = Modifier.matchParentSize().focusRequester(focus).testTag("castCodeInput"),
                )
                Row(Modifier.fillMaxWidth().clickable { focus.requestFocus() }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(6) { i ->
                        val active = i == code.length
                        Box(
                            Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .border(if (active) 2.dp else 1.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(code.getOrNull(i)?.toString() ?: "", color = TextColors.title, fontSize = 24.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            ui.error?.let { Text(noticeText(it), Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, null, Modifier.size(13.dp), tint = TextColors.info)
                Text(stringResource(R.string.cast_code_once), Modifier.padding(start = 6.dp), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f).height(48.dp)) { Text(stringResource(R.string.cast_cancel)) }
                Button(onClick = { onSubmit(code) }, enabled = code.length == 6, modifier = Modifier.weight(1f).height(48.dp)) { Text(stringResource(R.string.cast_send_code)) }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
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
