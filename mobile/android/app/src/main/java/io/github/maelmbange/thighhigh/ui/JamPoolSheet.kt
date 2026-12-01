package io.github.maelmbange.thighhigh.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.maelmbange.thighhigh.R
import io.github.maelmbange.thighhigh.cast.JamPool
import io.github.maelmbange.thighhigh.cast.PoolTrack

/**
 * The jam's shared pool, in playing order: who added each track, those
 * still being sent, and a cross to take any of them off (the one playing
 * is then skipped). "Ajouter" picks tracks of this phone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JamPoolSheet(
    pool: JamPool,
    sending: Int,
    onAdd: () -> Unit,
    onRemove: (PoolTrack) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, modifier = Modifier.statusBarsPadding()) {
        Column(Modifier.fillMaxHeight(0.85f)) {
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.jam_pool_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextColors.title,
                    )
                    if (sending > 0) {
                        Text(stringResource(R.string.jam_sending, sending), style = MaterialTheme.typography.bodySmall, color = TextColors.info)
                    }
                }
                Button(onClick = onAdd, modifier = Modifier.testTag("jamAdd")) {
                    Icon(Icons.Default.Add, null)
                    Text(stringResource(R.string.jam_add), Modifier.padding(start = 6.dp))
                }
            }
            if (pool.entries.isEmpty()) {
                Text(
                    stringResource(R.string.jam_pool_empty),
                    Modifier.fillMaxWidth().padding(32.dp),
                    textAlign = TextAlign.Center,
                    color = TextColors.info,
                )
            }
            LazyColumn(Modifier.weight(1f)) {
                items(pool.entries, key = { it.id }) { entry ->
                    val playing = entry.id == pool.now
                    ListItem(
                        leadingContent = {
                            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                when {
                                    !entry.ready -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                                    playing -> Icon(Icons.Default.GraphicEq, null, tint = MaterialTheme.colorScheme.onPrimary)
                                    else -> Icon(Icons.Default.MusicNote, null, tint = TextColors.info)
                                }
                            }
                        },
                        headlineContent = {
                            Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (playing) FontWeight.Bold else null)
                        },
                        supportingContent = {
                            val who = stringResource(R.string.jam_added_by, entry.addedBy)
                            Text(
                                listOf(entry.artist, who).filter { it.isNotEmpty() }.joinToString(" · ") +
                                    if (entry.ready) "" else " · " + stringResource(R.string.jam_uploading),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            IconButton(onClick = { onRemove(entry) }) {
                                Icon(Icons.Default.Close, stringResource(R.string.jam_remove))
                            }
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                            headlineColor = if (playing) MaterialTheme.colorScheme.onPrimary else TextColors.title,
                            supportingColor = if (playing) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else TextColors.artist,
                            trailingIconColor = if (playing) MaterialTheme.colorScheme.onPrimary else TextColors.info,
                        ),
                    )
                }
            }
        }
    }
}
