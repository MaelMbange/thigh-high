package io.github.maelmbange.thighhigh.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PhoneIphone
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.maelmbange.thighhigh.R
import io.github.maelmbange.thighhigh.library.Track
import io.github.maelmbange.thighhigh.share.Incoming
import io.github.maelmbange.thighhigh.share.NearbyDevice
import io.github.maelmbange.thighhigh.share.PairingUi
import io.github.maelmbange.thighhigh.share.ReceiveUi
import io.github.maelmbange.thighhigh.share.RelayPrompt
import io.github.maelmbange.thighhigh.share.SendRequest
import io.github.maelmbange.thighhigh.share.SendUi
import io.github.maelmbange.thighhigh.share.ShareDevice
import io.github.maelmbange.thighhigh.share.formatSize
import kotlinx.coroutines.delay

// Screens of "Partager" (docs/share.md), drawn as on the mockups of the
// Design canvas, section 13 "Partage" and "Partage – sélection multiple".

// ------------------------------------------------------------ Selection

/**
 * Selection mode of a track list: a long press on a track starts it with
 * that track checked; taps then add or remove tracks.
 */
@Stable
class TrackSelection {
    var ids by mutableStateOf<Set<Long>>(emptySet())
        private set
    var active by mutableStateOf(false)
        private set
    /** The list it was started in ("Tout" or a playlist), for "Tout sélectionner". */
    var pool by mutableStateOf<List<Track>>(emptyList())
    /** The playlist it was started in, for the bar's subtitle. */
    var playlistName by mutableStateOf<String?>(null)
        private set
    /** Which list started it: only that list draws the checks. */
    var owner by mutableStateOf<String?>(null)
        private set

    fun start(track: Track, pool: List<Track>, owner: String, playlistName: String? = null) {
        this.pool = pool
        this.owner = owner
        this.playlistName = playlistName
        ids = setOf(track.id)
        active = true
    }

    fun toggle(track: Track) {
        ids = if (track.id in ids) ids - track.id else ids + track.id
    }

    fun selectAll() {
        ids = if (pool.all { it.id in ids }) emptySet() else pool.mapTo(LinkedHashSet()) { it.id }
    }

    fun clear() {
        active = false
        ids = emptySet()
        owner = null
        playlistName = null
    }

    /** The checked tracks, in list order. */
    fun tracks(): List<Track> = pool.filter { it.id in ids }

    fun isOn(owner: String) = active && this.owner == owner
}

val LocalTrackSelection = staticCompositionLocalOf<TrackSelection?> { null }

/** The selection's top bar: ✕, "N sélectionnés" (and the playlist), "Tout sélectionner". */
@Composable
fun SelectionBar(selection: TrackSelection) {
    val tint = barTint()
    Row(
        Modifier.fillMaxWidth().background(tint).statusBarsPadding().height(64.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = selection::clear) { Icon(Icons.Default.Close, stringResource(R.string.share_quit_selection), tint = TextColors.title) }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            val n = selection.ids.size
            Text(pluralStringResource(R.plurals.share_selected, n, n), style = MaterialTheme.typography.titleLarge, color = TextColors.title)
            selection.playlistName?.let {
                Text(stringResource(R.string.share_in_playlist, it), style = MaterialTheme.typography.bodySmall, color = TextColors.info)
            }
        }
        IconButton(onClick = selection::selectAll) { Icon(Icons.Default.SelectAll, stringResource(R.string.share_select_all), tint = TextColors.title) }
    }
}

/** "Envoyer vers… (N)" floating at the bottom of a selection. */
@Composable
fun SelectionSendButton(count: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = count > 0,
        shape = appShape(28.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = if (count > 0) 1f else 0.5f),
        modifier = modifier.inkOutline(28.dp, 0.6f).testTag("shareSelectionSend"),
    ) {
        Row(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimary)
            Text(
                stringResource(R.string.share_send_selection, count),
                Modifier.padding(start = 10.dp),
                color = MaterialTheme.colorScheme.onPrimary,
                style = MaterialTheme.typography.titleSmall,
            )
        }
    }
}

/** The round check that takes the ⋮'s place in selection mode. */
@Composable
internal fun SelectCheck(selected: Boolean) {
    val primary = MaterialTheme.colorScheme.primary
    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        if (selected) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimary)
            }
        } else {
            Box(Modifier.size(26.dp).clip(CircleShape).border(2.dp, MaterialTheme.colorScheme.outline, CircleShape))
        }
    }
}

// --------------------------------------------------------- Building blocks

@Composable
private fun ShareCard(modifier: Modifier = Modifier, padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(appShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(padding),
        content = content,
    )
}

@Composable
private fun IconTile(icon: ImageVector, filled: Boolean = false, size: Int = 48) {
    val primary = MaterialTheme.colorScheme.primary
    Box(
        Modifier.size(size.dp).clip(appShape((size / 3.4f).dp)).background(if (filled) primary else primary.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size((size / 2).dp), tint = if (filled) MaterialTheme.colorScheme.onPrimary else primary) }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 20.dp, bottom = 8.dp),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelLarge,
    )
}

private fun osIcon(os: String) = when (os) {
    "pc" -> Icons.Default.Computer
    "ios" -> Icons.Default.PhoneIphone
    else -> Icons.Default.PhoneAndroid
}

private fun osName(os: String) = when (os) {
    "pc" -> "PC"
    "ios" -> "iPhone"
    else -> "Android"
}

/** A cover sent with an offer, or a plain tile. */
@Composable
private fun SentCover(bitmap: Bitmap?, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    Box(modifier.size(size).inkOutline(size / 5, 0.5f).clip(appShape(size / 5)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))) {
        if (bitmap != null) {
            val image = remember(bitmap) { bitmap.asImageBitmap() }
            Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

/** A bottom sheet tinted by the cover, like the track actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        modifier = Modifier.statusBarsPadding(),
        containerColor = lerp(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.primary, 0.07f),
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp), content = content)
    }
}

/** A dialog card, as on the mockups (ink outline in painterly). */
@Composable
private fun ShareDialog(onDismiss: () -> Unit, dismissable: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = dismissable, dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth()
                .inkOutline(28.dp, 0.6f)
                .clip(appShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
            content = content,
        )
    }
}

/** Seconds left until [deadline] (wall clock), ticking. */
@Composable
private fun secondsUntil(deadline: Long): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(deadline) {
        while (true) {
            now = System.currentTimeMillis()
            delay(250)
        }
    }
    return ((deadline - now + 999) / 1000).coerceIn(0, 60)
}

// ------------------------------------------------------- 1 · Envoyer vers…

@Composable
private fun SendHeader(request: SendRequest) {
    val primary = MaterialTheme.colorScheme.primary
    val tracks = request.tracks
    val size = formatSize(request.bytes)
    val (title, sub) = when {
        request.playlist != null -> stringResource(R.string.share_send_playlist) to
            "${request.playlist} · ${pluralStringResource(R.plurals.track_count, tracks.size, tracks.size)} · $size"
        tracks.size == 1 && !request.selection -> stringResource(R.string.share_send_to) to
            listOfNotNull(tracks[0].title, tracks[0].artist, size).joinToString(" · ")
        else -> {
            val names = tracks.take(3).joinToString(", ") { it.title }
            pluralStringResource(R.plurals.share_send_n, tracks.size, tracks.size) to
                (if (tracks.size > 3) stringResource(R.string.share_and_others, names, tracks.size - 3) else names) + " · $size"
        }
    }
    Row(Modifier.padding(start = 20.dp, end = 16.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        when {
            request.playlist != null -> PlaylistCover(tracks.map { it.id }, 56.dp, corner = 12.dp)
            tracks.size == 1 -> TrackThumb(tracks[0].id, size = 56.dp)
            else -> Box(Modifier.size(56.dp)) {
                TrackThumb(tracks.getOrNull(1)?.id, Modifier.offset(x = 10.dp), size = 44.dp)
                TrackThumb(tracks[0].id, Modifier.offset(y = 12.dp), size = 44.dp)
            }
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = TextColors.title)
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = TextColors.info, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = primary.copy(alpha = 0.18f))
}

@Composable
private fun DeviceChoice(name: String, os: String, auto: Boolean, pairing: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = appShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(osIcon(os), size = 44)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(name, color = TextColors.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(osName(os), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
                    if (auto) {
                        Spacer(Modifier.width(8.dp))
                        Row(
                            Modifier.clip(appShape(8.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.Check, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(stringResource(R.string.share_auto_badge), Modifier.padding(start = 3.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (pairing) {
                        Text(" · ", color = TextColors.info, style = MaterialTheme.typography.bodySmall)
                        Icon(Icons.Default.Lock, null, Modifier.size(12.dp), tint = TextColors.info)
                        Text(" " + stringResource(R.string.share_code_to_type), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextColors.info)
        }
    }
}

/**
 * Sending, from the device list to the result: "Envoyer vers…", the code
 * of a device in pairing mode, then the transfer.
 */
@Composable
fun SendSheet(
    ui: SendUi,
    nearby: List<NearbyDevice>,
    paired: List<ShareDevice>,
    onPick: (NearbyDevice) -> Unit,
    onSubmitCode: (String) -> Unit,
    onBackToPicker: () -> Unit,
    onDismiss: () -> Unit,
) {
    ShareSheet(onDismiss) {
        when (ui) {
            is SendUi.Picking -> Picker(ui, nearby, paired, onPick)
            is SendUi.Connecting -> Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Text(stringResource(R.string.share_connecting, ui.device.name), Modifier.padding(top = 16.dp), color = TextColors.info)
            }
            is SendUi.AskingCode -> CodeEntry(ui, onSubmitCode, onBackToPicker)
            is SendUi.Sending -> Sending(ui, onDismiss)
            is SendUi.Sent -> Sent(ui, onDismiss)
        }
    }
}

@Composable
private fun Picker(ui: SendUi.Picking, nearby: List<NearbyDevice>, paired: List<ShareDevice>, onPick: (NearbyDevice) -> Unit) {
    SendHeader(ui.request)
    val pairedById = paired.associateBy { it.shortId }
    val mine = nearby.filter { it.id in pairedById }
    val others = nearby.filter { it.id !in pairedById && it.pairing }
    Column(Modifier.padding(horizontal = 16.dp).heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
        ui.error?.let {
            Text(it, Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 14.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        if (mine.isNotEmpty()) {
            SectionLabel(stringResource(R.string.share_my_devices))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                mine.forEach { d -> DeviceChoice(d.name, d.os, auto = false, pairing = false) { onPick(d) } }
            }
        }
        if (others.isNotEmpty()) {
            SectionLabel(stringResource(R.string.share_pair_new))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                others.forEach { d -> DeviceChoice(d.name, d.os, auto = false, pairing = true) { onPick(d) } }
            }
        }
        if (mine.isEmpty() && others.isEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 20.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.share_searching), Modifier.padding(start = 12.dp), color = TextColors.info, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Row(
            Modifier.padding(top = 14.dp).fillMaxWidth().clip(appShape(16.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, appShape(16.dp)).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(Icons.Default.Lock, size = 32)
            Text(stringResource(R.string.share_not_listed), Modifier.padding(start = 12.dp), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Six boxes for the code shown on the other device; a hidden field takes the digits. */
@Composable
private fun CodeEntry(ui: SendUi.AskingCode, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var code by rememberSaveable(ui.error) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    Column(Modifier.padding(horizontal = 16.dp)) {
        ShareCard(padding = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Default.Lock, size = 44)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(ui.device.name, color = TextColors.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.share_code_type, ui.device.name), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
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
                    modifier = Modifier.matchParentSize().focusRequester(focus).testTag("shareCodeInput"),
                )
                Row(Modifier.fillMaxWidth().clickable { focus.requestFocus() }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(6) { i ->
                        val active = i == code.length
                        Box(
                            Modifier.weight(1f).height(56.dp).clip(appShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .border(if (active) 2.dp else 1.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, appShape(12.dp)),
                            contentAlignment = Alignment.Center,
                        ) { Text(code.getOrNull(i)?.toString() ?: "", color = TextColors.title, fontSize = 24.sp, fontWeight = FontWeight.Medium) }
                    }
                }
            }
            ui.error?.let { Text(it, Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, null, Modifier.size(13.dp), tint = TextColors.info)
                Text(stringResource(R.string.share_code_once), Modifier.padding(start = 6.dp), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f).height(48.dp)) { Text(stringResource(R.string.cast_cancel)) }
                Button(onClick = { onSubmit(code) }, enabled = code.length == 6, modifier = Modifier.weight(1f).height(48.dp)) { Text(stringResource(R.string.cast_send_code)) }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** A transfer under way, on either side: current title, n / N, bytes, Annuler. */
@Composable
private fun TransferCard(
    title: String,
    artist: String?,
    thumb: @Composable () -> Unit,
    done: Int,
    total: Int,
    bytesDone: Long,
    bytes: Long,
    modifier: Modifier = Modifier,
) {
    // A rough "environ N s" from the speed so far.
    val started = remember { System.currentTimeMillis() }
    val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1)
    val eta = if (bytesDone > 0 && bytes > bytesDone) ((bytes - bytesDone) * elapsed / bytesDone / 1000) else null
    ShareCard(modifier, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            thumb()
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(title, color = TextColors.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!artist.isNullOrBlank()) Text(artist, color = TextColors.artist, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            }
            Text("${(done + 1).coerceAtMost(total)} / $total", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
        }
        LinearProgressIndicator(
            progress = { if (bytes > 0) (bytesDone.toFloat() / bytes).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.padding(top = 14.dp).fillMaxWidth().height(8.dp).clip(CircleShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
            drawStopIndicator = {},
        )
        Row(Modifier.padding(top = 8.dp)) {
            Text(stringResource(R.string.share_progress_bytes, formatSize(bytesDone), formatSize(bytes)), Modifier.weight(1f), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
            if (eta != null && elapsed > 2000) Text(stringResource(R.string.share_about_seconds, eta.toInt().coerceAtLeast(1)), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Sending(ui: SendUi.Sending, onCancel: () -> Unit) {
    val progress = ui.progress
    Column(Modifier.padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.AutoMirrored.Filled.Send, filled = true, size = 44)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(stringResource(R.string.share_sending_to, ui.device), color = TextColors.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val status = if (progress == null) stringResource(R.string.share_waiting_consent, ui.device) else stringResource(R.string.share_accepted)
                Text(
                    listOfNotNull(ui.request.playlist?.let { stringResource(R.string.share_playlist_name, it) }, status).joinToString(" · "),
                    color = TextColors.info,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (progress == null) {
            LinearProgressIndicator(Modifier.padding(top = 18.dp).fillMaxWidth().height(6.dp).clip(CircleShape))
        } else {
            val track = ui.request.tracks.getOrNull(progress.index)
            TransferCard(
                title = progress.title.ifBlank { track?.title.orEmpty() },
                artist = track?.artist,
                thumb = { TrackThumb(track?.id, size = 52.dp) },
                done = progress.filesDone,
                total = progress.files,
                bytesDone = progress.bytesDone,
                bytes = progress.bytes,
                modifier = Modifier.padding(top = 18.dp),
            )
            val already = ui.request.tracks.size - progress.files
            if (already > 0) {
                Row(Modifier.padding(top = 12.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Check, null, Modifier.size(14.dp), tint = TextColors.info)
                    Text(pluralStringResource(R.plurals.share_already_there, already, already, ui.device), Modifier.padding(start = 6.dp), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        OutlinedButton(onClick = onCancel, modifier = Modifier.padding(top = 18.dp).fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.cast_cancel)) }
    }
}

@Composable
private fun Sent(ui: SendUi.Sent, onClose: () -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        IconTile(Icons.Default.CheckCircle, filled = true, size = 64)
        Text(stringResource(R.string.share_sent_title, ui.device), Modifier.padding(top = 14.dp), color = TextColors.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(stringResource(R.string.share_sent_report, ui.sent, ui.already), Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
        Row(Modifier.padding(top = 16.dp)) {
            ui.request.tracks.take(5).forEachIndexed { i, t -> TrackThumb(t.id, Modifier.offset(x = (-10 * i).dp), size = 44.dp) }
        }
        Button(onClick = onClose, modifier = Modifier.padding(top = 20.dp).fillMaxWidth().height(48.dp)) { Text(stringResource(R.string.share_close)) }
    }
}

// ------------------------------------------------ 3 · Demande de réception

/** "<Nom> veut t'envoyer N morceaux", with Refuser / Accepter and 60 s to answer. */
@Composable
fun RequestDialog(offer: Incoming, onAnswer: (accept: Boolean, always: Boolean) -> Unit) {
    var always by remember(offer.id) { mutableStateOf(false) }
    val seconds = secondsUntil(offer.deadline)
    ShareDialog(onDismiss = { onAnswer(false, false) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(osIcon(offer.from.os), size = 44)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(offer.from.name, color = TextColors.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.share_paired_device, osName(offer.from.os)), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(
            pluralStringResource(R.plurals.share_request, offer.toReceive, offer.from.name, offer.toReceive, formatSize(offer.bytes)),
            Modifier.padding(top = 16.dp),
            style = MaterialTheme.typography.titleLarge,
            color = TextColors.title,
        )
        offer.playlist?.let {
            Row(
                Modifier.padding(top = 12.dp).clip(appShape(10.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Filled.QueueMusic, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.share_playlist_name, it), Modifier.padding(start = 6.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
        }
        if (offer.already > 0) {
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Check, null, Modifier.size(14.dp), tint = TextColors.info)
                Text(pluralStringResource(R.plurals.share_already_here, offer.already, offer.already), Modifier.padding(start = 6.dp), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (offer.covers.isNotEmpty()) {
            Row(Modifier.padding(top = 16.dp)) {
                offer.covers.forEachIndexed { i, c -> SentCover(c, Modifier.offset(x = (-10 * i).dp)) }
            }
        }
        val shown = offer.tracks.filterNot { it.have }.ifEmpty { offer.tracks }
        Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val artistColor = TextColors.artist
            shown.take(3).forEach { t ->
                Text(
                    buildAnnotatedString {
                        append(t.title)
                        if (t.artist.isNotBlank()) withStyle(SpanStyle(color = artistColor)) { append(" · " + t.artist) }
                    },
                    color = TextColors.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (shown.size > 3) Text(stringResource(R.string.share_more, shown.size - 3), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
        }
        Countdown(seconds)
        Row(Modifier.padding(top = 8.dp).offset(x = (-12).dp).clickable { always = !always }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = always, onCheckedChange = { always = it })
            Text(stringResource(R.string.share_always_accept), color = TextColors.title, style = MaterialTheme.typography.bodyMedium)
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { onAnswer(false, false) }, modifier = Modifier.weight(1f).height(48.dp)) { Text(stringResource(R.string.share_decline)) }
            Button(onClick = { onAnswer(true, always) }, modifier = Modifier.weight(1f).height(48.dp).testTag("shareAccept")) { Text(stringResource(R.string.share_accept)) }
        }
    }
}

@Composable
private fun Countdown(seconds: Long) {
    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        LinearProgressIndicator(
            progress = { seconds / 60f },
            modifier = Modifier.weight(1f).height(6.dp).clip(CircleShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
            drawStopIndicator = {},
        )
        Text(stringResource(R.string.share_seconds, seconds), Modifier.padding(start = 10.dp), color = TextColors.info, style = MaterialTheme.typography.labelMedium)
    }
}

/** An iPhone asks this phone to download a link and send it back (relais). */
@Composable
fun RelayDialog(ask: RelayPrompt, onAnswer: (accept: Boolean, always: Boolean) -> Unit) {
    var always by remember(ask.id) { mutableStateOf(false) }
    val seconds = secondsUntil(ask.deadline)
    ShareDialog(onDismiss = { onAnswer(false, false) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(osIcon(ask.from.os), size = 44)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(ask.from.name, color = TextColors.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.share_paired_device, osName(ask.from.os)), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(stringResource(R.string.share_relay_title), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleLarge, color = TextColors.title)
        Text(stringResource(R.string.share_relay_request, ask.from.name), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = TextColors.info)
        Row(
            Modifier.padding(top = 8.dp).fillMaxWidth().clip(appShape(12.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Link, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Text(ask.url, Modifier.padding(start = 8.dp), color = TextColors.title, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Download, null, Modifier.size(14.dp), tint = TextColors.info)
            Text(stringResource(R.string.share_relay_back), Modifier.padding(start = 6.dp), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
        }
        Countdown(seconds)
        Row(Modifier.padding(top = 8.dp).offset(x = (-12).dp).clickable { always = !always }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = always, onCheckedChange = { always = it })
            Text(stringResource(R.string.share_always_accept), color = TextColors.title, style = MaterialTheme.typography.bodyMedium)
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { onAnswer(false, false) }, modifier = Modifier.weight(1f).height(48.dp)) { Text(stringResource(R.string.share_decline)) }
            Button(onClick = { onAnswer(true, always) }, modifier = Modifier.weight(1f).height(48.dp)) { Text(stringResource(R.string.share_accept)) }
        }
    }
}

// ---------------------------------------------------- 4 · Réception

/** The receiving side: the transfer, then "Reçu de …" with Fermer / Voir la playlist. */
@Composable
fun ReceiveSheet(ui: ReceiveUi, onCancel: () -> Unit, onClose: () -> Unit, onSeePlaylist: (String) -> Unit) {
    ShareSheet(onDismiss = { if (ui is ReceiveUi.Received) onClose() }) {
        when (ui) {
            is ReceiveUi.Receiving -> Column(Modifier.padding(horizontal = 20.dp)) {
                val offer = ui.offer
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(Icons.Default.Download, filled = true, size = 44)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(stringResource(R.string.share_receiving_from, offer.from.name), color = TextColors.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        offer.playlist?.let { Text(stringResource(R.string.share_playlist_name, it), color = TextColors.info, style = MaterialTheme.typography.bodySmall) }
                    }
                }
                val p = ui.progress
                if (p == null) {
                    LinearProgressIndicator(Modifier.padding(top = 18.dp).fillMaxWidth().height(6.dp).clip(CircleShape))
                } else {
                    val track = offer.tracks.getOrNull(p.index)
                    TransferCard(
                        title = p.title.ifBlank { track?.title.orEmpty() },
                        artist = track?.artist,
                        thumb = { SentCover(offer.covers.getOrNull(p.index), size = 52.dp) },
                        done = p.filesDone,
                        total = p.files,
                        bytesDone = p.bytesDone,
                        bytes = p.bytes,
                        modifier = Modifier.padding(top = 18.dp),
                    )
                }
                if (offer.already > 0) {
                    Row(Modifier.padding(top = 12.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Check, null, Modifier.size(14.dp), tint = TextColors.info)
                        Text(pluralStringResource(R.plurals.share_already_here, offer.already, offer.already), Modifier.padding(start = 6.dp), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
                    }
                }
                OutlinedButton(onClick = onCancel, modifier = Modifier.padding(top = 18.dp).fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.cast_cancel)) }
            }
            is ReceiveUi.Received -> Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                IconTile(if (ui.cancelled) Icons.Default.Close else Icons.Default.CheckCircle, filled = true, size = 64)
                Text(stringResource(R.string.share_received_from, ui.from), Modifier.padding(top = 14.dp), color = TextColors.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text(stringResource(R.string.share_received_report, ui.received, ui.already), Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                if (ui.trackIds.isNotEmpty()) {
                    Row(Modifier.padding(top = 16.dp)) {
                        ui.trackIds.take(5).forEachIndexed { i, id -> TrackThumb(id, Modifier.offset(x = (-10 * i).dp), size = 44.dp) }
                    }
                }
                Text(
                    when {
                        ui.cancelled -> stringResource(R.string.share_receive_cancelled)
                        ui.playlist != null -> stringResource(R.string.share_added_playlist, ui.playlist)
                        else -> stringResource(R.string.share_added_library)
                    },
                    Modifier.padding(top = 12.dp), color = TextColors.info, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                )
                Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val playlistId = ui.playlistId
                    if (playlistId != null) {
                        OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f).height(48.dp)) { Text(stringResource(R.string.share_close)) }
                        Button(onClick = { onSeePlaylist(playlistId) }, modifier = Modifier.weight(1f).height(48.dp)) { Text(stringResource(R.string.share_see_playlist)) }
                    } else {
                        Button(onClick = onClose, modifier = Modifier.weight(1f).height(48.dp)) { Text(stringResource(R.string.share_close)) }
                    }
                }
            }
        }
    }
}

// ------------------------------------------- 2 · Code (récepteur)

/** Pairing mode on this phone: the big code and the time left. */
@Composable
fun PairingDialog(pairing: PairingUi, deviceName: String, onCancel: () -> Unit) {
    ShareDialog(onDismiss = onCancel) {
        IconTile(Icons.Default.Link, size = 44)
        Text(stringResource(R.string.share_pair_title), Modifier.padding(top = 14.dp), style = MaterialTheme.typography.headlineSmall, color = TextColors.title)
        Text(stringResource(R.string.share_pair_explain, deviceName), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = TextColors.info)
        Row(
            Modifier.padding(top = 16.dp).fillMaxWidth().clip(appShape(16.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)).padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.share_code_title), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
                Text(pairing.code.chunked(3).joinToString(" "), fontSize = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp, color = TextColors.title, maxLines = 1)
            }
            Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { pairing.secondsLeft / 120f },
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                    strokeWidth = 4.dp,
                    strokeCap = StrokeCap.Round,
                )
                Text("%d:%02d".format(pairing.secondsLeft / 60, pairing.secondsLeft % 60), color = TextColors.title, style = MaterialTheme.typography.labelMedium)
            }
        }
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Info, null, Modifier.size(14.dp), tint = TextColors.info)
            Text(stringResource(R.string.share_pair_closes), Modifier.padding(start = 6.dp), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
        }
        OutlinedButton(onClick = onCancel, modifier = Modifier.padding(top = 18.dp).fillMaxWidth().height(48.dp)) { Text(stringResource(R.string.cast_cancel)) }
    }
}

// --------------------------------------------- 5 · Appareils (Paramètres)

@Composable
private fun Group(title: String) {
    Text(title, Modifier.padding(start = 4.dp, end = 4.dp, top = 20.dp, bottom = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun SettingsCard(padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().inkOutline(16.dp, 0.55f).clip(appShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(padding),
        content = content,
    )
}

@Composable
private fun PairedRow(device: ShareDevice, last: Boolean, onAuto: (Boolean) -> Unit, onForget: () -> Unit) {
    Column(Modifier.padding(horizontal = 4.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(osIcon(device.os), size = 40)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(device.name, color = TextColors.title, style = MaterialTheme.typography.bodyLarge)
                Text(osName(device.os), color = TextColors.info, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = onForget) { Icon(Icons.Default.Delete, stringResource(R.string.share_forget, device.name), tint = TextColors.info) }
        }
        Row(
            Modifier.fillMaxWidth().clickable { onAuto(!device.autoAccept) }.padding(start = 52.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.share_auto_accept), Modifier.weight(1f), color = TextColors.title, style = MaterialTheme.typography.bodyMedium)
            Switch(checked = device.autoAccept, onCheckedChange = onAuto, colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary))
        }
        if (!last) HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** Paramètres › Appareils: receiving on or off, pairing mode, the paired devices. */
@Composable
fun DevicesPage(
    receiving: Boolean,
    devices: List<ShareDevice>,
    onReceiving: (Boolean) -> Unit,
    onPair: () -> Unit,
    onAutoAccept: (ShareDevice, Boolean) -> Unit,
    onForget: (ShareDevice) -> Unit,
    onBack: () -> Unit,
) {
    val background = MaterialTheme.colorScheme.background
    Column(Modifier.fillMaxSize().background(background)) {
        Row(
            Modifier.fillMaxWidth().background(background).statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = TextColors.title) }
            Text(stringResource(R.string.share_devices), style = MaterialTheme.typography.titleLarge, color = TextColors.title)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            Group(stringResource(R.string.share_receive_group))
            SettingsCard {
                Text(stringResource(R.string.share_receive_title), style = MaterialTheme.typography.titleSmall, color = TextColors.title)
                Text(stringResource(R.string.share_receive_hint), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = TextColors.info)
                val names = listOf(
                    stringResource(R.string.share_receive_off) to Icons.Default.Block,
                    stringResource(R.string.share_receive_mine) to Icons.Default.Devices,
                )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    names.forEachIndexed { i, (name, icon) ->
                        SegmentedButton(
                            selected = (i == 1) == receiving,
                            onClick = { onReceiving(i == 1) },
                            shape = SegmentedButtonDefaults.itemShape(i, names.size),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                activeContentColor = MaterialTheme.colorScheme.primary,
                                inactiveContainerColor = Color.Transparent,
                            ),
                            icon = { Icon(icon, null, Modifier.size(18.dp)) },
                            label = { Text(name, maxLines = 1, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
                Text(stringResource(R.string.share_receive_when), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = TextColors.info)
                Button(onClick = onPair, enabled = receiving, modifier = Modifier.padding(top = 16.dp).fillMaxWidth().height(48.dp).testTag("sharePair")) {
                    Icon(Icons.Default.Add, null, Modifier.size(20.dp))
                    Text(stringResource(R.string.share_pair_title), Modifier.padding(start = 8.dp))
                }
            }
            Group(stringResource(R.string.share_paired_count, devices.size))
            SettingsCard(padding = 12.dp) {
                if (devices.isEmpty()) {
                    Text(stringResource(R.string.share_no_paired), Modifier.padding(8.dp), style = MaterialTheme.typography.bodyMedium, color = TextColors.info)
                }
                devices.forEachIndexed { i, d ->
                    PairedRow(d, last = i == devices.lastIndex, onAuto = { onAutoAccept(d, it) }, onForget = { onForget(d) })
                }
            }
        }
    }
}
