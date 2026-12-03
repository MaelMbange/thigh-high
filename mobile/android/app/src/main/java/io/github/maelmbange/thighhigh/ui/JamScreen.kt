package io.github.maelmbange.thighhigh.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.maelmbange.thighhigh.R
import io.github.maelmbange.thighhigh.cast.CastTrack
import io.github.maelmbange.thighhigh.cast.PoolTrack
import kotlinx.coroutines.delay

/**
 * A jam, for the host and for guests: the queue comes first. The track
 * playing is a compact card at the top (pause and skip for the host), who
 * is there shows as initials, and each queued track says who added it.
 * The host takes off any track; a guest only their own.
 */
@Composable
internal fun JamScreen(
    host: String,
    track: CastTrack?,
    playing: Boolean,
    positionMs: () -> Long,
    jam: JamControls,
    onStop: () -> Unit,
) {
    val palette = LocalThemeLock.current ?: track?.palette ?: CoverPalette.Default
    var picking by rememberSaveable { mutableStateOf(false) }
    val now = jam.pool.entries.firstOrNull { it.id == jam.pool.now }
    val queue = jam.pool.entries.filter { it.id != jam.pool.now }
    // No way back but "Arrêter" / "Quitter": the screen stays while the jam runs.
    BackHandler {}
    CoverBackdrop(track?.cover, palette.primary, Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)) {
            // Header: the jam's name, then the code (host) or "Invité", and who is there.
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.jam_from, host),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = TextColors.title,
                        modifier = Modifier.testTag("castLiveFrom"),
                    )
                    Text(
                        stringResource(if (playing || track == null) R.string.jam_live else R.string.jam_paused),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextColors.info,
                    )
                }
                if (jam.host) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.primary.copy(alpha = 0.18f))
                            .clickable { jam.onSettings?.invoke() }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("jamSettings"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(if (jam.code == null) Icons.Default.LockOpen else Icons.Default.Lock, null, Modifier.size(16.dp), tint = palette.primary)
                        Text(
                            jam.code?.let { stringResource(R.string.jam_code_pill, it.chunked(3).joinToString(" ")) }
                                ?: stringResource(R.string.jam_open_pill),
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.primary,
                        )
                    }
                } else {
                    Text(
                        stringResource(R.string.jam_guest),
                        Modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextColors.info,
                    )
                }
            }
            People(host, jam)

            NowCard(track, now, playing, positionMs, jam, palette)

            Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
                Text(stringResource(R.string.jam_pool_title), style = MaterialTheme.typography.titleMedium, color = TextColors.title)
                if (queue.isNotEmpty()) {
                    val minutes = (queue.sumOf { it.durationMs } / 60_000).toInt()
                    Text(
                        " · " + pluralStringResource(R.plurals.jam_queue_count, queue.size, queue.size) +
                            " · " + stringResource(R.string.jam_queue_minutes, minutes),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextColors.info,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                }
            }
            if (queue.isEmpty()) {
                Text(stringResource(R.string.jam_pool_empty), Modifier.padding(vertical = 24.dp), color = TextColors.info)
            }
            LazyColumn(Modifier.weight(1f).testTag("jamPool")) {
                items(queue, key = { it.id }) { entry ->
                    val mine = entry.addedBy == jam.me
                    QueueRow(entry, mine, removable = jam.host || mine) { jam.onRemove(entry.id) }
                }
            }

            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onStop) {
                    Text(stringResource(if (jam.host) R.string.jam_stop else R.string.jam_leave), color = DeleteRed)
                }
                Spacer(Modifier.weight(1f))
                Button(onClick = { picking = true }, modifier = Modifier.height(48.dp).testTag("jamAdd")) {
                    Icon(Icons.Default.Add, null)
                    Text(stringResource(R.string.jam_add_tracks), Modifier.padding(start = 6.dp))
                }
            }
        }
    }
    if (picking) {
        TrackPickerSheet(
            library = jam.library,
            already = emptySet(),
            onAdd = { ids ->
                picking = false
                val byId = jam.library.associateBy { it.id }
                jam.onAdd(ids.mapNotNull(byId::get))
            },
            onDismiss = { picking = false },
        )
    }
}

/** Initials of who is there, then their names in a line. */
@Composable
private fun People(host: String, jam: JamControls) {
    val others = jam.people.filter { it != host }.distinct()
    val shown = listOf(host) + others
    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
            shown.take(3).forEach { name -> Initial(name, size = 28) }
            if (shown.size > 3) {
                Box(
                    Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.background).padding(2.dp)
                        .clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) { Text("+${shown.size - 3}", style = MaterialTheme.typography.labelSmall, color = TextColors.title) }
            }
        }
        val names = shown.map { name ->
            when (name) {
                host -> stringResource(R.string.jam_host_name, if (jam.host) stringResource(R.string.jam_you_cap) else name)
                jam.me -> stringResource(R.string.jam_you)
                else -> name
            }
        }
        Text(
            if (names.size <= 3) names.joinToString(", ")
            else names.take(3).joinToString(", ") + " " + stringResource(R.string.jam_and_others, names.size - 3),
            Modifier.padding(start = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = TextColors.info,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val INITIAL_COLORS = listOf(
    Color(0xFFE8A54B), Color(0xFF8EC5E8), Color(0xFFF7B2CF), Color(0xFF9BD4A4), Color(0xFFC9A6F7), Color(0xFFF4D35E),
)

@Composable
internal fun Initial(name: String, modifier: Modifier = Modifier, size: Int = 20) {
    val color = INITIAL_COLORS[Math.floorMod(name.fold(17) { h, c -> h * 131 + c.code } ushr 3, INITIAL_COLORS.size)]
    Box(
        modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.background).padding(2.dp).clip(CircleShape).background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().take(1).uppercase().ifEmpty { "?" },
            style = if (size >= 26) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF1A1A1A),
        )
    }
}

/** The track playing: cover, title, who added it, a progress line, and the host's pause / skip. */
@Composable
private fun NowCard(
    track: CastTrack?,
    entry: PoolTrack?,
    playing: Boolean,
    positionMs: () -> Long,
    jam: JamControls,
    palette: CoverPalette,
) {
    Column(
        Modifier
            .padding(top = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f))
            .padding(12.dp),
    ) {
        Text(
            stringResource(R.string.jam_now),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = palette.primary,
        )
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                val bitmap = track?.cover
                if (bitmap != null) {
                    Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Icon(Icons.Default.MusicNote, null, tint = palette.primary)
                }
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    track?.title ?: entry?.title ?: stringResource(R.string.cast_waiting),
                    style = MaterialTheme.typography.titleMedium,
                    color = TextColors.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val artist = track?.artist ?: entry?.artist
                if (!artist.isNullOrEmpty()) {
                    Text(artist, style = MaterialTheme.typography.bodySmall, color = TextColors.artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (entry != null) {
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Initial(entry.addedBy, size = 18)
                        Text(
                            " " + stringResource(R.string.jam_added_by_long, if (entry.addedBy == jam.me) stringResource(R.string.jam_you) else entry.addedBy),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextColors.info,
                        )
                    }
                }
            }
            if (jam.host) {
                IconButton(onClick = jam.onTogglePause) {
                    if (jam.paused) Icon(Icons.Default.PlayArrow, stringResource(R.string.play))
                    else Icon(Icons.Default.Pause, stringResource(R.string.pause))
                }
                IconButton(onClick = jam.onSkip, enabled = jam.pool.now != 0) {
                    Icon(Icons.Default.SkipNext, stringResource(R.string.next))
                }
            }
        }
        val duration = track?.durationMs ?: 0L
        if (duration > 0) {
            var position by remember { mutableFloatStateOf(0f) }
            LaunchedEffect(track, playing) {
                while (true) {
                    position = positionMs().toFloat()
                    delay(500)
                }
            }
            LinearProgressIndicator(
                progress = { (position / duration).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = palette.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                drawStopIndicator = {},
            )
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(formatTime(position.toLong()), style = MaterialTheme.typography.labelSmall, color = TextColors.info)
                Spacer(Modifier.weight(1f))
                Text(formatTime(duration), style = MaterialTheme.typography.labelSmall, color = TextColors.info)
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/** A queued track; the ones this phone may take off swipe left, or tap their cross. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueRow(entry: PoolTrack, mine: Boolean, removable: Boolean, onRemove: () -> Unit) {
    val content: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                if (entry.ready) Icon(Icons.Default.MusicNote, null, Modifier.size(20.dp), tint = TextColors.info)
                else CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(entry.title, style = MaterialTheme.typography.bodyLarge, color = TextColors.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (entry.artist.isNotEmpty()) {
                        Text(entry.artist + " · ", style = MaterialTheme.typography.bodySmall, color = TextColors.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    }
                    Initial(entry.addedBy, size = 16)
                    Text(
                        " " + (if (mine) stringResource(R.string.jam_you) else stringResource(R.string.jam_added_by, entry.addedBy)) +
                            if (entry.ready) "" else " · " + stringResource(R.string.jam_uploading),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (mine) MaterialTheme.colorScheme.primary else TextColors.info,
                        maxLines = 1,
                    )
                }
            }
            if (removable) {
                IconButton(onClick = onRemove) { Icon(Icons.Default.Close, stringResource(R.string.jam_remove), tint = TextColors.info) }
            } else {
                Spacer(Modifier.width(12.dp))
            }
        }
    }
    if (!removable) {
        content()
        return
    }
    val state = rememberSwipeToDismissBoxState(confirmValueChange = { value ->
        if (value == SwipeToDismissBoxValue.EndToStart) onRemove()
        value == SwipeToDismissBoxValue.EndToStart
    })
    SwipeToDismissBox(
        state,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            // Only drawn while the row moves, so the backdrop shows through otherwise.
            if (state.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(DeleteRed.copy(alpha = 0.85f)).padding(end = 20.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) { Icon(Icons.Default.Delete, null, tint = Color.White) }
            }
        },
    ) { content() }
}
