package io.github.maelmbange.thighhigh.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.automirrored.filled.Label
import io.github.maelmbange.thighhigh.library.FilterField
import io.github.maelmbange.thighhigh.library.filterValues
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.core.graphics.scale
import androidx.compose.ui.draw.clip

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.math.PI
import kotlin.math.sin
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import kotlinx.coroutines.delay
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.IconButton
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.material3.InputChipDefaults
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.maelmbange.thighhigh.R
import io.github.maelmbange.thighhigh.genre.GenreScan
import io.github.maelmbange.thighhigh.library.Filter
import io.github.maelmbange.thighhigh.library.Track
import kotlin.time.Duration

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    tracks: List<Track>?,
    currentId: Long?,
    isPlaying: Boolean,
    filter: Filter?,
    genreScan: GenreScan?,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onTrackClick: (Track) -> Unit,
    onTrackLongClick: (Track) -> Unit,
    onDelete: (Track) -> Unit,
    onClearFilter: () -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    onShufflePlay: () -> Unit,
    /** The whole library, for the quick filter chips. */
    library: List<Track>? = tracks,
    onPickFilter: (Filter) -> Unit = {},
) {
    // Kept so the chip can fold away still showing the filter it removed.
    var lastFilter by remember { mutableStateOf(filter) }
    if (filter != null) lastFilter = filter
    Column(Modifier.fillMaxSize()) {
        SearchBar(query, onQueryChange)
        // No filter: "Tous" and shortcuts to the biggest genres and artists.
        // A filter on: its chip alone, × removes it.
        AnimatedContent(filter, label = "chips", transitionSpec = { fadeIn() togetherWith fadeOut() }) { shown ->
            if (shown == null) QuickFilters(library.orEmpty(), onPickFilter)
            else ActiveFilter(shown, onClearFilter)
        }
        // Fades away once the result has been shown for a while; × hides it sooner.
        var lastScan by remember { mutableStateOf(genreScan) }
        if (genreScan != null) lastScan = genreScan
        var hiddenScan by remember { mutableStateOf<Int?>(null) }
        val scanId = genreScan?.total
        AnimatedVisibility(
            visible = genreScan != null && hiddenScan != scanId,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            lastScan?.let { GenreScanBanner(it, onHide = { hiddenScan = scanId }) }
        }
        ListHeader(count = tracks?.size, onShufflePlay = onShufflePlay)
        // Pull the list down to rescan the music folder.
        // Pull the list down to rescan the music folder: a faded banner slides
        // in above the list instead of the usual spinning icon.
        val state = rememberPullToRefreshState()
        val bannerHeight = 36.dp
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
            state = state,
            indicator = { RefreshBanner(state.distanceFraction, refreshing, bannerHeight) },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = bannerHeight.toPx() * state.distanceFraction.coerceIn(0f, 1f) }
            ) {
                LibraryList(tracks, query, currentId, isPlaying, onTrackClick, onTrackLongClick, onDelete)
            }
        }
    }
}

/** The search field above the list: title, artist, album or genre, accents ignored. */
@Composable
private fun SearchBar(query: String, onQueryChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Default.Close, stringResource(R.string.search_clear))
                }
            }
        },
        singleLine = true,
        shape = appShape(28.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
            cursorColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

/** How many tracks are shown, and the button that plays them in a random order. */
@Composable
private fun ListHeader(count: Int?, onShufflePlay: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            count?.let { pluralStringResource(R.plurals.track_count, it, it) }.orEmpty(),
            Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        androidx.compose.material3.FilledTonalButton(
            onClick = onShufflePlay,
            enabled = (count ?: 0) > 0,
            modifier = Modifier.height(40.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
        ) {
            Icon(Icons.Default.Shuffle, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.shuffle_play), Modifier.padding(start = 8.dp))
        }
    }
}

/** A chip of the quick filter row: [dot] in the color of its kind. */
@Composable
private fun QuickChip(label: String, selected: Boolean, dot: Color?, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val shape = appShape(10.dp)
    Row(
        Modifier.height(32.dp).clip(shape)
            .then(if (selected) Modifier.background(primary.copy(alpha = 0.24f)) else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape))
            .clickable(onClick = onClick)
            .padding(start = if (selected) 8.dp else 12.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            selected -> Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = primary)
            dot != null -> Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        }
        Text(label, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge, color = TextColors.title, maxLines = 1)
    }
}

/** "Tous", then the three biggest genres and the three biggest artists. */
@Composable
private fun QuickFilters(library: List<Track>, onPick: (Filter) -> Unit) {
    val shortcuts = remember(library) {
        fun top(field: FilterField) = filterValues(library, field)
            .filter { it.first != FilterField.UNKNOWN }
            .sortedByDescending { it.second }
            .take(3)
            .map { Filter(field, it.first) }
        top(FilterField.Genre) + top(FilterField.Artist)
    }
    androidx.compose.foundation.lazy.LazyRow(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { QuickChip(stringResource(R.string.filter_all), selected = true, dot = null) {} }
        items(shortcuts, key = { "${it.field}:${it.value}" }) { f ->
            QuickChip(f.value, selected = false, dot = if (f.field == FilterField.Genre) TextColors.genre else TextColors.artist) { onPick(f) }
        }
    }
}

/** The filter in use, tinted by its kind; × removes it. */
@Composable
private fun ActiveFilter(filter: Filter, onClear: () -> Unit) {
    val tint = when (filter.field) {
        FilterField.Artist -> TextColors.artist
        FilterField.Genre -> TextColors.genre
        FilterField.Album -> MaterialTheme.colorScheme.primary
    }
    val shape = appShape(16.dp)
    Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp)) {
        Row(
            Modifier.height(32.dp).clip(shape).background(tint.copy(alpha = 0.18f)).border(1.dp, tint.copy(alpha = 0.35f), shape)
                .clickable(onClick = onClear).padding(start = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(filter.field.icon, null, Modifier.size(16.dp), tint = tint)
            Text(
                filter.field.label() + " : ",
                Modifier.padding(start = 6.dp),
                style = MaterialTheme.typography.labelLarge,
                color = TextColors.info,
            )
            Text(
                filterValueLabel(filter.value),
                Modifier.widthIn(max = 220.dp),
                style = MaterialTheme.typography.labelLarge,
                color = TextColors.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Default.Close, stringResource(R.string.filter_clear), Modifier.padding(start = 4.dp).size(16.dp), tint = TextColors.title)
        }
    }
}

/**
 * The genre search as a thin card: a ring turning around the tag icon,
 * the count and a progress line; × hides it.
 */
@Composable
private fun GenreScanBanner(scan: GenreScan, onHide: () -> Unit = {}) {
    val tint = TextColors.genre
    val shape = appShape(14.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(shape)
            .background(tint.copy(alpha = 0.10f)).border(1.dp, tint.copy(alpha = 0.25f), shape)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            if (!scan.finished) CircularProgressIndicator(Modifier.matchParentSize(), color = tint, trackColor = tint.copy(alpha = 0.25f), strokeWidth = 2.5.dp)
            Icon(Icons.AutoMirrored.Filled.Label, null, Modifier.size(14.dp), tint = tint)
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            val text = if (scan.finished) {
                pluralStringResource(R.plurals.genre_scan_done, scan.total, scan.found, scan.total)
            } else {
                stringResource(R.string.genre_scan_running, scan.done, scan.total)
            }
            Text(text, style = MaterialTheme.typography.labelLarge, color = TextColors.title)
            if (scan.finished && scan.failed > 0) {
                Text(
                    pluralStringResource(R.plurals.genre_scan_failed, scan.failed, scan.failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (!scan.finished && scan.total > 0) {
                LinearProgressIndicator(
                    progress = { scan.done.toFloat() / scan.total },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = tint,
                    trackColor = tint.copy(alpha = 0.2f),
                    drawStopIndicator = {},
                )
            }
        }
        IconButton(onClick = onHide, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Default.Close, stringResource(R.string.hide), Modifier.size(18.dp), tint = TextColors.info)
        }
    }
}

@Composable
private fun BoxScope.LibraryList(
    tracks: List<Track>?,
    query: String,
    currentId: Long?,
    isPlaying: Boolean,
    onTrackClick: (Track) -> Unit,
    onTrackLongClick: (Track) -> Unit,
    onDelete: (Track) -> Unit,
) {
        val selection = LocalTrackSelection.current
        // "Tout sélectionner" takes the tracks shown (filter and search applied).
        androidx.compose.runtime.SideEffect {
            if (selection?.isOn(SELECTION_ALL) == true && tracks != null) selection.pool = tracks
        }
        when {
            tracks == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            tracks.isEmpty() -> Text(
                if (query.isBlank()) stringResource(R.string.library_empty)
                else stringResource(R.string.search_empty, query.trim()),
                Modifier.align(Alignment.Center).padding(32.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
            )
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomPad.current)) {
                items(tracks, key = { it.id }) { track ->
                    // Rows glide into place when the search or filter changes.
                    Box(Modifier.animateItem()) {
                    val selecting = selection?.isOn(SELECTION_ALL) == true
                    val swipeSend = LocalSwipeSend.current
                    SwipeToReveal(
                        onAction = { onDelete(track) },
                        onSwipeRight = swipeSend?.takeIf { !selecting }?.let { send -> { send.send(track) } },
                        rightLabel = swipeSend?.label,
                    ) {
                        // A long press starts selecting (to send tracks); ⋮ opens the actions.
                        TrackRow(
                            track,
                            current = track.id == currentId,
                            animate = isPlaying,
                            onLongClick = {
                                when {
                                    selection == null -> onTrackLongClick(track)
                                    selecting -> selection.toggle(track)
                                    else -> selection.start(track, tracks, SELECTION_ALL)
                                }
                            },
                            selected = if (selecting) track.id in selection!!.ids else null,
                            onMenu = { onTrackLongClick(track) },
                        ) { if (selecting) selection!!.toggle(track) else onTrackClick(track) }
                    }
                    }
                }
            }
        }
}

private val ListColors = TextColors

/** The owner key of a selection started in "Tout". */
const val SELECTION_ALL = "all"

/** A track of a list; a long press opens its actions (play next, add to a playlist…). */
@Composable
fun TrackRow(
    track: Track,
    current: Boolean,
    animate: Boolean,
    onLongClick: () -> Unit,
    /** Selection mode: whether this track is checked (a round check replaces the ⋮); null outside it. */
    selected: Boolean? = null,
    /** The ⋮ button: the track's actions. */
    onMenu: () -> Unit = onLongClick,
    onClick: () -> Unit,
) {
    // The current track sits in a lightly tinted card, its title in the
    // cover's main color and the bars moving over its cover.
    val primary = MaterialTheme.colorScheme.primary
    val shape = appShape(14.dp)
    // A checked track sits in the same tinted card as the current one.
    val card = current || selected == true
    Row(
        Modifier.fillMaxWidth()
            .then(
                if (card) Modifier.padding(horizontal = 8.dp).clip(shape)
                    .background(primary.copy(alpha = 0.13f)).border(1.dp, primary.copy(alpha = 0.22f), shape)
                else Modifier
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .height(64.dp)
            .padding(start = if (card) 8.dp else 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackThumb(track.id, size = 48.dp, overlay = if (current) { { PlayingBars(animate, Color.White) } } else null)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                track.title,
                color = if (current) primary else ListColors.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (current) FontWeight.Medium else null,
            )
            val artist = track.artist ?: stringResource(R.string.unknown_artist)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = ListColors.artist)) { append(artist) }
                    if (track.genre != null) {
                        withStyle(SpanStyle(color = ListColors.info)) { append(" · ") }
                        withStyle(SpanStyle(color = ListColors.genre)) { append(track.genre) }
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        track.duration?.let {
            Text(formatDuration(it), color = if (current) primary else ListColors.info, style = MaterialTheme.typography.bodySmall)
        }
        if (selected != null) {
            Spacer(Modifier.width(8.dp))
            SelectCheck(selected)
        } else {
            IconButton(onClick = onMenu, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.MoreVert, stringResource(R.string.track_actions_for, track.title), tint = ListColors.info)
            }
        }
    }
}

/**
 * The mini player: a floating card above the tabs, tinted by the blurred
 * cover of the track. Swipe it left or right for the next or previous
 * track; tap it to open the player.
 */
@Composable
fun MiniPlayer(
    track: Track,
    isPlaying: Boolean,
    durationMs: Long,
    positionMs: () -> Long,
    onOpen: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit = {},
    cover: android.graphics.Bitmap? = null,
) {
    val accent = MaterialTheme.colorScheme.primary
    val scope = rememberCoroutineScope()
    val offset = remember { androidx.compose.animation.core.Animatable(0f) }
    val small = remember(cover) { cover?.scale(12, 12) }
    Box(
        Modifier
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .fillMaxWidth()
            .height(64.dp)
            .shadow(if (Painterly.on || !Painterly.isDark) 3.dp else 10.dp, appShape(16.dp))
            .inkOutline(16.dp, 0.8f).clip(appShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onOpen)
            .pointerInput(onNext, onPrevious) {
                val threshold = 72.dp.toPx()
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val x = offset.value
                        scope.launch {
                            when {
                                x < -threshold -> onNext()
                                x > threshold -> onPrevious()
                            }
                            offset.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.8f))
                        }
                    },
                    onDragCancel = { scope.launch { offset.animateTo(0f) } },
                ) { change, amount ->
                    change.consume()
                    scope.launch { offset.snapTo(offset.value + amount) }
                }
            },
    ) {
        // The cover, blurred into a glow of its colors, under a dark veil.
        if (small != null) {
            androidx.compose.foundation.Image(
                small.asImageBitmap(),
                null,
                Modifier.matchParentSize().graphicsLayer { scaleX = 1.4f; scaleY = 2.2f; alpha = 0.6f },
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
            )
        } else {
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.35f), accent.copy(alpha = 0.08f)))))
        }
        Box(Modifier.matchParentSize().background(if (Painterly.on) Painterly.Paper.copy(alpha = 0.4f) else if (Painterly.isDark) Color(0xFF181412).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.55f)))
        Row(
            Modifier.fillMaxSize().padding(start = 4.dp, end = 4.dp).graphicsLayer { translationX = offset.value * 0.5f },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onPrevious, modifier = Modifier.width(32.dp)) {
                Icon(Icons.Default.ChevronLeft, stringResource(R.string.previous), tint = TextColors.title.copy(alpha = 0.7f))
            }
            TrackThumb(track.id, size = 44.dp)
            AnimatedContent(
                track,
                Modifier.weight(1f).padding(start = 10.dp),
                contentKey = { it.id },
                transitionSpec = {
                    (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut())
                },
                label = "mini",
            ) { track ->
                Column {
                    Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, color = TextColors.title)
                    Text(
                        track.artist ?: stringResource(R.string.unknown_artist),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextColors.artist,
                    )
                }
            }
            IconButton(onClick = onTogglePlay) {
                if (isPlaying) Icon(Icons.Default.Pause, stringResource(R.string.pause), tint = TextColors.title)
                else Icon(Icons.Default.PlayArrow, stringResource(R.string.play), tint = TextColors.title)
            }
            IconButton(onClick = onNext, modifier = Modifier.width(32.dp)) {
                Icon(Icons.Default.ChevronRight, stringResource(R.string.next), tint = TextColors.title.copy(alpha = 0.7f))
            }
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 12.dp)) {
            MiniProgress(durationMs, positionMs)
        }
    }
}

@Composable
fun PermissionScreen(onGrant: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.permission_needed),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
            )
            Button(onClick = onGrant) { Text(stringResource(R.string.permission_grant)) }
        }
    }
}

internal fun formatDuration(d: Duration): String {
    val s = d.inWholeSeconds
    return "%d:%02d".format(s / 60, s % 60)
}

/**
 * The five-bar equalizer icon drawn for the current track, on the same 24-unit
 * grid as the Material GraphicEq icon. The bars sway gently while it plays and
 * keep the icon's own shape when it is paused or stopped.
 */
@Composable
internal fun PlayingBars(animate: Boolean, color: Color) {
    // Heights of the GraphicEq bars, in units of its 24-unit grid.
    val rest = floatArrayOf(4f, 12f, 20f, 12f, 4f)
    val time = if (animate) {
        val transition = rememberInfiniteTransition(label = "bars")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing)),
            label = "phase",
        ).value
    } else {
        null
    }
    Canvas(Modifier.size(24.dp)) {
        val unit = size.width / 24f
        for (i in rest.indices) {
            // Each bar runs at its own speed and phase so they never move in step.
            val wave = time?.let { 4f * sin(it * (i % 2 + 1) + i * 1.3f) } ?: 0f
            val h = (rest[i] + wave).coerceIn(3f, 22f) * unit
            drawRect(
                color = color,
                topLeft = Offset((3f + 4f * i) * unit, (size.height - h) / 2),
                size = Size(2f * unit, h),
            )
        }
    }
}

/** A plain, thin progress line along the top of the mini player. */
@Composable
private fun MiniProgress(durationMs: Long, positionMs: () -> Long) {
    var position by remember { mutableLongStateOf(positionMs()) }
    LaunchedEffect(Unit) {
        while (true) {
            position = positionMs()
            delay(500)
        }
    }
    val fraction = if (durationMs > 0) (position.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Box(Modifier.fillMaxWidth().height(3.dp).background(ListColors.info.copy(alpha = 0.35f))) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(ListColors.playing))
    }
}

/** The banner shown while the list is pulled down or rescanning. */
@Composable
private fun BoxScope.RefreshBanner(fraction: Float, refreshing: Boolean, height: Dp) {
    val shown = fraction.coerceIn(0f, 1f)
    if (shown <= 0f) return
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .height(height * shown)
            .background(ListColors.playing.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(
                when {
                    refreshing -> R.string.refresh_running
                    fraction >= 1f -> R.string.refresh_release
                    else -> R.string.refresh_pull
                }
            ),
            style = MaterialTheme.typography.labelMedium,
            color = ListColors.title.copy(alpha = 0.8f * shown),
            maxLines = 1,
        )
    }
}

/**
 * A list row that slides left under the finger to show a delete action behind
 * it. It snaps open past half the action's width (or on a quick swipe) and
 * closes again otherwise, or once the action is used.
 *
 * With [onSwipeRight], pulling it to the right past a threshold does that
 * at once (send to the default device, docs/share.md "Envoi rapide"): the
 * gap shows the send icon and [rightLabel], and the row springs back.
 */
@Composable
fun SwipeToReveal(
    onAction: () -> Unit,
    icon: ImageVector = Icons.Default.Delete,
    label: Int = R.string.delete,
    /** Slides the row back once the action is tapped; off when the row goes away at once. */
    closeOnAction: Boolean = true,
    onSwipeRight: (() -> Unit)? = null,
    rightLabel: String? = null,
    content: @Composable () -> Unit,
) {
    val actionWidth = 96.dp
    val openOffset = -with(LocalDensity.current) { actionWidth.toPx() }
    val rightMax = with(LocalDensity.current) { 132.dp.toPx() }
    val rightAt = with(LocalDensity.current) { 96.dp.toPx() }
    val swipeRight by androidx.compose.runtime.rememberUpdatedState(onSwipeRight)
    var offset by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        // Drawn only while the row is pulled aside, and only as wide as the gap:
        // a closed row hides nothing behind it, so no red can show at its
        // edges (when the list is pulled down to refresh, for instance).
        if (offset < 0f) Box(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(with(LocalDensity.current) { (-offset).toDp() })
                .background(DeleteRed)
                .clickable {
                    if (closeOnAction) scope.launch { animate(offset, 0f) { v, _ -> offset = v } }
                    onAction()
                },
            contentAlignment = Alignment.Center,
        ) {
            // The icon and its label come out of a blur as the gap opens:
            // sharp and fully shown once the row is open.
            val revealed = with(LocalDensity.current) { (-offset).toDp() }
            val iconIn = ((revealed - 16.dp) / 40.dp).coerceIn(0f, 1f)
            val labelIn = ((revealed - 72.dp) / 20.dp).coerceIn(0f, 1f)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    icon,
                    null,
                    tint = Color.White,
                    modifier = Modifier
                        .blur(((1f - iconIn) * 8f).dp, BlurredEdgeTreatment.Unbounded)
                        .graphicsLayer {
                            alpha = iconIn
                            scaleX = 0.7f + 0.3f * iconIn
                            scaleY = 0.7f + 0.3f * iconIn
                        },
                )
                if (labelIn > 0f) {
                    Text(
                        stringResource(label),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .blur(((1f - labelIn) * 6f).dp, BlurredEdgeTreatment.Unbounded)
                            .graphicsLayer { alpha = labelIn },
                    )
                }
            }
        }
        if (offset > 0f) Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(with(LocalDensity.current) { offset.toDp() })
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            val revealed = with(LocalDensity.current) { offset.toDp() }
            val shown = ((revealed - 16.dp) / 48.dp).coerceIn(0f, 1f)
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.graphicsLayer { alpha = shown }) {
                Icon(Icons.AutoMirrored.Filled.Send, null, tint = MaterialTheme.colorScheme.onPrimary)
                Text(
                    rightLabel ?: stringResource(R.string.share_swipe_send),
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
        }
        Box(
            Modifier
                .offset { IntOffset(offset.roundToInt(), 0) }
                // Only a drag that opens the row (to the left), or moves one
                // already open, is taken here; any other is left to the tabs,
                // which slide on a horizontal swipe.
                .pointerInput(openOffset) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val velocity = VelocityTracker()
                        velocity.addPosition(down.uptimeMillis, down.position)
                        var taken = false
                        // Pulled to the right from a closed row: send (when offered).
                        var right = false
                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                            if (over < 0f || offset < 0f) {
                                taken = true
                                change.consume()
                                offset = (offset + over).coerceIn(openOffset, 0f)
                            } else if (swipeRight != null && offset == 0f && over > 0f) {
                                taken = true
                                right = true
                                change.consume()
                                offset = over.coerceIn(0f, rightMax)
                            }
                        }
                        if (drag == null || !taken) return@awaitEachGesture
                        horizontalDrag(drag.id) { change ->
                            velocity.addPosition(change.uptimeMillis, change.position)
                            offset = if (right) (offset + change.positionChange().x).coerceIn(0f, rightMax)
                            else (offset + change.positionChange().x).coerceIn(openOffset, 0f)
                            change.consume()
                        }
                        if (right) {
                            if (offset >= rightAt) swipeRight?.invoke()
                            scope.launch { animate(offset, 0f) { value, _ -> offset = value } }
                            return@awaitEachGesture
                        }
                        val v = velocity.calculateVelocity().x
                        val open = when {
                            v < -600f -> true
                            v > 600f -> false
                            else -> offset < openOffset / 2
                        }
                        scope.launch { animate(offset, if (open) openOffset else 0f) { value, _ -> offset = value } }
                    }
                },
        ) {
            content()
        }
    }
}
