package io.github.maelmbange.thighhigh.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.withStyle
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.maelmbange.thighhigh.R
import io.github.maelmbange.thighhigh.library.Filter
import io.github.maelmbange.thighhigh.library.FilterField
import io.github.maelmbange.thighhigh.library.Track
import io.github.maelmbange.thighhigh.library.filterValues
import io.github.maelmbange.thighhigh.library.searchKey
import kotlinx.coroutines.launch

@Composable
fun FilterField.label(): String = stringResource(
    when (this) {
        FilterField.Artist -> R.string.filter_artist
        FilterField.Genre -> R.string.filter_genre
        FilterField.Album -> R.string.filter_album
    }
)

val FilterField.icon: ImageVector
    get() = when (this) {
        FilterField.Artist -> Icons.Default.Person
        FilterField.Genre -> Icons.Default.Category
        FilterField.Album -> Icons.Default.Album
    }

@Composable
fun filterValueLabel(value: String): String =
    if (value == FilterField.UNKNOWN) stringResource(R.string.filter_unknown) else value

/** How the values of a field are listed. */
private enum class Order { Name, Count }

/**
 * The terminal app's filter picker, as a sheet rising from the bottom: a
 * segmented control for artist / genre / album, a search through that
 * field's values, A–Z or by number of tracks, and the values with their
 * counts. Picking one applies it and closes the sheet; "Tout afficher"
 * removes the filter.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterSheet(
    tracks: List<Track>,
    current: Filter?,
    onPick: (Filter?) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var field by rememberSaveable { mutableStateOf(current?.field ?: FilterField.Artist) }
    var search by rememberSaveable { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf(Order.Name) }
    // Applies the choice at once, then lets the sheet slide away.
    fun pick(filter: Filter?) {
        onPick(filter)
        scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        modifier = Modifier.statusBarsPadding(),
        containerColor = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.primary, 0.07f),
    ) {
        Column(Modifier.navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.filter),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = TextColors.title,
                )
                TextButton(onClick = { pick(null) }, enabled = current != null) {
                    Text(stringResource(R.string.filter_show_all))
                }
            }

            val counts = remember(tracks) { FilterField.entries.associateWith { filterValues(tracks, it).size } }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                FilterField.entries.forEachIndexed { i, f ->
                    SegmentedButton(
                        selected = f == field,
                        onClick = {
                            field = f
                            search = ""
                        },
                        shape = SegmentedButtonDefaults.itemShape(i, FilterField.entries.size),
                        icon = { SegmentedButtonDefaults.Icon(f == field) { Icon(f.icon, null, Modifier.size(18.dp)) } },
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                            activeContentColor = TextColors.title,
                            activeBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                            inactiveContainerColor = Color.Transparent,
                            inactiveContentColor = TextColors.title,
                            inactiveBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        ),
                    ) {
                        val info = TextColors.info
                        Text(
                            androidx.compose.ui.text.buildAnnotatedString {
                                append(f.label())
                                withStyle(androidx.compose.ui.text.SpanStyle(color = info)) { append(" · ${counts.getValue(f)}") }
                            },
                            maxLines = 1,
                        )
                    }
                }
            }

            TextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                placeholder = { Text(stringResource(R.string.filter_search, field.label().lowercase())) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, stringResource(R.string.search_clear)) }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
                    cursorColor = MaterialTheme.colorScheme.primary,
                ),
            )

            // The values of the field picked; the list crossfades when it changes.
            AnimatedContent(
                field,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
                label = "values",
            ) { shownField ->
                val all = remember(tracks, shownField) { filterValues(tracks, shownField) }
                val values = remember(all, search, order) {
                    val key = searchKey(search.trim())
                    val found = all.filter { (value, _) ->
                        key.isEmpty() || (value != FilterField.UNKNOWN && key in searchKey(value))
                    }
                    if (order == Order.Count) found.sortedByDescending { it.second } else found
                }
                val listState = rememberLazyListState()
                LaunchedEffect(search, order) { listState.scrollToItem(0) }
                // Album rows show a cover: the first track of each album.
                val albumCovers = remember(tracks, shownField) {
                    if (shownField != FilterField.Album) emptyMap()
                    else tracks.groupBy { FilterField.Album.value(it).lowercase() }.mapValues { it.value.first().id }
                }
                Column {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Order.entries.forEach { o ->
                        FilterChip(
                            selected = order == o,
                            onClick = { order = o },
                            label = { Text(stringResource(if (o == Order.Name) R.string.filter_order_name else R.string.filter_order_count)) },
                            leadingIcon = if (order == o) { { Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary) } } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f),
                                selectedLabelColor = TextColors.title,
                            ),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (search.isBlank()) pluralStringResource(shownField.countPlural(), values.size, values.size)
                        else pluralStringResource(R.plurals.filter_results, values.size, values.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextColors.info,
                    )
                }

                if (values.isEmpty()) {
                    Text(
                        stringResource(R.string.filter_no_match),
                        Modifier.fillMaxWidth().padding(32.dp),
                        textAlign = TextAlign.Center,
                        color = TextColors.info,
                    )
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(top = 4.dp), state = listState) {
                    items(values, key = { it.first }) { (value, count) ->
                        val selected = current?.field == shownField && current.value.equals(value, ignoreCase = true)
                        ValueRow(shownField, value, count, selected, albumCovers[value.lowercase()]) { pick(Filter(shownField, value)) }
                    }
                }
                }
            }
        }
    }
}

/**
 * One value: its mark (the initial in the artist or genre color, or the
 * album's cover), its name and number of tracks; the one picked is a tinted
 * card with a check.
 */
@Composable
private fun ValueRow(field: FilterField, value: String, count: Int, selected: Boolean, coverId: Long?, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val unknown = value == FilterField.UNKNOWN
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(shape)
            .then(if (selected) Modifier.background(accent.copy(alpha = 0.13f)).border(1.dp, accent.copy(alpha = 0.22f), shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when {
            unknown -> Box(
                Modifier.size(40.dp).clip(CircleShape).border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text("?", color = TextColors.info, style = MaterialTheme.typography.titleSmall) }
            field == FilterField.Album -> TrackThumb(coverId, size = 40.dp)
            else -> {
                val tint = if (field == FilterField.Genre) TextColors.genre else TextColors.artist
                Box(Modifier.size(40.dp).clip(CircleShape).background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Text(value.first().uppercase(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium, color = tint)
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                filterValueLabel(value),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.Medium else null,
                fontStyle = if (unknown) FontStyle.Italic else null,
                color = if (unknown) TextColors.info else TextColors.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(pluralStringResource(R.plurals.track_count, count, count), style = MaterialTheme.typography.bodySmall, color = TextColors.info)
        }
        if (selected) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
}

private fun FilterField.countPlural(): Int = when (this) {
    FilterField.Artist -> R.plurals.filter_count_artist
    FilterField.Genre -> R.plurals.filter_count_genre
    FilterField.Album -> R.plurals.filter_count_album
}
