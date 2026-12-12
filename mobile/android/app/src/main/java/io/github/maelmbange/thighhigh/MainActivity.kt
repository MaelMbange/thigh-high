package io.github.maelmbange.thighhigh

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.result.IntentSenderRequest
import io.github.maelmbange.thighhigh.ui.TextColors
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.material3.TopAppBarDefaults
import io.github.maelmbange.thighhigh.ui.barTint
import io.github.maelmbange.thighhigh.ui.paperGrain
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Settings
import io.github.maelmbange.thighhigh.ui.CastScreen
import io.github.maelmbange.thighhigh.ui.SettingsScreen
import io.github.maelmbange.thighhigh.ui.LocalBackdrop
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.unit.IntOffset
import io.github.maelmbange.thighhigh.ui.HomeScreen
import io.github.maelmbange.thighhigh.ui.NavBar
import io.github.maelmbange.thighhigh.ui.NavItem
import io.github.maelmbange.thighhigh.ui.PlaylistDetail
import io.github.maelmbange.thighhigh.ui.FavoritesIcon
import io.github.maelmbange.thighhigh.ui.FavoritesHero
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.maelmbange.thighhigh.ui.DownloadScreen
import io.github.maelmbange.thighhigh.download.parseLinks
import io.github.maelmbange.thighhigh.ui.PlaylistsScreen
import io.github.maelmbange.thighhigh.ui.TrackActionsSheet
import io.github.maelmbange.thighhigh.library.Playlist
import io.github.maelmbange.thighhigh.library.Track
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import io.github.maelmbange.thighhigh.ui.FilterSheet
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import io.github.maelmbange.thighhigh.ui.LibraryScreen
import io.github.maelmbange.thighhigh.ui.MiniPlayer
import io.github.maelmbange.thighhigh.ui.PermissionScreen
import io.github.maelmbange.thighhigh.ui.PlayerScreen
import io.github.maelmbange.thighhigh.ui.ThighHighTheme
import io.github.maelmbange.thighhigh.ui.LocalThemeLock
import io.github.maelmbange.thighhigh.ui.LocalSeekStyle
import androidx.compose.runtime.CompositionLocalProvider

class MainActivity : ComponentActivity() {
    private val viewModel: LibraryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Transparent system bars: the tinted top bar and tab bar run under them.
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            // The whole interface follows the cover of the track that plays.
            val cover by viewModel.cover.collectAsStateWithLifecycle()
            val cast by viewModel.cast.ui.collectAsStateWithLifecycle()
            // While listening to another device, its cover colors the app.
            val dynamic = (cast as? io.github.maelmbange.thighhigh.cast.CastUi.Listening)?.track?.palette
                ?: (cast as? io.github.maelmbange.thighhigh.cast.CastUi.Broadcasting)?.jamTrack?.palette
                ?: cover.palette
            // Settings can fix the colors of one chosen track instead.
            val themeFixed by viewModel.themeFixed.collectAsStateWithLifecycle()
            val themeTrack by viewModel.themeTrack.collectAsStateWithLifecycle()
            val locked = themeTrack?.palette?.takeIf { themeFixed }
            val seekStyle by viewModel.seekStyle.collectAsStateWithLifecycle()
            val backdrop by viewModel.backdrop.collectAsStateWithLifecycle()
            ThighHighTheme(locked ?: dynamic) {
                CompositionLocalProvider(LocalThemeLock provides locked, LocalSeekStyle provides seekStyle, LocalBackdrop provides backdrop) {
                    // Dark status bar icons on a light interface, light ones on a dark one.
                    val dark = io.github.maelmbange.thighhigh.ui.Painterly.isDark
                    androidx.compose.runtime.LaunchedEffect(dark) {
                        val bar = if (!dark) androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                        else androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        enableEdgeToEdge(statusBarStyle = bar, navigationBarStyle = bar)
                        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
                    }
                    Surface(Modifier.fillMaxSize().paperGrain(), color = MaterialTheme.colorScheme.background) {
                        App(viewModel)
                    }
                }
            }
        }
    }

    // Sharing requests show as a notification while the app is not on screen.
    override fun onStart() {
        super.onStart()
        viewModel.share.foreground = true
    }

    override fun onStop() {
        super.onStop()
        viewModel.share.foreground = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /**
     * The media notification opens the player; "Share" from YouTube (or any
     * app) starts the download right away.
     */
    private fun handleIntent(intent: Intent?) {
        if (intent?.action == ACTION_OPEN_PLAYER) {
            viewModel.playerOpen.value = true
            return
        }
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val links = parseLinks(text).filter { it.startsWith("http") }
        if (links.isEmpty()) return
        links.forEach(viewModel.downloader::start)
        viewModel.tab.value = Tab.Download
    }

    private fun hasAudioPermission() =
        ContextCompat.checkSelfPermission(this, AUDIO_PERMISSION) ==
            PackageManager.PERMISSION_GRANTED

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun App(viewModel: LibraryViewModel) {
        var granted by remember { mutableStateOf(hasAudioPermission()) }
        val launcher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { result -> granted = result[AUDIO_PERMISSION] == true || hasAudioPermission() }

        // Android shows its own "delete this file?" dialog; its answer comes back here.
        val deleteLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartIntentSenderForResult()
        ) { result -> viewModel.onDeleteConfirmed(result.resultCode == RESULT_OK) }

        LaunchedEffect(Unit) {
            if (!granted) launcher.launch(REQUESTED_PERMISSIONS)
        }
        // Rescan whenever the app comes back to the foreground (new files copied in).
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            granted = hasAudioPermission()
            if (granted) viewModel.refresh()
        }
        LaunchedEffect(granted) {
            if (granted) viewModel.refresh()
        }

        val tab by viewModel.tab.collectAsStateWithLifecycle()
        val pagerState = rememberPagerState(initialPage = tab.ordinal) { Tab.entries.size }
        // The bar picks a tab: slide to it. A swipe lands on one: the bar follows.
        LaunchedEffect(tab) {
            if (pagerState.targetPage != tab.ordinal) pagerState.animateScrollToPage(tab.ordinal)
        }
        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.settledPage }.collect {
                viewModel.tab.value = Tab.entries[it]
                // Back on the home screen: a playlist opened from it closes
                // behind, so the Playlists tab shows its grid next time.
                if (Tab.entries[it] == Tab.Library && viewModel.playlistFromHome.value) {
                    viewModel.playlistFromHome.value = false
                    viewModel.openPlaylistId.value = null
                }
            }
        }
        val tracks by viewModel.tracks.collectAsStateWithLifecycle()
        val visibleTracks by viewModel.visibleTracks.collectAsStateWithLifecycle()
        val filter by viewModel.filter.collectAsStateWithLifecycle()
        val query by viewModel.query.collectAsStateWithLifecycle()
        val genreScan by viewModel.genreScanner.progress.collectAsStateWithLifecycle()
        var filterSheetOpen by remember { mutableStateOf(false) }
        var menuOpen by remember { mutableStateOf(false) }
        val playback by viewModel.playback.collectAsStateWithLifecycle()
        val jobs by viewModel.downloader.jobs.collectAsStateWithLifecycle()
        val ytdlp by viewModel.downloader.ytdlp.collectAsStateWithLifecycle()
        val cover by viewModel.cover.collectAsStateWithLifecycle()
        val playerOpen by viewModel.playerOpen.collectAsStateWithLifecycle()
        val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
        val playlists by viewModel.playlists.collectAsStateWithLifecycle()
        val arrangedPlaylists by viewModel.arrangedPlaylists.collectAsStateWithLifecycle()
        val favorites by viewModel.favorites.collectAsStateWithLifecycle()
        val recent by viewModel.recent.collectAsStateWithLifecycle()
        val homeView by viewModel.homeView.collectAsStateWithLifecycle()
        val openPlaylistId by viewModel.openPlaylistId.collectAsStateWithLifecycle()
        val upNext by viewModel.upNext.collectAsStateWithLifecycle()
        val history by viewModel.history.collectAsStateWithLifecycle()
        val lyrics by viewModel.lyrics.collectAsStateWithLifecycle()
        val neighbors by viewModel.neighbors.collectAsStateWithLifecycle()
        var settingsOpen by remember { mutableStateOf(false) }
        val castUi by viewModel.cast.ui.collectAsStateWithLifecycle()
        val castNotice by viewModel.cast.notice.collectAsStateWithLifecycle()
        val castOpen by viewModel.castOpen.collectAsStateWithLifecycle()
        val pulseSource by viewModel.pulseSource.collectAsStateWithLifecycle()
        // Selection mode (long press on a track), to send several tracks at once.
        val selection = remember { io.github.maelmbange.thighhigh.ui.TrackSelection() }
        // Leaving the list it was started in ends it.
        LaunchedEffect(tab, homeView, openPlaylistId) { selection.clear() }
        val share = viewModel.share
        val sendUi by share.send.collectAsStateWithLifecycle()
        val nearby by share.nearby.collectAsStateWithLifecycle()
        val shareDevices by share.devices.collectAsStateWithLifecycle()
        val sharePrompt by share.prompt.collectAsStateWithLifecycle()
        val relayPrompt by share.relayPrompt.collectAsStateWithLifecycle()
        val receiveUi by share.receive.collectAsStateWithLifecycle()
        val pairingUi by share.pairing.collectAsStateWithLifecycle()
        val receiving by share.receiving.collectAsStateWithLifecycle()
        val pairRequest by share.pairRequest.collectAsStateWithLifecycle()
        val pairUi by share.pair.collectAsStateWithLifecycle()
        val defaultDevice by share.defaultDevice.collectAsStateWithLifecycle()
        val shareSnack by share.snack.collectAsStateWithLifecycle()
        // Envoi rapide: a row swiped to the right goes to the default device.
        val defaultName = remember(defaultDevice, shareDevices) { shareDevices.firstOrNull { it.shortId == defaultDevice }?.name }
        val swipeSend = remember(defaultName) { io.github.maelmbange.thighhigh.ui.SwipeSend(defaultName, share::swipeSend) }
        var devicesOpen by remember { mutableStateOf(false) }
        // The track whose actions sheet is open, and the playlist it was pressed in.
        var actionTrack by remember { mutableStateOf<Pair<Track, Playlist?>?>(null) }
        val current = tracks?.firstOrNull { it.id == playback.currentId }
        // Kept so the mini player can fold away with its last track shown.
        var lastTrack by remember { mutableStateOf<Track?>(null) }
        if (current != null) lastTrack = current

        // A playlist or the favorites open: the page draws its own bar.
        val detailOpen = (tab == Tab.Library && homeView == HomeView.Favorites) ||
            (tab == Tab.Playlists && openPlaylistId != null && playlists.any { it.id == openPlaylistId })
        // One background behind every tab: the bar's tint carries on below
        // the (transparent) bar and fades out further down, with no edge.
        val pageDensity = androidx.compose.ui.platform.LocalDensity.current
        val statusTop = androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val barBottom = with(pageDensity) { (statusTop + 64.dp).toPx() }
        val pageGlow = androidx.compose.ui.graphics.Brush.verticalGradient(
            listOf(barTint(), MaterialTheme.colorScheme.background),
            startY = barBottom,
            endY = barBottom + with(pageDensity) { 320.dp.toPx() },
        )
        CompositionLocalProvider(
            io.github.maelmbange.thighhigh.ui.LocalTrackSelection provides selection,
            io.github.maelmbange.thighhigh.ui.LocalSwipeSend provides swipeSend,
        ) {
        Scaffold(
            modifier = Modifier.background(pageGlow),
            containerColor = Color.Transparent,
            topBar = {
                // The bar's room stays when a playlist or the favorites open, so
                // the pages never jump while one slides over the other: each page
                // takes that room itself (LocalTopPad), the details draw over it.
                var barHeight by remember { mutableIntStateOf(0) }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = with(pageDensity) { barHeight.toDp() })
                        .onSizeChanged { if (it.height > barHeight) barHeight = it.height },
                ) {
                AnimatedVisibility(!detailOpen, enter = fadeIn(tween(220)), exit = fadeOut(tween(220))) {
                TopAppBar(
                    // Tinted by the cover like the rest of the interface; the home
                    // screen's glow starts from this same color below it.
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                    ),
                    title = {
                        Column {
                            Text(
                                when (tab) {
                                    Tab.Library -> stringResource(
                                        if (homeView == HomeView.All) R.string.home_all_title else R.string.app_name
                                    )
                                    Tab.Playlists -> stringResource(R.string.tab_playlists)
                                    Tab.Download -> stringResource(R.string.tab_download)
                                },
                                color = TextColors.title,
                            )
                            // On Tout: how many tracks, and how many of them a filter keeps.
                            val all = tracks?.size
                            if (tab == Tab.Library && homeView == HomeView.All && all != null) {
                                val shown = visibleTracks?.size ?: all
                                Text(
                                    if (filter != null || query.isNotBlank()) pluralStringResource(R.plurals.tracks_of, all, shown, all)
                                    else pluralStringResource(R.plurals.track_count, all, all),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextColors.info,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        if (tab == Tab.Library && homeView == HomeView.All) {
                            IconButton(onClick = { viewModel.homeView.value = HomeView.Home }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                            }
                        }
                    },
                    actions = {
                        // Drawn like the settings button; in the accent color while
                        // broadcasting or listening.
                        val castActive = castUi is io.github.maelmbange.thighhigh.cast.CastUi.Broadcasting ||
                            castUi is io.github.maelmbange.thighhigh.cast.CastUi.Listening
                        // Tout keeps only its own actions (filter and menu), as on the mockup.
                        if (!(tab == Tab.Library && homeView == HomeView.All)) IconButton(onClick = { viewModel.castOpen.value = true }, modifier = Modifier.testTag("castButton")) {
                            Icon(
                                Icons.Default.Podcasts,
                                stringResource(R.string.cast),
                                tint = if (castActive) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                            )
                        }
                        if (!(tab == Tab.Library && homeView == HomeView.All)) IconButton(onClick = { settingsOpen = true }) {
                            Icon(Icons.Default.Settings, stringResource(R.string.settings))
                        }
                        if (tab == Tab.Library && homeView == HomeView.All && granted) {
                            // A dot on the button while a filter is on.
                            IconButton(onClick = { filterSheetOpen = true }) {
                                BadgedBox(badge = { if (filter != null) Badge(containerColor = MaterialTheme.colorScheme.primary) }) {
                                    Icon(
                                        Icons.Default.FilterList,
                                        stringResource(R.string.filter),
                                        tint = if (filter != null) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                                    )
                                }
                            }
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(Icons.Default.MoreVert, stringResource(R.string.more))
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.refresh)) },
                                        onClick = {
                                            menuOpen = false
                                            viewModel.pullRefresh()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.detect_genres)) },
                                        enabled = genreScan?.finished != false,
                                        onClick = {
                                            menuOpen = false
                                            viewModel.detectMissingGenres()
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
                }
                }
            },
            bottomBar = {
                Column {
                    // The mini player unfolds above the tabs when a track is loaded.
                    AnimatedVisibility(
                        visible = current != null,
                        enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        val track = current ?: lastTrack ?: return@AnimatedVisibility
                        MiniPlayer(
                            track,
                            playback.isPlaying,
                            durationMs = playback.durationMs,
                            positionMs = viewModel::positionMs,
                            cover = cover.bitmap.takeIf { cover.trackId == track.id },
                            onPrevious = { viewModel.skipPrevious() },
                            onNext = { viewModel.next() },
                            onOpen = { viewModel.playerOpen.value = true },
                            onTogglePlay = viewModel::togglePlayPause,
                        )
                    }
                    NavBar(
                        items = listOf(
                            NavItem(Icons.Default.Home, stringResource(R.string.tab_library)),
                            NavItem(Icons.AutoMirrored.Filled.QueueMusic, stringResource(R.string.tab_playlists)),
                            NavItem(Icons.Default.Download, stringResource(R.string.tab_download)),
                        ),
                        position = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                        onSelect = { i ->
                            val picked = Tab.entries[i]
                            // Tapping the tab shown again goes back to its start:
                            // the home panel, or the list of playlists.
                            if (picked == tab) when (picked) {
                                Tab.Library -> viewModel.homeView.value = HomeView.Home
                                Tab.Playlists -> {
                                    viewModel.openPlaylistId.value = null
                                    viewModel.playlistFromHome.value = false
                                }
                                Tab.Download -> Unit
                            }
                            viewModel.tab.value = picked
                        },
                    )
                }
            },
        ) { padding ->
            // The tabs sit side by side: a swipe left or right moves to the
            // next one, and tapping a tab in the bar slides there too.
            // Lists scroll under the mini player and the tabs, fading out
            // behind them, and keep that much room at their end.
            val bottomPad = padding.calculateBottomPadding()
            Box(Modifier.fillMaxSize()) {
            val topPad = padding.calculateTopPadding()
            androidx.compose.runtime.CompositionLocalProvider(
                io.github.maelmbange.thighhigh.ui.LocalBottomPad provides bottomPad,
                io.github.maelmbange.thighhigh.ui.LocalTopPad provides topPad,
            ) {
            HorizontalPager(
                pagerState,
                key = { Tab.entries[it] },
            ) { page ->
              val tab = Tab.entries[page]
              // Pages below the bar keep clear of it; the playlists and the
              // home views place themselves (their details draw their own bar).
              val pagePad = if (tab == Tab.Download || (tab == Tab.Library && !granted)) topPad else 0.dp
              Box(Modifier.fillMaxSize().padding(top = pagePad)) {
                when (tab) {
                    Tab.Library -> if (granted) {
                      BackHandler(enabled = homeView != HomeView.Home && pagerState.currentPage == Tab.Library.ordinal) {
                          viewModel.homeView.value = HomeView.Home
                      }
                      AnimatedContent(
                          homeView,
                          transitionSpec = {
                              val forward = targetState != HomeView.Home
                              val spec = tween<IntOffset>(320)
                              if (forward) {
                                  (slideInHorizontally(spec) { it } + fadeIn(tween(220))) togetherWith
                                      (slideOutHorizontally(spec) { -it / 4 } + fadeOut(tween(220)))
                              } else {
                                  (slideInHorizontally(spec) { -it / 4 } + fadeIn(tween(220))) togetherWith
                                      (slideOutHorizontally(spec) { it } + fadeOut(tween(220)))
                              }
                          },
                          label = "home",
                      ) { view ->
                      Box(Modifier.fillMaxSize().padding(top = if (view == HomeView.Favorites) 0.dp else topPad)) {
                      when (view) {
                      HomeView.Home -> HomeScreen(
                          favoritesCount = remember(favorites, tracks) { favorites.tracks(tracks.orEmpty()).size },
                          libraryCount = tracks?.size,
                          recent = recent,
                          playlists = playlists,
                          inLibrary = remember(tracks) { tracks.orEmpty().mapTo(HashSet()) { it.id } },
                          currentId = playback.currentId,
                          isPlaying = playback.isPlaying,
                          onOpenFavorites = { viewModel.homeView.value = HomeView.Favorites },
                          onOpenAll = { viewModel.homeView.value = HomeView.All },
                          onPlayRecent = { viewModel.playList(recent, it, RECENT) },
                          onTrackLongClick = { actionTrack = it to null },
                          onOpenPlaylist = {
                              viewModel.openPlaylistId.value = it.id
                              viewModel.playlistFromHome.value = true
                              viewModel.tab.value = Tab.Playlists
                          },
                          onCreatePlaylist = { viewModel.createPlaylist(it) },
                          onDeletePlaylist = viewModel::deletePlaylist,
                          allCoverIds = remember(tracks, recent) {
                              (recent.map { it.id } + tracks.orEmpty().map { it.id }).distinct().take(4)
                          },
                          onStartJam = {
                              viewModel.castOpen.value = true
                              viewModel.cast.prepareJam()
                          },
                      )
                      HomeView.Favorites -> PlaylistDetail(
                          favorites,
                          tracks = remember(favorites, tracks) { favorites.tracks(tracks.orEmpty()) },
                          library = tracks.orEmpty(),
                          currentId = playback.currentId,
                          isPlaying = playback.isPlaying,
                          onBack = { viewModel.homeView.value = HomeView.Home },
                          onPlay = { list, track -> viewModel.playList(list, track, "playlist:${favorites.id}") },
                          onShuffle = { viewModel.shufflePlay(it, "playlist:${favorites.id}") },
                          onTrackLongClick = { actionTrack = it to null },
                          onRemove = { viewModel.removeFromPlaylist(favorites, it) },
                          onRename = {},
                          onDelete = {},
                          onAddTracks = { viewModel.addTracks(favorites, it) },
                          title = stringResource(R.string.favorites),
                          editable = false,
                          empty = stringResource(R.string.favorites_empty),
                          icon = { FavoritesHero() },
                      )
                      HomeView.All -> LibraryScreen(
                            tracks = visibleTracks,
                            currentId = playback.currentId,
                            isPlaying = playback.isPlaying,
                            filter = filter,
                            genreScan = genreScan,
                            refreshing = refreshing,
                            onRefresh = viewModel::pullRefresh,
                            onTrackClick = viewModel::play,
                            onTrackLongClick = { actionTrack = it to null },
                            onDelete = { track ->
                                viewModel.delete(track)?.let {
                                    deleteLauncher.launch(IntentSenderRequest.Builder(it).build())
                                }
                            },
                            onClearFilter = { viewModel.filter.value = null },
                            library = tracks,
                            onPickFilter = { viewModel.filter.value = it },
                            query = query,
                            onQueryChange = { viewModel.query.value = it },
                            onShufflePlay = viewModel::shufflePlay,
                        )
                      }
                      }
                      }

                    } else {
                        PermissionScreen(onGrant = { launcher.launch(REQUESTED_PERMISSIONS) })
                    }
                    Tab.Playlists -> {
                        BackHandler(enabled = openPlaylistId != null && pagerState.currentPage == Tab.Playlists.ordinal) {
                            // Opened from the home screen: back goes back there, not to the grid.
                            if (viewModel.playlistFromHome.value) viewModel.tab.value = Tab.Library
                            else viewModel.openPlaylistId.value = null
                        }
                        PlaylistsScreen(
                            playlists = arrangedPlaylists,
                            library = tracks.orEmpty(),
                            openId = openPlaylistId,
                            currentId = playback.currentId,
                            isPlaying = playback.isPlaying,
                            onOpen = {
                                // The back arrow of a playlist opened from the home screen goes back there too.
                                if (it == null && viewModel.playlistFromHome.value) {
                                    viewModel.tab.value = Tab.Library
                                } else {
                                    viewModel.openPlaylistId.value = it
                                    viewModel.playlistFromHome.value = false
                                }
                            },
                            onCreate = { viewModel.createPlaylist(it) },
                            onPlay = { p, list, track -> viewModel.playList(list, track, "playlist:${p.id}") },
                            onShuffle = { p, list -> viewModel.shufflePlay(list, "playlist:${p.id}") },
                            onTrackLongClick = { p, track -> actionTrack = track to p },
                            onRemove = viewModel::removeFromPlaylist,
                            onRename = viewModel::renamePlaylist,
                            onDelete = viewModel::deletePlaylist,
                            onAddTracks = viewModel::addTracks,
                            onArrange = viewModel::arrangePlaylists,
                            onSendPlaylist = { p, list -> share.pick(io.github.maelmbange.thighhigh.share.SendRequest(list, playlist = p.name)) },
                        )
                    }
                    Tab.Download -> DownloadScreen(
                        jobs = jobs,
                        onDownload = viewModel.downloader::start,
                        onCancel = viewModel.downloader::cancel,
                        onDismiss = viewModel.downloader::dismiss,
                        ytdlp = ytdlp,
                        onUpdateYtDlp = viewModel.downloader::update,
                        onDownloadAnyway = viewModel.downloader::downloadAnyway,
                        onKeepBoth = viewModel.downloader::keepBoth,
                        onReplaceOld = { job ->
                            viewModel.replaceOld(job)?.let {
                                deleteLauncher.launch(IntentSenderRequest.Builder(it).build())
                            }
                        },
                    )
                }
              }
            }
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(bottomPad + 32.dp)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, 0.45f to MaterialTheme.colorScheme.background)),
            )
            // Sending by swipe and receiving: a snackbar above the mini player, never modal.
            AnimatedVisibility(
                visible = shareSnack != null,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomPad + 8.dp),
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut(),
            ) {
                var last by remember { mutableStateOf<io.github.maelmbange.thighhigh.share.ShareSnack?>(null) }
                shareSnack?.let { last = it }
                last?.let { snack ->
                    io.github.maelmbange.thighhigh.ui.ShareSnackbar(snack, onAction = { action ->
                        when (action) {
                            io.github.maelmbange.thighhigh.share.ShareSnack.Action.CancelSend -> share.cancelQuickSend()
                            io.github.maelmbange.thighhigh.share.ShareSnack.Action.CancelReceive -> share.cancelReceive()
                            io.github.maelmbange.thighhigh.share.ShareSnack.Action.See -> share.seeReceived()
                        }
                    })
                }
            }
            }
            }
        }

        }

        // Selection mode: its own bar over the page's, and "Envoyer vers… (N)".
        if (selection.active) {
            BackHandler { selection.clear() }
            Box(Modifier.fillMaxSize()) {
                io.github.maelmbange.thighhigh.ui.SelectionBar(selection)
                io.github.maelmbange.thighhigh.ui.SelectionSendButton(
                    selection.ids.size,
                    Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 24.dp),
                ) {
                    share.pick(io.github.maelmbange.thighhigh.share.SendRequest(selection.tracks(), selection = true))
                    selection.clear()
                }
            }
        }

        if (filterSheetOpen) {
            FilterSheet(
                tracks = tracks.orEmpty(),
                current = filter,
                onPick = { viewModel.filter.value = it },
                onDismiss = { filterSheetOpen = false },
            )
        }

        actionTrack?.let { (track, from) ->
            TrackActionsSheet(
                track = track,
                playlists = playlists,
                fromPlaylist = from,
                favorite = track.id in favorites.trackIds,
                onToggleFavorite = { viewModel.toggleFavorite(track) },
                onPlayNext = { viewModel.playNext(track) },
                onAddToQueue = { viewModel.addToQueue(track) },
                onAddToPlaylist = { viewModel.addToPlaylist(it, track) },
                onCreatePlaylist = { viewModel.createPlaylist(it, with = track) },
                onRemoveFromPlaylist = { from?.let { viewModel.removeFromPlaylist(it, track) } },
                onUseAsTheme = { viewModel.useAsTheme(track) },
                nowPlaying = current?.title?.takeIf { current.id != track.id },
                onSend = { share.pick(io.github.maelmbange.thighhigh.share.SendRequest(listOf(track))) },
                onDismiss = { actionTrack = null },
            )
        }

        // The full-screen player slides over the tabs; minimizing it (top-left
        // button or Back) only hides it, the music keeps playing.
        // Opening rises with a soft spring; minimizing sinks it toward the
        // mini player, shrinking and fading a little on the way.
        AnimatedVisibility(
            visible = playerOpen && current != null,
            enter = slideInVertically(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)) { it } +
                fadeIn(tween(200)),
            exit = slideOutVertically(tween(340, easing = FastOutSlowInEasing)) { it } +
                scaleOut(tween(340), targetScale = 0.92f, transformOrigin = TransformOrigin(0.5f, 1f)) +
                fadeOut(tween(340, delayMillis = 60)),
        ) {
            current?.let { track ->
                BackHandler { viewModel.playerOpen.value = false }
                PlayerScreen(
                    track = track,
                    playback = playback,
                    cover = cover,
                    positionMs = viewModel::positionMs,
                    onMinimize = { viewModel.playerOpen.value = false },
                    onTogglePlay = viewModel::togglePlayPause,
                    onNext = { viewModel.next() },
                    onPrevious = { viewModel.skipPrevious() },
                    onSkipPrevious = { viewModel.skipPrevious() },
                    onCycleRepeat = viewModel::cycleRepeat,
                    onToggleShuffle = viewModel::toggleShuffle,
                    onSeek = { viewModel.seekTo(it) },
                    upNext = upNext,
                    history = history,
                    neighbors = neighbors,
                    trackOf = { id -> tracks?.firstOrNull { it.id == id } },
                    onPlayQueued = viewModel::playQueued,
                    onRemoveQueued = viewModel::removeQueued,
                    lyrics = lyrics,
                    onLyricsShown = { viewModel.lyricsShown.value = it },
                    onRetryLyrics = viewModel::retryLyrics,
                    pulseSource = pulseSource,
                    isFavorite = { id -> id in favorites.trackIds },
                    onToggleFavorite = viewModel::toggleFavorite,
                )
            }
        }

        // The broadcast screen slides over everything, the player included.
        CastOverlay(viewModel, castOpen, castUi, castNotice, hasTrack = current != null, pulseSource = pulseSource, now = current, nowCover = cover.bitmap.takeIf { current != null && cover.trackId == current.id })

        // Settings is a full page sliding in from the right, over everything.
        AnimatedVisibility(
            visible = settingsOpen,
            enter = slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(200)),
            exit = slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(260)),
        ) {
            BackHandler { settingsOpen = false }
            val seekStyle by viewModel.seekStyle.collectAsStateWithLifecycle()
            val themeFixed by viewModel.themeFixed.collectAsStateWithLifecycle()
            val themeTrack by viewModel.themeTrack.collectAsStateWithLifecycle()
            val backdrop by viewModel.backdrop.collectAsStateWithLifecycle()
            SettingsScreen(
                pulseSource = pulseSource,
                onPulseSource = viewModel::setPulseSource,
                seekStyle = seekStyle,
                onSeekStyle = viewModel::setSeekStyle,
                themeFixed = themeFixed,
                themeTrack = themeTrack,
                onThemeFixed = viewModel::setThemeFixed,
                backdrop = backdrop,
                onBackdrop = viewModel::setBackdrop,
                deviceName = viewModel.cast.deviceName,
                onBack = { settingsOpen = false },
                onUiStyle = viewModel::setUiStyle,
                onPaperGrain = viewModel::setPaperGrain,
                onBrushStrength = viewModel::setBrushStrength,
                onUiMode = viewModel::setUiMode,
                pairedDevices = shareDevices.size,
                onOpenDevices = { devicesOpen = true },
            )
        }

        // Paramètres › Appareils, sliding in over the settings.
        AnimatedVisibility(
            visible = settingsOpen && devicesOpen,
            enter = slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(200)),
            exit = slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(260)),
        ) {
            BackHandler { devicesOpen = false }
            io.github.maelmbange.thighhigh.ui.DevicesPage(
                receiving = receiving,
                devices = shareDevices,
                nearby = nearby,
                defaultId = defaultDevice,
                onReceiving = share::setReceiving,
                onShowCode = share::openPairing,
                onAutoAccept = share::setAutoAccept,
                onDefault = { share.setDefault(if (it.shortId == defaultDevice) null else it.shortId) },
                onForget = share::forget,
                onPair = share::pairWays,
                onBack = { devicesOpen = false },
            )
        }

        // Sharing: sending, pairing mode, requests and transfers from other devices.
        sendUi?.let { ui ->
            io.github.maelmbange.thighhigh.ui.SendSheet(
                ui = ui,
                devices = remember(nearby, shareDevices) { share.pairedNearby(nearby, shareDevices) },
                defaultId = defaultDevice,
                onPick = share::sendTo,
                onOpenDevices = {
                    share.cancelSend()
                    settingsOpen = true
                    devicesOpen = true
                },
                onDismiss = share::cancelSend,
            )
        }
        pairUi?.let { ui ->
            io.github.maelmbange.thighhigh.ui.PairSheet(
                ui = ui,
                onRequest = share::requestPairing,
                onHaveCode = share::pairWithCode,
                onConfirm = share::confirmPairing,
                onSubmitCode = share::submitPairCode,
                onDismiss = share::cancelPair,
            )
        }
        pairRequest?.let { ask ->
            io.github.maelmbange.thighhigh.ui.PairRequestDialog(ask) { accept -> share.answer(ask.id, accept, false) }
        }
        receiveUi?.let { ui ->
            io.github.maelmbange.thighhigh.ui.ReceiveSheet(
                ui = ui,
                onCancel = share::cancelReceive,
                onClose = share::dismissReceive,
                onSeePlaylist = { id ->
                    share.dismissReceive()
                    settingsOpen = false
                    viewModel.playerOpen.value = false
                    viewModel.openPlaylistId.value = id
                    viewModel.playlistFromHome.value = false
                    viewModel.tab.value = Tab.Playlists
                },
            )
        }
        pairingUi?.let { io.github.maelmbange.thighhigh.ui.PairingDialog(it, share.deviceName, onCancel = share::closePairing) }
        sharePrompt?.let { offer ->
            io.github.maelmbange.thighhigh.ui.RequestDialog(offer) { accept, always -> share.answer(offer.id, accept, always) }
        }
        relayPrompt?.let { ask ->
            io.github.maelmbange.thighhigh.ui.RelayDialog(ask) { accept, always -> share.answer(ask.id, accept, always) }
        }
    }

    @Composable
    private fun CastOverlay(
        viewModel: LibraryViewModel,
        open: Boolean,
        ui: io.github.maelmbange.thighhigh.cast.CastUi,
        notice: io.github.maelmbange.thighhigh.cast.CastNotice?,
        hasTrack: Boolean,
        pulseSource: io.github.maelmbange.thighhigh.playback.PulseSource,
        now: Track? = null,
        nowCover: android.graphics.Bitmap? = null,
    ) {
        val cast = viewModel.cast
        val radios by cast.radioOptions.collectAsStateWithLifecycle()
        val library = viewModel.tracks.collectAsStateWithLifecycle().value.orEmpty()
        AnimatedVisibility(
            visible = open,
            enter = slideInVertically(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(300, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(300)),
        ) {
            val close = {
                viewModel.castOpen.value = false
                cast.clearNotice()
                // Searching stops with the screen; a broadcast or listening goes on.
                cast.stopBrowsing()
                cast.cancelBroadcast()
            }
            BackHandler {
                when (ui) {
                    is io.github.maelmbange.thighhigh.cast.CastUi.ReadyToBroadcast -> cast.cancelBroadcast()
                    is io.github.maelmbange.thighhigh.cast.CastUi.Browsing -> cast.stopBrowsing()
                    // Only "Arrêter l'écoute" or "Changer de canal" leave it.
                    is io.github.maelmbange.thighhigh.cast.CastUi.Listening -> Unit
                    else -> close()
                }
            }
            CastScreen(
                ui = ui,
                notice = notice,
                hasTrack = hasTrack,
                heardMs = cast::heardMs,
                onClose = close,
                onBroadcast = { cast.clearNotice(); cast.prepareBroadcast() },
                onStartBroadcast = { cast.clearNotice(); viewModel.startBroadcast() },
                onCancelBroadcast = cast::cancelBroadcast,
                onListen = { cast.clearNotice(); cast.startBrowsing() },
                onSetOpen = cast::setOpen,
                onForgetPaired = cast::forgetPaired,
                onForgetAllPaired = cast::forgetAllPaired,
                onStopBroadcast = cast::stopBroadcast,
                onConnect = { cast.clearNotice(); cast.connect(it) },
                onSubmitCode = { cast.clearNotice(); cast.submitCode(it) },
                onCancel = cast::cancelConnecting,
                onStopListening = cast::stopListening,
                onSwitchChannel = { cast.clearNotice(); cast.switchChannel() },
                onBack = cast::stopBrowsing,
                pulseSource = pulseSource,
                radios = radios,
                onSetRadio = cast::setRadio,
                onTune = { cast.clearNotice(); cast.tune(it) },
                onJam = { cast.clearNotice(); cast.prepareJam() },
                library = library,
                onJamAdd = { cast.clearNotice(); cast.jamAdd(it) },
                onJamRemove = cast::jamRemove,
                onJamSkip = cast::jamSkip,
                onJamPause = cast::jamTogglePause,
                deviceName = cast.deviceName,
                now = now,
                nowCover = nowCover,
            )
        }
    }

    companion object {
        /** Sent by the media notification and the lock screen. */
        const val ACTION_OPEN_PLAYER = "io.github.maelmbange.thighhigh.OPEN_PLAYER"


        private val AUDIO_PERMISSION =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_AUDIO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }

        /** Notifications show the playback controls on Android 13+. */
        private val REQUESTED_PERMISSIONS =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                arrayOf(AUDIO_PERMISSION, Manifest.permission.POST_NOTIFICATIONS)
            } else {
                arrayOf(AUDIO_PERMISSION)
            }
    }
}
