package io.github.maelmbange.thighhigh.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.maelmbange.thighhigh.R
import io.github.maelmbange.thighhigh.download.DownloadJob
import io.github.maelmbange.thighhigh.download.DownloadStatus
import io.github.maelmbange.thighhigh.download.Match
import androidx.compose.material3.ButtonDefaults
import io.github.maelmbange.thighhigh.download.UpdateResult
import io.github.maelmbange.thighhigh.download.parseLinks
import androidx.compose.runtime.remember
import androidx.compose.ui.res.pluralStringResource
import io.github.maelmbange.thighhigh.download.YtDlpState
import android.text.format.DateUtils
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton

@Composable
fun DownloadScreen(
    jobs: List<DownloadJob>,
    onDownload: (String) -> Unit,
    onCancel: (String) -> Unit,
    onDismiss: (String) -> Unit,
    ytdlp: YtDlpState = YtDlpState(),
    onUpdateYtDlp: () -> Unit = {},
    onDownloadAnyway: (String) -> Unit = {},
    onKeepBoth: (String) -> Unit = {},
    onReplaceOld: (DownloadJob) -> Unit = {},
) {
    var url by rememberSaveable { mutableStateOf("") }
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    // Several links can be pasted at once, one per line: each one is downloaded.
    val links = remember(url) { parseLinks(url) }
    val submit = {
        if (links.isNotEmpty()) {
            links.forEach(onDownload)
            url = ""
        }
    }
    val pasteNow: () -> Unit = {
        clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let { pasted ->
            // Pasting into an empty field starts right away; otherwise it adds a line.
            if (url.isBlank()) {
                val found = parseLinks(pasted)
                if (found.isNotEmpty()) found.forEach(onDownload) else url = pasted
            } else {
                url = url.trimEnd() + "\n" + pasted
            }
        }
    }
    // A finished download still asking "replace the old one?" stays a full card.
    val done = jobs.filter { it.status == DownloadStatus.Done && it.similar == null }
    val running = jobs - done.toSet()
    LazyColumn(
        Modifier.fillMaxSize()
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to barTint(), 0.4f to MaterialTheme.colorScheme.background))
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = LocalBottomPad.current + 8.dp),
    ) {
        item(key = "field") {
            // One field and one button: "Coller" pastes and starts, or "Télécharger" what was typed.
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextField(
                    value = url,
                    onValueChange = { url = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(stringResource(R.string.download_placeholder), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Default.Link, null, tint = TextColors.info) },
                    supportingText = if (links.size > 1) {
                        { Text(pluralStringResource(R.plurals.download_links, links.size, links.size)) }
                    } else {
                        null
                    },
                    maxLines = 6,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                if (links.isNotEmpty()) {
                    Button(onClick = submit) {
                        Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                        Text(
                            if (links.size > 1) stringResource(R.string.download_many, links.size) else stringResource(R.string.download),
                            Modifier.padding(start = 6.dp),
                        )
                    }
                } else {
                    FilledTonalButton(onClick = pasteNow) {
                        Icon(Icons.Default.ContentPaste, null, Modifier.size(18.dp))
                        Text(stringResource(R.string.paste), Modifier.padding(start = 6.dp))
                    }
                }
            }
        }
        item(key = "ytdlp") { YtDlpRow(ytdlp, onUpdateYtDlp) }
        if (jobs.isEmpty()) {
            item(key = "hint") {
                Text(
                    stringResource(R.string.download_hint),
                    Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (running.isNotEmpty()) {
            item(key = "runningTitle") { GroupTitle(stringResource(R.string.download_running, running.size)) }
            items(running, key = { it.id }) { job ->
                Box(Modifier.animateItem()) {
                    JobCard(
                        job,
                        onCancel = { onCancel(job.id) },
                        onDismiss = { onDismiss(job.id) },
                        onDownloadAnyway = { onDownloadAnyway(job.id) },
                        onKeepBoth = { onKeepBoth(job.id) },
                        onReplaceOld = { onReplaceOld(job) },
                    )
                }
            }
        }
        if (done.isNotEmpty()) {
            item(key = "doneTitle") {
                GroupTitle(stringResource(R.string.download_finished)) {
                    TextButton(onClick = { done.forEach { onDismiss(it.id) } }) { Text(stringResource(R.string.download_clear)) }
                }
            }
            items(done, key = { it.id }) { job ->
                Box(Modifier.animateItem()) { DoneRow(job) { onDismiss(job.id) } }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun GroupTitle(text: String, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp).height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        action()
    }
}

/** A finished download: its cover, title and "Ajouté à la bibliothèque". */
@Composable
private fun DoneRow(job: DownloadJob, onDismiss: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackThumb(job.trackId, size = 40.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(job.title ?: job.url, maxLines = 1, overflow = TextOverflow.Ellipsis, color = TextColors.title)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircle, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                Text(
                    stringResource(if (job.replaced) R.string.download_replaced else R.string.download_done),
                    Modifier.padding(start = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextColors.info,
                )
            }
        }
        IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.dismiss), tint = TextColors.info) }
    }
}

/** yt-dlp's version and last check, with a button to check again now. */
@Composable
private fun YtDlpRow(state: YtDlpState, onUpdate: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    state.version?.let { stringResource(R.string.ytdlp_version, it) } ?: stringResource(R.string.ytdlp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextColors.title,
                )
                val status = when {
                    state.updating -> stringResource(R.string.ytdlp_checking)
                    state.result == UpdateResult.Updated -> stringResource(R.string.ytdlp_updated)
                    state.result == UpdateResult.Failed -> stringResource(R.string.ytdlp_failed)
                    state.lastCheckMs > 0 -> stringResource(
                        R.string.ytdlp_checked,
                        DateUtils.getRelativeTimeSpanString(state.lastCheckMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                    )
                    else -> stringResource(R.string.ytdlp_never)
                }
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.result == UpdateResult.Failed && !state.updating) MaterialTheme.colorScheme.error else TextColors.info,
                )
            }
            if (state.updating) {
                CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp)
            } else {
                // Greyed out while yt-dlp is known to be current (checked within the day).
                val upToDate = state.result == UpdateResult.UpToDate || state.result == UpdateResult.Updated ||
                    (state.result == null && state.lastCheckMs > 0 &&
                        System.currentTimeMillis() - state.lastCheckMs < 24 * 60 * 60 * 1000L)
                TextButton(onClick = onUpdate, enabled = !upToDate) {
                    Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                    Text(stringResource(R.string.ytdlp_update), Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}

/** « Titre » — Artiste, as the cards name a track of the library. */
private fun Match.label() = if (artist.isNullOrBlank()) "« $title »" else "« $title » de $artist"

@Composable
private fun JobCard(
    job: DownloadJob,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onDownloadAnyway: () -> Unit = {},
    onKeepBoth: () -> Unit = {},
    onReplaceOld: () -> Unit = {},
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(job.title ?: job.url, maxLines = 1, overflow = TextOverflow.Ellipsis, color = TextColors.title)
                val status = when (job.status) {
                    DownloadStatus.Waiting -> stringResource(R.string.download_waiting)
                    DownloadStatus.Downloading -> job.percent?.let { "%.0f %%".format(it) }
                        ?: stringResource(R.string.download_starting)
                    DownloadStatus.Analyzing -> stringResource(R.string.download_analyzing)
                    DownloadStatus.Saving -> stringResource(R.string.download_saving)
                    DownloadStatus.Comparing -> stringResource(R.string.download_comparing)
                    DownloadStatus.Done -> stringResource(if (job.replaced) R.string.download_replaced else R.string.download_done)
                    DownloadStatus.Duplicate -> job.existing?.let { stringResource(R.string.download_duplicate, it.label()) }
                        ?: stringResource(R.string.download_duplicate_running)
                    DownloadStatus.Canceled -> stringResource(R.string.download_canceled)
                    DownloadStatus.Failed -> job.error ?: stringResource(R.string.download_failed)
                }
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (job.status == DownloadStatus.Failed) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                job.similar?.let { old ->
                    Text(
                        stringResource(R.string.download_similar, old.label()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextColors.title,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onReplaceOld) { Text(stringResource(R.string.download_replace)) }
                        TextButton(onClick = onKeepBoth) { Text(stringResource(R.string.download_keep_both)) }
                    }
                }
                if (job.status == DownloadStatus.Duplicate && job.existing != null) {
                    TextButton(onClick = onDownloadAnyway, contentPadding = ButtonDefaults.TextButtonContentPadding) {
                        Text(stringResource(R.string.download_anyway))
                    }
                }
                when {
                    job.status == DownloadStatus.Downloading && job.percent != null ->
                        LinearProgressIndicator(progress = { job.percent / 100f }, Modifier.fillMaxWidth())
                    job.isActive -> LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            if (job.isActive) {
                IconButton(onClick = onCancel) { Icon(Icons.Default.Close, stringResource(R.string.cancel)) }
            } else {
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.dismiss)) }
            }
        }
    }
}
