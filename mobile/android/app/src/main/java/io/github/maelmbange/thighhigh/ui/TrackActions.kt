package io.github.maelmbange.thighhigh.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.text.withStyle
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.maelmbange.thighhigh.R
import io.github.maelmbange.thighhigh.library.Playlist
import io.github.maelmbange.thighhigh.library.Track

/**
 * What a long press on a track offers: play it next, add it to the queue or
 * to a playlist (picked on a second page of the sheet), or take it out of the
 * playlist it was pressed in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackActionsSheet(
    track: Track,
    playlists: List<Playlist>,
    fromPlaylist: Playlist?,
    favorite: Boolean,
    onToggleFavorite: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: (Playlist) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRemoveFromPlaylist: () -> Unit,
    onDismiss: () -> Unit,
    onUseAsTheme: () -> Unit = {},
    /** The title of the track playing, for « Lire ensuite ». */
    nowPlaying: String? = null,
    /** « Envoyer vers… »: send this track to a paired device. */
    onSend: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var picking by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    fun done(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        onDismiss()
    }
    val primary = MaterialTheme.colorScheme.primary
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        modifier = Modifier.statusBarsPadding(),
        containerColor = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surfaceContainer, primary, 0.07f),
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            // The track at the top: cover, artist · genre · duration, and a quick heart.
            Row(Modifier.padding(start = 20.dp, end = 16.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                TrackThumb(track.id, size = 60.dp)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextColors.title,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val artistName = track.artist ?: stringResource(R.string.unknown_artist)
                    val artistColor = TextColors.artist
                    val genreColor = TextColors.genre
                    val infoColor = TextColors.info
                    Text(
                        androidx.compose.ui.text.buildAnnotatedString {
                            withStyle(androidx.compose.ui.text.SpanStyle(color = artistColor)) { append(artistName) }
                            track.genre?.let {
                                withStyle(androidx.compose.ui.text.SpanStyle(color = infoColor)) { append(" · ") }
                                withStyle(androidx.compose.ui.text.SpanStyle(color = genreColor)) { append(it) }
                            }
                            track.duration?.let {
                                withStyle(androidx.compose.ui.text.SpanStyle(color = infoColor)) { append(" · " + formatDuration(it)) }
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val favoriteDone = stringResource(if (favorite) R.string.favorite_removed else R.string.favorite_added)
                IconButton(
                    onClick = { onToggleFavorite(); done(favoriteDone) },
                    modifier = Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).background(primary.copy(alpha = 0.16f)),
                ) {
                    Icon(
                        if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        stringResource(if (favorite) R.string.favorite_remove else R.string.favorite_add),
                        tint = primary,
                    )
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = primary.copy(alpha = 0.18f))
            AnimatedContent(
                picking,
                transitionSpec = {
                    val dir = if (targetState) 1 else -1
                    (slideInHorizontally { it * dir / 3 } + fadeIn()) togetherWith
                        (slideOutHorizontally { -it * dir / 3 } + fadeOut())
                },
                label = "actions",
            ) { pick ->
                if (!pick) {
                    Column {
                        val playNext = stringResource(R.string.queued_next)
                        val queued = stringResource(R.string.queued_last)
                        val removed = stringResource(R.string.playlist_removed)
                        ActionRow(Icons.AutoMirrored.Filled.PlaylistPlay, stringResource(R.string.play_next), sub = nowPlaying?.let { stringResource(R.string.play_next_after, it) }) {
                            onPlayNext()
                            done(playNext)
                        }
                        ActionRow(Icons.AutoMirrored.Filled.QueueMusic, stringResource(R.string.add_to_queue)) {
                            onAddToQueue()
                            done(queued)
                        }
                        val favoriteDone = stringResource(if (favorite) R.string.favorite_removed else R.string.favorite_added)
                        ActionRow(
                            if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            stringResource(if (favorite) R.string.favorite_remove else R.string.favorite_add),
                        ) {
                            onToggleFavorite()
                            done(favoriteDone)
                        }
                        ActionRow(Icons.AutoMirrored.Filled.PlaylistAdd, stringResource(R.string.add_to_playlist), chevron = true) {
                            picking = true
                        }
                        if (onSend != null) {
                            ActionRow(Icons.AutoMirrored.Filled.Send, stringResource(R.string.share_send_to), sub = stringResource(R.string.share_send_to_hint)) {
                                onSend()
                                onDismiss()
                            }
                        }
                        val themed = stringResource(R.string.theme_set)
                        ActionRow(Icons.Default.Palette, stringResource(R.string.use_as_theme), sub = stringResource(R.string.use_as_theme_hint)) {
                            onUseAsTheme()
                            done(themed)
                        }
                        if (fromPlaylist != null) {
                            HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = primary.copy(alpha = 0.18f))
                            ActionRow(Icons.Default.RemoveCircleOutline, stringResource(R.string.remove_from_named, fromPlaylist.name), danger = true) {
                                onRemoveFromPlaylist()
                                done(removed)
                            }
                        }
                    }
                } else {
                    Column {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.add_to_playlist), fontWeight = FontWeight.SemiBold) },
                            leadingContent = {
                                IconButton(onClick = { picking = false }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                                }
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        )
                        LazyColumn(Modifier.heightIn(max = 360.dp)) {
                            item {
                                ActionRow(Icons.Default.Add, stringResource(R.string.playlist_new), accent = true) { naming = true }
                            }
                            items(playlists, key = { it.id }) { playlist ->
                                val already = track.id in playlist.trackIds
                                val added = stringResource(R.string.playlist_added, playlist.name)
                                ListItem(
                                    modifier = Modifier.clickable(enabled = !already) {
                                        onAddToPlaylist(playlist)
                                        done(added)
                                    },
                                    leadingContent = { PlaylistCover(playlist.trackIds, 48.dp, corner = 10.dp) },
                                    headlineContent = { Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = {
                                        Text(
                                            if (already) stringResource(R.string.playlist_contains)
                                            else pluralStringResource(R.plurals.track_count, playlist.trackIds.size, playlist.trackIds.size),
                                        )
                                    },
                                    colors = ListItemDefaults.colors(
                                        containerColor = Color.Transparent,
                                        headlineColor = if (already) TextColors.info else TextColors.title,
                                        supportingColor = TextColors.info,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (naming) {
        val created = stringResource(R.string.playlist_created)
        NameDialog(
            title = stringResource(R.string.playlist_new),
            initial = "",
            confirm = stringResource(R.string.create),
            onConfirm = {
                naming = false
                onCreatePlaylist(it)
                done(created)
            },
            onDismiss = { naming = false },
        )
    }
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    label: String,
    accent: Boolean = false,
    sub: String? = null,
    chevron: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val color = when {
        danger -> DeleteRed
        accent -> TextColors.playing
        else -> TextColors.title
    }
    ListItem(
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 4.dp),
        leadingContent = { Icon(icon, null, tint = if (danger || accent) color else TextColors.info) },
        headlineContent = { Text(label) },
        supportingContent = sub?.let { { Text(it) } },
        trailingContent = if (chevron) { { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextColors.info) } } else null,
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            headlineColor = color,
            supportingColor = TextColors.info,
        ),
    )
}

/** The square tile that stands for a playlist. */
@Composable
fun PlaylistIcon(size: Int = 48) {
    Box(
        Modifier
            .size(size.dp)
            .clip(appShape(10.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.AutoMirrored.Filled.QueueMusic, null, tint = MaterialTheme.colorScheme.primary)
    }
}

/** Asks for a playlist name: to create one, or to rename it. */
@Composable
fun NameDialog(title: String, initial: String, confirm: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text(stringResource(R.string.playlist_name)) },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
