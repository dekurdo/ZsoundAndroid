package app.zsound.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.zsound.android.model.CollectionKind
import app.zsound.android.model.PlaySource
import app.zsound.android.model.formatStorageBytes
import app.zsound.android.ui.components.ArtistPickerBottomSheet
import app.zsound.android.ui.components.CreatePlaylistDialog
import app.zsound.android.ui.components.FloatingGlassTabBar
import app.zsound.android.ui.components.FloatingMiniPlayer
import app.zsound.android.ui.components.ListeningStatsScreen
import app.zsound.android.ui.components.ProfileDrawer
import app.zsound.android.ui.components.OfflineModeBanner
import app.zsound.android.ui.components.OfflineUiSnapshot
import app.zsound.android.ui.components.PlaylistTransferSheet
import app.zsound.android.ui.components.ToastBanner
import app.zsound.android.ui.components.TrackActionsBottomSheet
import app.zsound.android.ui.screens.ArtistDetailScreen
import app.zsound.android.ui.screens.CollectionDetailScreen
import app.zsound.android.ui.screens.FullPlayerScreen
import app.zsound.android.ui.screens.HomeScreen
import app.zsound.android.ui.screens.LibraryScreen
import app.zsound.android.ui.screens.LocalTracksDetailScreen
import app.zsound.android.ui.screens.MixDetailScreen
import app.zsound.android.ui.screens.MoodDetailScreen
import app.zsound.android.ui.screens.ReleaseRadarScreen
import app.zsound.android.ui.screens.SearchScreen
import app.zsound.android.ui.screens.SettingsScreen
import app.zsound.android.ui.theme.GlassBackdrop
import app.zsound.android.ui.theme.LocalGlassBackdrop
import app.zsound.android.ui.theme.ZSPalette
import app.zsound.android.ui.theme.recordGlassBackdrop
import app.zsound.android.ui.viewmodel.NavDestination
import app.zsound.android.ui.viewmodel.RootTab
import app.zsound.android.ui.viewmodel.ZsoundViewModel

class MainActivity : ComponentActivity() {
    private val vm: ZsoundViewModel by viewModels()

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional notification controls permission */ }

    private val backupImportLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.importBackupFromUri(this, uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        // Run at the screen's highest refresh rate (120 Hz where available) at the current resolution.
        @Suppress("DEPRECATION")
        val screen = windowManager.defaultDisplay
        screen.supportedModes
            .filter { it.physicalWidth == screen.mode.physicalWidth && it.physicalHeight == screen.mode.physicalHeight }
            .maxByOrNull { it.refreshRate }
            ?.let { best -> window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId } }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        vm.account.handleCallback(intent?.data)

        setContent {
            ZsoundAppRoot(
                vm = vm,
                onPickBackupFile = {
                    backupImportLauncher.launch(arrayOf("*/*"))
                }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        vm.account.handleCallback(intent.data)
    }

    override fun onStart() {
        super.onStart()
        // Back in the foreground: light, silent sync when signed in.
        vm.account.scheduleSync(1_000L)
    }
}

@Composable
private fun ZsoundAppRoot(
    vm: ZsoundViewModel,
    onPickBackupFile: () -> Unit
) {
    val prefs by vm.prefsState.collectAsState()
    val library by vm.libraryState.collectAsState()
    val playerState by vm.playerState.collectAsState()
    val outputDevice by vm.outputDevice.collectAsState()
    val availableOutputs by vm.availableOutputs.collectAsState()
    val selectedTab by vm.selectedTab.collectAsState()
    val tabStacks by vm.tabStacks.collectAsState()
    val fullPlayerOpen by vm.fullPlayerOpen.collectAsState()
    val homeState by vm.homeState.collectAsState()
    val searchState by vm.searchState.collectAsState()
    val libraryFilter by vm.libraryFilter.collectAsState()
    val updateState by vm.updateState.collectAsState()
    val offlineEntries by vm.offlineEntries.collectAsState()
    val offlineProgress by vm.offlineProgress.collectAsState()
    val offlineBytes by vm.offlineBytes.collectAsState()
    val pendingRedownloads by vm.pendingRedownloadTracks.collectAsState()
    val context = LocalContext.current
    val artistPicker by vm.artistPicker.collectAsState()
    val trackActionTarget by vm.trackActionTarget.collectAsState()
    val showPlaylistCreator by vm.showCreatePlaylistModal.collectAsState()
    val lyrics by vm.lyrics.collectAsState()
    val lyricsLoading by vm.lyricsLoading.collectAsState()
    val releaseRadarState by vm.releaseRadarState.collectAsState()
    val importState by vm.importState.collectAsState()
    val accountState by vm.accountState.collectAsState()
    val profileDrawerOpen by vm.profileDrawerOpen.collectAsState()

    val palette = ZSPalette.forMode(prefs.themeMode)
    val likedIds = library.likes.mapTo(HashSet()) { it.id }
    val offlineTracks = remember(offlineEntries) { offlineEntries.map { it.track } }
    val offlineUi = remember(offlineEntries, offlineProgress) {
        val covers = buildMap {
            offlineEntries.forEach { entry ->
                vm.offline.getLocalCoverFile(entry.track.id)?.let { file ->
                    put(entry.track.id, file)
                }
            }
        }
        OfflineUiSnapshot(
            downloadedIds = offlineEntries.mapTo(HashSet()) { it.track.id },
            progressMap = offlineProgress,
            coverFiles = covers
        )
    }
    val currentDest = tabStacks[selectedTab].orEmpty().lastOrNull()

    BackHandler(enabled = fullPlayerOpen || currentDest != null) {
        when {
            fullPlayerOpen -> vm.closeFullPlayer()
            else -> vm.popDestination()
        }
    }
    BackHandler(enabled = profileDrawerOpen) { vm.setProfileDrawerOpen(false) }

    // Dock = 8 margin + 62 tab bar (+ 9 gap + 62 mini player), then 16 of air under the last row.
    val navigationInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomClearance = navigationInset + (if (playerState.current != null) 157.dp else 86.dp)
    val backdropLayer = rememberGraphicsLayer()
    val glassBackdrop = remember(backdropLayer, palette.bg) { GlassBackdrop(backdropLayer, palette.bg) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                if (palette.isAmoled) {
                    Brush.verticalGradient(listOf(palette.bg, palette.bg))
                } else {
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF0E1B3D), palette.bg, palette.bg)
                    )
                }
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .recordGlassBackdrop(backdropLayer)
                .statusBarsPadding()
        ) {
            if (prefs.offlineMode) {
                OfflineModeBanner(
                    downloadedCount = offlineEntries.size,
                    palette = palette,
                    onOpenDownloads = { vm.openDownloads() },
                    onDisable = { vm.setOfflineMode(false) }
                )
            }
            Box(modifier = Modifier.weight(1f)) {
            if (currentDest != null) {
                when (currentDest) {
                    is NavDestination.CollectionDetail -> CollectionDetailScreen(
                        item = currentDest.item,
                        isSaved = vm.repo.isSaved(currentDest.item.id),
                        likedIds = likedIds,
                        librarySaved = library.saved,
                        radarMatch = vm.radarItemFor(currentDest.item.id),
                        currentTrackId = playerState.current?.id,
                        offlineUi = offlineUi,
                        bottomPadding = bottomClearance,
                        palette = palette,
                        onBack = { vm.popDestination() },
                        onToggleSave = { vm.repo.toggleSave(it) },
                        onDownloadTrack = { vm.downloadTrack(it) },
                        onCancelDownload = { vm.cancelDownload(it) },
                        onDeleteDownload = { vm.deleteOfflineTrack(it) },
                        onDownloadBatch = { vm.downloadBatch(it) },
                        onPlayTracks = { list, idx, src, shuf ->
                            vm.player.playList(list, idx, PlaySource(src, CollectionKind.PLAYLIST, currentDest.item.id), shuf)
                        },
                        onTrackMore = { vm.openTrackActions(it) },
                        onOpenArtistCredit = { vm.openArtistCredit(it) }
                    )
                    is NavDestination.ArtistDetail -> ArtistDetailScreen(
                        artistId = currentDest.artistId,
                        initialName = currentDest.name,
                        isSaved = vm.repo.isSaved(currentDest.artistId),
                        listenCount = vm.repo.artistListenCount(currentDest.name, currentDest.artistId),
                        likedIds = likedIds,
                        libraryTracks = remember(library.likes, library.recents) { library.likes + library.recents },
                        currentTrackId = playerState.current?.id,
                        offlineUi = offlineUi,
                        bottomPadding = bottomClearance,
                        palette = palette,
                        onBack = { vm.popDestination() },
                        onToggleSave = { vm.repo.toggleSave(it) },
                        onDownloadTrack = { vm.downloadTrack(it) },
                        onCancelDownload = { vm.cancelDownload(it) },
                        onDeleteDownload = { vm.deleteOfflineTrack(it) },
                        onPlayTracks = { list, idx, src, shuf ->
                            vm.player.playList(list, idx, PlaySource(src, CollectionKind.ARTIST, currentDest.artistId), shuf)
                        },
                        onStartArtistMix = { seed, combined, title ->
                            if (combined.size >= 6) {
                                vm.player.playList(combined, 0, PlaySource(title, CollectionKind.MIX, currentDest.artistId), true)
                            } else {
                                vm.player.playMix(seed, title)
                            }
                        },
                        onTrackMore = { vm.openTrackActions(it) },
                        onOpenCollection = { vm.openCollection(it) },
                        onOpenArtistCredit = { vm.openArtistCredit(it) }
                    )
                    NavDestination.ReleaseRadar -> ReleaseRadarScreen(
                        radarState = releaseRadarState,
                        savedIds = library.saved.mapTo(HashSet()) { it.id },
                        bottomPadding = bottomClearance,
                        palette = palette,
                        onBack = { vm.popDestination() },
                        onRefresh = { vm.refreshReleaseRadar(force = true) },
                        onPlayCollection = { vm.playCollectionById(it) },
                        onToggleSave = { vm.repo.toggleSave(it) },
                        onOpenCollection = { vm.openCollection(it) },
                        onOpenArtist = { id, name -> vm.openArtist(id, name) }
                    )
                    NavDestination.LikedTracksDetail -> LocalTracksDetailScreen(
                        title = "Titres likés",
                        subtitle = "${library.likes.size} titre${if (library.likes.size > 1) "s" else ""}",
                        tracks = library.likes,
                        likedIds = likedIds,
                        currentTrackId = playerState.current?.id,
                        offlineUi = offlineUi,
                        bottomPadding = bottomClearance,
                        palette = palette,
                        onBack = { vm.popDestination() },
                        onDownloadTrack = { vm.downloadTrack(it) },
                        onCancelDownload = { vm.cancelDownload(it) },
                        onDeleteDownload = { vm.deleteOfflineTrack(it) },
                        onDownloadBatch = { vm.downloadBatch(it) },
                        onPlayTracks = { list, idx, src, shuf ->
                            vm.player.playList(list, idx, PlaySource(src, CollectionKind.LIKED), shuf)
                        },
                        onTrackMore = { vm.openTrackActions(it) }
                    )
                    NavDestination.RecentsDetail -> LocalTracksDetailScreen(
                        title = "Récents",
                        subtitle = "${library.recents.size} titre${if (library.recents.size > 1) "s" else ""}",
                        tracks = library.recents,
                        likedIds = likedIds,
                        currentTrackId = playerState.current?.id,
                        offlineUi = offlineUi,
                        bottomPadding = bottomClearance,
                        palette = palette,
                        onBack = { vm.popDestination() },
                        onDownloadTrack = { vm.downloadTrack(it) },
                        onCancelDownload = { vm.cancelDownload(it) },
                        onDeleteDownload = { vm.deleteOfflineTrack(it) },
                        onDownloadBatch = { vm.downloadBatch(it) },
                        onPlayTracks = { list, idx, src, shuf ->
                            vm.player.playList(list, idx, PlaySource(src, CollectionKind.RECENT), shuf)
                        },
                        onTrackMore = { vm.openTrackActions(it) }
                    )
                    NavDestination.ListeningStats -> ListeningStatsScreen(
                        playLog = library.playLog,
                        palette = palette,
                        bottomPadding = bottomClearance,
                        onBack = { vm.popDestination() }
                    )
                    NavDestination.DownloadsDetail -> LocalTracksDetailScreen(
                        title = "Téléchargements",
                        subtitle = "${offlineTracks.size} titre${if (offlineTracks.size > 1) "s" else ""} · ${formatStorageBytes(offlineBytes)}",
                        tracks = offlineTracks,
                        likedIds = likedIds,
                        currentTrackId = playerState.current?.id,
                        offlineUi = offlineUi,
                        isDownloadsScreen = true,
                        bottomPadding = bottomClearance,
                        palette = palette,
                        onBack = { vm.popDestination() },
                        onDownloadTrack = { vm.downloadTrack(it) },
                        onCancelDownload = { vm.cancelDownload(it) },
                        onDeleteDownload = { vm.deleteOfflineTrack(it) },
                        onDownloadBatch = { vm.downloadBatch(it) },
                        onDeleteAllDownloads = { vm.deleteAllOffline() },
                        onPlayTracks = { list, idx, src, shuf ->
                            vm.player.playList(list, idx, PlaySource(src, CollectionKind.DOWNLOADS, "downloads"), shuf)
                        },
                        onTrackMore = { vm.openTrackActions(it) }
                    )
                    is NavDestination.LocalPlaylistDetail -> {
                        val pl = library.playlists.firstOrNull { it.id == currentDest.playlistId }
                        LocalTracksDetailScreen(
                            title = pl?.title ?: "Playlist",
                            subtitle = "${pl?.tracks?.size ?: 0} titres",
                            tracks = pl?.tracks.orEmpty(),
                            likedIds = likedIds,
                            currentTrackId = playerState.current?.id,
                            offlineUi = offlineUi,
                            bottomPadding = bottomClearance,
                            palette = palette,
                            onBack = { vm.popDestination() },
                            onDownloadTrack = { vm.downloadTrack(it) },
                            onCancelDownload = { vm.cancelDownload(it) },
                            onDeleteDownload = { vm.deleteOfflineTrack(it) },
                            onDownloadBatch = { vm.downloadBatch(it) },
                            onPlayTracks = { list, idx, src, shuf ->
                                vm.player.playList(list, idx, PlaySource(src, CollectionKind.LOCAL, currentDest.playlistId), shuf)
                            },
                            onTrackMore = { vm.openTrackActions(it) }
                        )
                    }
                    is NavDestination.MixDetail -> MixDetailScreen(
                        mix = currentDest.mix,
                        library = library,
                        likedIds = likedIds,
                        currentTrackId = playerState.current?.id,
                        offlineUi = offlineUi,
                        bottomPadding = bottomClearance,
                        palette = palette,
                        onBack = { vm.popDestination() },
                        onDownloadTrack = { vm.downloadTrack(it) },
                        onCancelDownload = { vm.cancelDownload(it) },
                        onDeleteDownload = { vm.deleteOfflineTrack(it) },
                        onDownloadBatch = { vm.downloadBatch(it) },
                        onPlayTracks = { list, idx, src, shuf ->
                            vm.player.playList(list, idx, PlaySource(src, CollectionKind.MIX, currentDest.mix.id), shuf)
                        },
                        onTrackMore = { vm.openTrackActions(it) }
                    )
                    is NavDestination.MoodDetail -> MoodDetailScreen(
                        mood = currentDest.mood,
                        currentTrackId = playerState.current?.id,
                        offlineUi = offlineUi,
                        bottomPadding = bottomClearance,
                        palette = palette,
                        onBack = { vm.popDestination() },
                        onPlayTrack = { track, list, src ->
                            val idx = list.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                            vm.player.playList(list.ifEmpty { listOf(track) }, idx, PlaySource(src, CollectionKind.MOOD))
                        },
                        onOpenCollection = { vm.openCollection(it) }
                    )
                }
            } else {
                when (selectedTab) {
                    RootTab.HOME -> HomeScreen(
                        homeState = homeState,
                        library = library,
                        zsMixes = vm.repo.zsMixes(),
                        releaseRadarState = releaseRadarState,
                        currentTrackId = playerState.current?.id,
                        offlineMode = prefs.offlineMode,
                        offlineTracks = offlineTracks,
                        offlineUi = offlineUi,
                        bottomPadding = bottomClearance,
                        palette = palette,
                        accountSession = accountState.session,
                        onOpenProfile = { vm.setProfileDrawerOpen(true) },
                        onRefresh = { vm.loadHome(forceRefresh = true) },
                        onDisableOffline = { vm.setOfflineMode(false) },
                        onOpenDownloads = { vm.openDownloads() },
                        onOpenReleaseRadar = { vm.pushDestination(NavDestination.ReleaseRadar) },
                        onPlayTrack = { track, list, src ->
                            val idx = list.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                            vm.player.playList(list.ifEmpty { listOf(track) }, idx, PlaySource(src, CollectionKind.SHELF))
                        },
                        onOpenCollection = { vm.openCollection(it) },
                        onOpenMix = { vm.pushDestination(NavDestination.MixDetail(it)) },
                        onPlayMix = { vm.player.playMix(it.seed, it.title) }
                    )
                    RootTab.SEARCH -> SearchScreen(
                        searchState = searchState,
                        recentHistory = library.recentSearchItems,
                        likedIds = likedIds,
                        currentTrackId = playerState.current?.id,
                        offlineMode = prefs.offlineMode,
                        offlineUi = offlineUi,
                        bottomPadding = bottomClearance,
                        palette = palette,
                        onQueryChange = { vm.updateSearchQuery(it) },
                        onFocusChange = { vm.onSearchFocusChanged(it) },
                        onSubmit = { vm.submitSearch(it) },
                        onCancel = { vm.cancelSearch() },
                        onFilterChange = { vm.setSearchFilter(it) },
                        onRemoveRecent = { vm.repo.removeRecentSearchItem(it) },
                        onClearRecent = { vm.repo.clearSearches() },
                        onDownloadTrack = { vm.downloadTrack(it) },
                        onCancelDownload = { vm.cancelDownload(it) },
                        onDeleteDownload = { vm.deleteOfflineTrack(it) },
                        onPlayTrack = { track, list, src, record ->
                            if (record) vm.repo.recordSearchTrack(track)
                            val idx = list.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                            vm.player.playList(list.ifEmpty { listOf(track) }, idx, PlaySource(src, CollectionKind.SEARCH))
                        },
                        onPlayTopHit = { col, songs -> vm.playTopSearchHit(col, songs) },
                        onTrackMore = { vm.openTrackActions(it) },
                        onOpenCollection = { item, fromSearch -> vm.openCollection(item, fromSearch) },
                        onOpenMood = { vm.pushDestination(NavDestination.MoodDetail(it)) }
                    )
                    RootTab.LIBRARY -> LibraryScreen(
                        library = library,
                        filter = libraryFilter,
                        offlineTracks = offlineTracks,
                        offlineBytes = offlineBytes,
                        offlineUi = offlineUi,
                        likedIds = likedIds,
                        currentTrackId = playerState.current?.id,
                        bottomPadding = bottomClearance,
                        palette = palette,
                        onFilterChange = { vm.setLibraryFilter(it) },
                        onCreatePlaylist = { vm.openPlaylistCreator(null) },
                        onImportPlaylist = { vm.openImportSheet() },
                        onOpenDownloads = { vm.pushDestination(NavDestination.DownloadsDetail) },
                        onPlayOfflineTrack = { _, idx ->
                            vm.player.playList(offlineTracks, idx, PlaySource("Téléchargements", CollectionKind.DOWNLOADS, "downloads"))
                        },
                        onDownloadTrack = { vm.downloadTrack(it) },
                        onCancelDownload = { vm.cancelDownload(it) },
                        onDeleteDownload = { vm.deleteOfflineTrack(it) },
                        onTrackMore = { vm.openTrackActions(it) },
                        onOpenLiked = { vm.pushDestination(NavDestination.LikedTracksDetail) },
                        onOpenPlaylist = { vm.pushDestination(NavDestination.LocalPlaylistDetail(it.id)) },
                        onOpenCollection = { vm.openCollection(it) }
                    )
                    RootTab.SETTINGS -> SettingsScreen(
                        prefs = prefs,
                        accountState = accountState,
                        onSignIn = { vm.signInWith(context, it) },
                        onSyncNow = { vm.account.syncNowAsync() },
                        onSignOut = { vm.account.signOut() },
                        updateState = updateState,
                        offlineCount = offlineEntries.size,
                        offlineBytes = offlineBytes,
                        pendingRedownloadCount = pendingRedownloads.size,
                        bottomPadding = bottomClearance,
                        palette = palette,
                        onThemeChange = { vm.setThemeMode(it) },
                        onWifiQualityChange = { vm.setWifiQuality(it) },
                        onCellularQualityChange = { vm.setCellularQuality(it) },
                        onDownloadQualityChange = { vm.setDownloadQuality(it) },
                        onOfflineModeChange = { vm.setOfflineMode(it) },
                        onOpenDownloads = { vm.openDownloads() },
                        onDeleteAllOffline = { vm.deleteAllOffline() },
                        onAudioCacheCapChange = { vm.setAudioCacheMaxMb(it) },
                        onClearAudioCache = { vm.clearAudioCache() },
                        onNormalizeChange = { vm.setNormalizeVolume(it) },
                        onZsEnhancementChange = { vm.setZsQualityEnhancement(it) },
                        onZsProfileChange = { vm.setZsQualityProfile(it) },
                        onAutoplayChange = { vm.setAutoplay(it) },
                        onCrossfadeChange = { vm.setCrossfade(it) },
                        onSpeedChange = { vm.setPlaybackSpeed(it) },
                        onEqEnabledChange = { vm.setEqEnabled(it) },
                        onEqPresetChange = { vm.setEqPreset(it) },
                        onEqBandChange = { idx, gain -> vm.setEqBand(idx, gain) },
                        onBassBoostChange = { vm.setBassBoost(it) },
                        onResetEq = { vm.resetEq() },
                        onFridayRadarNotifChange = { vm.setFridayRadarNotifications(it) },
                        onOpenImportSheet = { vm.openImportSheet() },
                        onExportJson = { vm.exportPlaylistsAndShare(context, asJson = true) },
                        onExportM3u = { vm.exportPlaylistsAndShare(context, asJson = false) },
                        onExportBackup = { vm.exportBackupAndShare(context) },
                        onImportBackup = onPickBackupFile,
                        onRedownloadPending = { vm.redownloadPendingOffline() },
                        onCheckUpdates = { vm.checkForUpdates() },
                        onInstallUpdate = { vm.downloadAndInstallUpdate(context) }
                    )
                }
            }
            }
        }

        CompositionLocalProvider(LocalGlassBackdrop provides glassBackdrop) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ToastBanner(
                    message = playerState.toastMessage,
                    palette = palette,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                val currentTrack = playerState.current
                if (currentTrack != null && !fullPlayerOpen) {
                    FloatingMiniPlayer(
                        track = currentTrack,
                        isPlaying = playerState.isPlaying,
                        isLiked = likedIds.contains(currentTrack.id),
                        clockState = vm.clockState,
                        isOffline = offlineUi.downloadedIds.contains(currentTrack.id),
                        streamMeta = playerState.streamMeta,
                        localCoverFile = offlineUi.coverFiles[currentTrack.id],
                        palette = palette,
                        onOpenFullPlayer = { vm.openFullPlayer() },
                        onToggleLike = { vm.repo.toggleLike(currentTrack) },
                        onTogglePlayPause = { vm.player.togglePlayPause() },
                        onPrevious = { vm.player.previous() },
                        onNext = { vm.player.next(manual = true) }
                    )
                    Spacer(modifier = Modifier.height(9.dp))
                }
                if (!fullPlayerOpen) {
                    FloatingGlassTabBar(
                        selectedTab = selectedTab,
                        palette = palette,
                        onSelectTab = { vm.selectTab(it) }
                    )
                }
            }
        }

        ProfileDrawer(
            open = profileDrawerOpen,
            session = accountState.session,
            palette = palette,
            onClose = { vm.setProfileDrawerOpen(false) },
            onOpenStats = { vm.openFromDrawer(NavDestination.ListeningStats) },
            onOpenRecents = { vm.openFromDrawer(NavDestination.RecentsDetail) },
            onOpenNews = { vm.openFromDrawer(NavDestination.ReleaseRadar) },
            onOpenSettings = { vm.openFromDrawer(null) }
        )

        AnimatedVisibility(
            visible = fullPlayerOpen && playerState.current != null,
            enter = slideInVertically(
                initialOffsetY = { it },
                animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
            ) + fadeIn(),
            exit = slideOutVertically(
                targetOffsetY = { it },
                animationSpec = spring(dampingRatio = 0.90f, stiffness = Spring.StiffnessMedium)
            ) + fadeOut()
        ) {
            val track = playerState.current
            if (track != null) {
                FullPlayerScreen(
                    state = playerState,
                    clockState = vm.clockState,
                    outputDevice = outputDevice,
                    availableOutputs = availableOutputs,
                    isLiked = likedIds.contains(track.id),
                    likedIds = likedIds,
                    offlineUi = offlineUi,
                    lyrics = lyrics,
                    lyricsLoading = lyricsLoading,
                    palette = palette,
                    onClose = { vm.closeFullPlayer() },
                    onArtistsClick = { vm.onFullPlayerArtistsTapped(it) },
                    onToggleLike = { vm.repo.toggleLike(track) },
                    onDownloadTrack = { vm.downloadTrack(it) },
                    onCancelDownload = { vm.cancelDownload(it) },
                    onDeleteDownload = { vm.deleteOfflineTrack(it) },
                    onTogglePlayPause = { vm.player.togglePlayPause() },
                    onPrevious = { vm.player.previous() },
                    onNext = { vm.player.next(manual = true) },
                    onSeek = { vm.player.seekTo(it) },
                    onToggleShuffle = { vm.player.toggleShuffle() },
                    onCycleRepeat = { vm.player.cycleRepeat() },
                    onSetSleepTimer = { vm.player.setSleepTimer(it) },
                    onSleepAtEndOfTrack = { vm.player.sleepAtEndOfTrack() },
                    onOpenOutputSwitcher = { vm.openOutputSwitcher() },
                    onOpenBluetoothSettings = { vm.openBluetoothSettings() },
                    onSelectOutputDevice = { vm.selectOutputDevice(it) },
                    onSelectQueueIndex = { idx -> vm.player.playAt(idx, autoplay = true) },
                    onMoreTrack = { vm.openTrackActions(it) }
                )
            }
        }

        val picker = artistPicker
        if (picker != null) {
            ArtistPickerBottomSheet(
                state = picker,
                palette = palette,
                isArtistFollowed = { id -> !id.isNullOrBlank() && vm.repo.isSaved(id) },
                onToggleFollow = { item -> vm.repo.toggleSave(item) },
                onSelectArtist = { id, name -> vm.openArtist(id, name) },
                onSelectAlbum = { id, title -> vm.openAlbumFromPlayer(id, title) },
                onDismiss = { vm.dismissArtistPicker() }
            )
        }

        val actionTrack = trackActionTarget
        if (actionTrack != null) {
            TrackActionsBottomSheet(
                track = actionTrack,
                isLiked = likedIds.contains(actionTrack.id),
                isDownloaded = offlineUi.downloadedIds.contains(actionTrack.id),
                isDownloading = offlineUi.progressMap.containsKey(actionTrack.id),
                playlists = library.playlists,
                playbackSpeed = prefs.playbackSpeed.toFloat(),
                onSelectSpeed = { vm.setPlaybackSpeed(it) },
                palette = palette,
                streamInfo = playerState.streamMeta
                    ?.takeIf { playerState.current?.id == actionTrack.id }
                    ?.let { meta -> meta.honestBadgeText + if (meta.isCached) " · En cache" else "" },
                onToggleLike = { vm.repo.toggleLike(actionTrack) },
                onDownload = { vm.downloadTrack(actionTrack) },
                onCancelDownload = { vm.cancelDownload(actionTrack.id) },
                onDeleteDownload = { vm.deleteOfflineTrack(actionTrack.id) },
                onPlayNext = { vm.player.playNext(actionTrack) },
                onAddToQueue = { vm.player.addToQueue(actionTrack) },
                onStartMix = { vm.player.playMix(actionTrack, "Mix • ${actionTrack.title}") },
                onAddToPlaylist = { pl -> vm.addTrackToPlaylist(actionTrack, pl) },
                onCreatePlaylist = { vm.openPlaylistCreator(actionTrack) },
                onOpenAlbum = { albumId, albumTitle ->
                    vm.openAlbumFromPlayer(albumId, albumTitle)
                },
                onDismiss = { vm.dismissTrackActions() }
            )
        }

        if (showPlaylistCreator) {
            CreatePlaylistDialog(
                palette = palette,
                onConfirm = { title -> vm.createPlaylist(title) },
                onDismiss = { vm.dismissPlaylistCreator() }
            )
        }

        if (importState.isOpen) {
            PlaylistTransferSheet(
                state = importState,
                palette = palette,
                onStartLinkImport = { vm.startLinkImport(it) },
                onStartFileImport = { name, content -> vm.startFileImport(name, content) },
                onCancelImport = { vm.cancelImport() },
                onResetReport = { vm.resetImportReport() },
                onOpenImportedPlaylist = { id ->
                    vm.dismissImportSheet()
                    vm.selectTab(RootTab.LIBRARY)
                    vm.pushDestination(NavDestination.LocalPlaylistDetail(id))
                },
                onSearchMissingTrack = { query ->
                    vm.dismissImportSheet()
                    vm.searchPrefilled(query)
                },
                onDismiss = { vm.dismissImportSheet() }
            )
        }
    }
}
