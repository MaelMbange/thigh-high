package io.github.maelmbange.thighhigh.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Groups
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.maelmbange.thighhigh.R
import io.github.maelmbange.thighhigh.library.Playlist
import io.github.maelmbange.thighhigh.library.Track

/**
 * The first tab, as a bento grid: a big Favoris tile, "Tout" with a cover
 * mosaic, the two last tracks played as covers, then the playlists two per
 * row (the last played first) and a card to start a jam.
 */
@Composable
fun HomeScreen(
    favoritesCount: Int,
    libraryCount: Int?,
    recent: List<Track>,
    playlists: List<Playlist>,
    /** Ids of the tracks still on the phone, for the playlist covers. */
    inLibrary: Set<Long> = emptySet(),
    currentId: Long?,
    isPlaying: Boolean,
    onOpenFavorites: () -> Unit,
    onOpenAll: () -> Unit,
    onPlayRecent: (Track) -> Unit,
    onTrackLongClick: (Track) -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (Playlist) -> Unit,
    /** A few library tracks for the "Tout" mosaic. */
    allCoverIds: List<Long> = emptyList(),
    onStartJam: () -> Unit = {},
) {
    var naming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Playlist?>(null) }
    val primary = MaterialTheme.colorScheme.primary
    val background = MaterialTheme.colorScheme.background
    LazyColumn(
        Modifier.fillMaxSize().background(
            // A faint glow of the cover's color behind the top of the screen.
            Brush.verticalGradient(0f to barTint(), 0.35f to background),
        ),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = LocalBottomPad.current),
    ) {
        item(key = "bento") {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
                val gap = 10.dp
                val cell = (maxWidth - gap * 3) / 4
                Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        FavoritesTile(favoritesCount, Modifier.size(cell * 2 + gap), onOpenFavorites)
                        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                            AllTile(libraryCount, allCoverIds, Modifier.size(cell * 2 + gap, cell), onOpenAll)
                            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                                for (i in 0..1) {
                                    val track = recent.getOrNull(i)
                                    RecentTile(track, track?.id == currentId && isPlaying, cell, onPlayRecent, onTrackLongClick)
                                }
                            }
                        }
                    }
                    Row(Modifier.padding(top = 6.dp)) {
                        Spacer(Modifier.width(cell * 2 + gap * 2))
                        for (i in 0..1) {
                            Text(
                                recent.getOrNull(i)?.title.orEmpty(),
                                Modifier.width(cell + if (i == 0) gap else 0.dp).padding(end = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextColors.info,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        item(key = "playlistsTitle") {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp).height(40.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.tab_playlists),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = primary,
                )
                TextButton(onClick = { naming = true }) {
                    Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                    Text(stringResource(R.string.playlist_new_short), Modifier.padding(start = 6.dp))
                }
            }
        }
        if (playlists.isEmpty()) {
            item { Hint(stringResource(R.string.home_playlists_empty)) }
        }
        items(playlists.chunked(2), key = { row -> "playlists-" + row.joinToString { it.id } }) { row ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { playlist ->
                    PlaylistCard(
                        playlist,
                        coverIds = playlist.trackIds.filter { it in inLibrary },
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenPlaylist(playlist) },
                        onLongClick = { deleting = playlist },
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item(key = "jam") { JamCard(onStartJam) }
        item { Spacer(Modifier.height(16.dp)) }
    }
    if (naming) {
        NameDialog(
            title = stringResource(R.string.playlist_new),
            initial = "",
            confirm = stringResource(R.string.create),
            onConfirm = {
                naming = false
                onCreatePlaylist(it)
            },
            onDismiss = { naming = false },
        )
    }
    deleting?.let { playlist ->
        DeletePlaylistDialog(
            playlist,
            onConfirm = {
                deleting = null
                onDeletePlaylist(playlist)
            },
            onDismiss = { deleting = null },
        )
    }
}

/** The top bar's color: the background lightly tinted by the cover. */
/**
 * The height of what floats over the bottom of the tabs (mini player and
 * tab bar): lists scroll under it and keep this much room at their end.
 */
val LocalBottomPad = androidx.compose.runtime.compositionLocalOf { 0.dp }

@Composable
fun barTint(): Color = lerp(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.primary, 0.16f)

/** The big tile: the favorites, in a gradient of the cover's colors. */
@Composable
private fun FavoritesTile(count: Int, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(colors.primary, lerp(colors.secondary, Color.Black, 0.25f))))
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Icon(Icons.Default.Favorite, null, Modifier.size(28.dp), tint = contentOn(colors.primary))
        Column {
            Text(stringResource(R.string.favorites), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = contentOn(colors.primary))
            Text(
                pluralStringResource(R.plurals.track_count, count, count),
                style = MaterialTheme.typography.bodySmall,
                color = contentOn(colors.primary).copy(alpha = 0.85f),
            )
        }
    }
}

/** "Tout": every track, with a mosaic of four covers. */
@Composable
private fun AllTile(count: Int?, coverIds: List<Long>, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PlaylistCover(coverIds, 48.dp, corner = 10.dp)
        Column {
            Text(stringResource(R.string.home_all), style = MaterialTheme.typography.titleSmall, color = TextColors.title)
            Text(count?.let { pluralStringResource(R.plurals.track_count, it, it) }.orEmpty(), style = MaterialTheme.typography.bodySmall, color = TextColors.info)
        }
    }
}

/** A track played lately, as its cover: a tap plays it again. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentTile(track: Track?, playing: Boolean, size: androidx.compose.ui.unit.Dp, onPlay: (Track) -> Unit, onLongClick: (Track) -> Unit) {
    val modifier = Modifier.size(size)
    if (track == null) {
        Box(modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer))
        return
    }
    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = { onPlay(track) }, onLongClick = { onLongClick(track) }),
    ) {
        PlaylistCover(listOf(track.id), size, corner = 16.dp)
        if (playing) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                PlayingBars(true, Color.White)
            }
        }
    }
}

/** A playlist as a card: its cover mosaic, name and size. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistCard(playlist: Playlist, coverIds: List<Long>, modifier: Modifier, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        modifier
            .height(72.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 10.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PlaylistCover(coverIds, 52.dp, corner = 12.dp)
        Column(Modifier.weight(1f)) {
            Text(playlist.name, style = MaterialTheme.typography.titleSmall, color = TextColors.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                pluralStringResource(R.plurals.track_count, coverIds.size, coverIds.size),
                style = MaterialTheme.typography.bodySmall,
                color = TextColors.info,
                maxLines = 1,
            )
        }
    }
}

/** "Lancer un jam": a dashed card in the accent color. */
@Composable
private fun JamCard(onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 10.dp)
            .fillMaxWidth()
            .height(68.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(primary.copy(alpha = 0.08f))
            .drawBehind {
                drawRoundRect(
                    primary.copy(alpha = 0.45f),
                    cornerRadius = CornerRadius(16.dp.toPx()),
                    style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
                )
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Default.Groups, null, tint = primary)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.home_jam), style = MaterialTheme.typography.titleSmall, color = TextColors.title)
            Text(stringResource(R.string.home_jam_hint), style = MaterialTheme.typography.bodySmall, color = TextColors.info)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextColors.info)
    }
}

@Composable
private fun SectionTitle(text: String, action: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 16.dp).height(40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = TextColors.title,
        )
        action()
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = TextColors.info,
    )
}

/** The tile standing for the favorites at the top of their list. */
@Composable
fun FavoritesIcon(size: Int = 56) {
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.Favorite, null, tint = MaterialTheme.colorScheme.primary)
    }
}

/** The favorites' large tile at the top of their page: a white heart on the cover's color. */
@Composable
fun FavoritesHero(size: Int = 148) {
    val primary = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape((size * 0.19f).dp))
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(primary, lerp(primary, Color.Black, 0.45f)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.Favorite, null, Modifier.size((size * 0.43f).dp), tint = Color.White)
    }
}
