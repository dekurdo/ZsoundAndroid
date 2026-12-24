package app.zsound.android.ui.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.zsound.android.BuildConfig
import app.zsound.android.ZsoundApplication
import app.zsound.android.data.AppUpdater
import app.zsound.android.data.AudioDiskCache
import app.zsound.android.data.BackupManager
import app.zsound.android.data.FridayRadarScheduler
import app.zsound.android.data.LibraryPayload
import app.zsound.android.data.LyricsClient
import app.zsound.android.data.OfflineRepository
import app.zsound.android.player.EQPreset
import app.zsound.android.data.PlaylistExporter
import app.zsound.android.data.PlaylistImportProgress
import app.zsound.android.data.PlaylistImportReport
import app.zsound.android.data.PlaylistLinkImporter
import app.zsound.android.data.PlaylistMatcher
import app.zsound.android.data.PlaylistTransferParser
import app.zsound.android.data.RecommendationEngine
import app.zsound.android.data.ReleaseRadarRepository
import app.zsound.android.data.UserPrefs
import app.zsound.android.data.YouTubeClient
import app.zsound.android.data.ZsOfficialAudio
import app.zsound.android.model.AudioVersionFilter
import app.zsound.android.model.AppThemeMode
import app.zsound.android.model.ArtistParser
import app.zsound.android.model.AudioQuality
import app.zsound.android.model.CollectionItem
import app.zsound.android.model.CollectionKind
import app.zsound.android.model.LocalPlaylist
import app.zsound.android.model.LyricsResult
import app.zsound.android.model.MoodGroup
import app.zsound.android.model.MoodItem
import app.zsound.android.model.OfflineTrackEntry
import app.zsound.android.model.PlaySource
import app.zsound.android.model.ReleaseRadarItem
import app.zsound.android.model.SearchResults
import app.zsound.android.model.Shelf
import app.zsound.android.model.Track
import app.zsound.android.model.TrackArtist
import app.zsound.android.model.ZSMix
import app.zsound.android.model.ZsPseudo
import app.zsound.android.player.AudioOutputInfo
import app.zsound.android.player.PlaybackClockState
import app.zsound.android.player.PlayerController
import app.zsound.android.player.PlayerUiState
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class RootTab(val label: String) {
    HOME("Accueil"),
    SEARCH("Recherche"),
    LIBRARY("Bibliothèque"),
    SETTINGS("Réglages")
}

sealed interface NavDestination {
    data class CollectionDetail(val item: CollectionItem) : NavDestination
    data class ArtistDetail(val artistId: String, val name: String) : NavDestination
    data class LocalPlaylistDetail(val playlistId: String) : NavDestination
    data object LikedTracksDetail : NavDestination
    data object DownloadsDetail : NavDestination
    data class MoodDetail(val mood: MoodItem) : NavDestination
    data class MixDetail(val mix: ZSMix) : NavDestination
    data object ReleaseRadar : NavDestination
    data object RecentsDetail : NavDestination
    data object ListeningStats : NavDestination
}

sealed interface SearchPhase {
    data object Idle : SearchPhase
    data object FocusedEmpty : SearchPhase
    data class Suggesting(val query: String) : SearchPhase
    data class Results(val query: String) : SearchPhase
}

enum class SearchFilter(val label: String) {
    ALL("Tout"),
    SONGS("Titres"),
    ARTISTS("Artistes"),
    ALBUMS("Albums"),
    FEATS("Feats"),
    PLAYLISTS("Playlists")
}

enum class LibraryFilter(val label: String) {
    ALL("Tout"),
    DOWNLOADS("Téléchargements"),
    PLAYLISTS("Playlists"),
    ALBUMS("Albums"),
    ARTISTS("Artistes")
}

@Immutable
data class HomeUiState(
    val shelves: List<Shelf> = emptyList(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val artistRecsTitle: String? = null,
    val artistRecsTracks: List<Track> = emptyList()
)

@Immutable
data class SearchUiState(
    val query: String = "",
    val phase: SearchPhase = SearchPhase.Idle,
    val filter: SearchFilter = SearchFilter.ALL,
    val suggestions: List<String> = emptyList(),
    val results: SearchResults = SearchResults(null, emptyList(), emptyList(), emptyList(), emptyList()),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val moodGroups: List<MoodGroup> = emptyList(),
    val focusPulse: Int = 0
)

@Immutable
data class ArtistSheetRow(
    val artist: TrackArtist,
    val browseId: String?,
    val avatarUrl: String?,
    val resolvedName: String,
    val subtitle: String = "Artiste"
)

@Immutable
data class ArtistPickerState(
    val track: Track,
    val rows: List<ArtistSheetRow> = emptyList(),
    val isLoading: Boolean = false
)

@Immutable
data class UpdateUiState(
    val isChecking: Boolean = false,
    val updateAvailable: Boolean = false,
    val latestVersion: String? = null,
    val apkUrl: String? = null,
    val statusText: String = "Appuie sur actualiser pour vérifier",
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f
)

@Immutable
data class ReleaseRadarUiState(
    val items: List<ReleaseRadarItem> = emptyList(),
    val isLoading: Boolean = false
)

@Immutable
data class PlaylistImportUiState(
    val isOpen: Boolean = false,
    val isWorking: Boolean = false,
    val statusText: String = "",
    val progress: PlaylistImportProgress? = null,
    val report: PlaylistImportReport? = null,
    val errorText: String? = null
)

class ZsoundViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ZsoundApplication
    val repo = app.libraryRepository
    val offline: OfflineRepository = app.offlineRepository
    val radar: ReleaseRadarRepository = app.releaseRadarRepository
    val player: PlayerController = app.playerController

    val libraryState: StateFlow<LibraryPayload> = repo.library

    // Liquid Glass profile menu
    private val _profileDrawerOpen = MutableStateFlow(false)
    val profileDrawerOpen: StateFlow<Boolean> = _profileDrawerOpen

    fun setProfileDrawerOpen(open: Boolean) {
        _profileDrawerOpen.value = open
    }

    /** Closes the drawer, then opens [dest] on top of the current tab. */
    fun openFromDrawer(dest: NavDestination?) {
        _profileDrawerOpen.value = false
        if (dest == null) selectTab(RootTab.SETTINGS) else pushDestination(dest)
    }
    val prefsState: StateFlow<UserPrefs> = repo.prefs
    val playerState: StateFlow<PlayerUiState> = player.state
    val clockState: StateFlow<PlaybackClockState> = player.clock
    val outputDevice: StateFlow<AudioOutputInfo> = player.outputDevice
    val availableOutputs: StateFlow<List<app.zsound.android.player.AudioOutputDeviceOption>> = player.availableOutputs
    val offlineEntries: StateFlow<List<OfflineTrackEntry>> = offline.entries
    val offlineProgress: StateFlow<Map<String, Float>> = offline.activeProgress
    val offlineBytes: StateFlow<Long> = offline.totalBytes

    private val _selectedTab = MutableStateFlow(RootTab.HOME)
    val selectedTab: StateFlow<RootTab> = _selectedTab.asStateFlow()

    private val _tabStacks = MutableStateFlow<Map<RootTab, List<NavDestination>>>(
        RootTab.entries.associateWith { emptyList() }
    )
    val tabStacks: StateFlow<Map<RootTab, List<NavDestination>>> = _tabStacks.asStateFlow()

    private val _fullPlayerOpen = MutableStateFlow(false)
    val fullPlayerOpen: StateFlow<Boolean> = _fullPlayerOpen.asStateFlow()

    private val _trackActionTarget = MutableStateFlow<Track?>(null)
    val trackActionTarget: StateFlow<Track?> = _trackActionTarget.asStateFlow()

    private val _artistPicker = MutableStateFlow<ArtistPickerState?>(null)
    val artistPicker: StateFlow<ArtistPickerState?> = _artistPicker.asStateFlow()

    private val _playlistCreatorTrack = MutableStateFlow<Track?>(null)
    val playlistCreatorTrack: StateFlow<Track?> = _playlistCreatorTrack.asStateFlow()

    private val _showCreatePlaylistModal = MutableStateFlow(false)
    val showCreatePlaylistModal: StateFlow<Boolean> = _showCreatePlaylistModal.asStateFlow()

    private val _libraryFilter = MutableStateFlow(LibraryFilter.ALL)
    val libraryFilter: StateFlow<LibraryFilter> = _libraryFilter.asStateFlow()

    private val _homeState = MutableStateFlow(HomeUiState(shelves = repo.library.value.cachedHomeShelves))
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _lyrics = MutableStateFlow<LyricsResult?>(null)
    val lyrics: StateFlow<LyricsResult?> = _lyrics.asStateFlow()
    private val _lyricsLoading = MutableStateFlow(false)
    val lyricsLoading: StateFlow<Boolean> = _lyricsLoading.asStateFlow()

    private val _updateState = MutableStateFlow(UpdateUiState())
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _releaseRadarState = MutableStateFlow(ReleaseRadarUiState(items = radar.items.value))
    val releaseRadarState: StateFlow<ReleaseRadarUiState> = _releaseRadarState.asStateFlow()

    private val _importState = MutableStateFlow(PlaylistImportUiState())
    val importState: StateFlow<PlaylistImportUiState> = _importState.asStateFlow()

    private val _pendingRedownloadTracks = MutableStateFlow<List<Track>>(emptyList())
    val pendingRedownloadTracks: StateFlow<List<Track>> = _pendingRedownloadTracks.asStateFlow()

    private var suggestionJob: kotlinx.coroutines.Job? = null
    private var instantSearchJob: kotlinx.coroutines.Job? = null
    private var radarJob: kotlinx.coroutines.Job? = null
    private var importJob: kotlinx.coroutines.Job? = null
    private var lastLoadedLyricsTrackId: String? = null
    private var lastLoadedRecsArtistKey: String? = null

    /** Saved clips get their official title, cover and length, a few dozen per launch so nothing else slows down. */
    private suspend fun refreshSavedMetadata() {
        delay(8_000)
        repo.applyOfficialMetadata(offline::isDownloaded)
        if (repo.prefs.value.offlineMode) return
        val lib = repo.library.value
        val allSaved = lib.likes + lib.playlists.flatMap { it.tracks } + lib.recents + offline.entries.value.map { it.track }
        val staleIds = ZsOfficialAudio.purgeStale(allSaved)
        val clips = allSaved
            .distinctBy { it.id }
            .filter {
                it.id in staleIds ||
                    (AudioVersionFilter.isExplicitClip(it) && ZsOfficialAudio.ref(it.id) == null) ||
                    (AudioVersionFilter.isVideoThumb(it.thumbnail) && !AudioVersionFilter.isOfficialSquareThumb(it.thumbnail) && ZsOfficialAudio.ref(it.id) == null)
            }
            .shuffled() // a clip without official song must not hold back the others at every launch
            .take(40)
        for (clip in clips) {
            runCatching { YouTubeClient.officialVersion(clip) }.getOrNull()?.let { song ->
                ZsOfficialAudio.remember(clip.id, song.id, if (song.id == clip.id) 0.0 else song.seconds.toDouble(), song)
            }
            delay(300)
        }
        repo.applyOfficialMetadata(offline::isDownloaded)
        offline.applyOfficialMetadata()
    }

    init {
        val manifest = offline.loadSavedManifestTracks()
        val existingOfflineIds = offline.entries.value.mapTo(HashSet()) { it.track.id }
        val missingOffline = manifest.filterNot { existingOfflineIds.contains(it.id) }
        if (missingOffline.isNotEmpty()) {
            _pendingRedownloadTracks.value = missingOffline
        }
        if (BackupManager.detectAutoBackupRestore(app, repo.library.value, manifest)) {
            player.showToast("Données restaurées")
        }
        viewModelScope.launch { loadHome(forceRefresh = false) }
        viewModelScope.launch { loadMoodsIfNeeded() }
        viewModelScope.launch { checkForUpdates() }
        viewModelScope.launch { refreshReleaseRadar(force = false) }
        viewModelScope.launch(Dispatchers.IO) { refreshSavedMetadata() }
        viewModelScope.launch {
            player.state.collect { st ->
                val cur = st.current
                if (cur != null && cur.id != lastLoadedLyricsTrackId && _fullPlayerOpen.value) {
                    loadLyricsFor(cur)
                }
            }
        }
        viewModelScope.launch {
            repo.library.collect { lib ->
                val topArtist = RecommendationEngine.topRecommendedArtists(lib.recommendationState, 1).firstOrNull()
                    ?: lib.recents.firstOrNull()?.let { RecommendationEngine.primaryArtist(it) }
                if (!topArtist.isNullOrBlank() && topArtist != lastLoadedRecsArtistKey && _homeState.value.artistRecsTracks.isEmpty()) {
                    loadBasedOnListens(topArtist)
                }
            }
        }
    }

    fun selectTab(tab: RootTab) {
        if (_selectedTab.value == tab) {
            val currentStack = _tabStacks.value[tab].orEmpty()
            if (currentStack.isNotEmpty()) {
                _tabStacks.update { it + (tab to emptyList()) }
            }
            if (tab == RootTab.SEARCH) {
                triggerSearchFocus()
            }
        } else {
            _selectedTab.value = tab
            if (tab == RootTab.HOME && _homeState.value.shelves.isEmpty()) {
                viewModelScope.launch { loadHome(forceRefresh = false) }
            }
            if (tab == RootTab.SEARCH && _searchState.value.moodGroups.isEmpty()) {
                viewModelScope.launch { loadMoodsIfNeeded() }
            }
        }
    }

    fun triggerSearchFocus() {
        _searchState.update { state ->
            val nextPhase = if (state.query.isBlank()) SearchPhase.FocusedEmpty else state.phase
            state.copy(phase = nextPhase, focusPulse = state.focusPulse + 1)
        }
    }

    fun pushDestination(dest: NavDestination) {
        val tab = _selectedTab.value
        _tabStacks.update { map ->
            val list = map[tab].orEmpty()
            map + (tab to (list + dest))
        }
    }

    fun popDestination(): Boolean {
        val tab = _selectedTab.value
        val current = _tabStacks.value[tab].orEmpty()
        if (current.isEmpty()) return false
        _tabStacks.update { map -> map + (tab to current.dropLast(1)) }
        return true
    }

    fun openFullPlayer() {
        _fullPlayerOpen.value = true
        player.state.value.current?.let {
            if (it.id != lastLoadedLyricsTrackId) loadLyricsFor(it)
        }
    }

    fun closeFullPlayer() {
        _fullPlayerOpen.value = false
    }

    private fun loadLyricsFor(track: Track) {
        lastLoadedLyricsTrackId = track.id
        offline.getLocalLyrics(track.id)?.let { local ->
            _lyrics.value = local
            _lyricsLoading.value = false
            return
        }
        if (repo.prefs.value.offlineMode) {
            _lyrics.value = null
            _lyricsLoading.value = false
            return
        }
        _lyricsLoading.value = true
        _lyrics.value = null
        viewModelScope.launch {
            val res = runCatching { LyricsClient.fetch(track) }.getOrNull()
            if (player.state.value.current?.id == track.id) {
                _lyrics.value = res
                _lyricsLoading.value = false
            }
        }
    }

    fun loadHome(forceRefresh: Boolean = true) {
        if (repo.prefs.value.offlineMode) {
            _homeState.update { it.copy(isLoading = false, isRefreshing = false, errorMessage = null) }
            return
        }
        refreshReleaseRadar(force = forceRefresh)
        viewModelScope.launch {
            if (_homeState.value.shelves.isEmpty()) {
                _homeState.update { it.copy(isLoading = true, errorMessage = null) }
            } else if (forceRefresh) {
                _homeState.update { it.copy(isRefreshing = true, errorMessage = null) }
            }
            val result = runCatching { YouTubeClient.home() }
            result.onSuccess { shelves ->
                if (shelves.isNotEmpty()) {
                    repo.saveHomeCache(shelves)
                    _homeState.update {
                        it.copy(
                            shelves = shelves,
                            isLoading = false,
                            isRefreshing = false,
                            errorMessage = null
                        )
                    }
                } else {
                    _homeState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            errorMessage = if (it.shelves.isEmpty()) "Aucun contenu chargé." else null
                        )
                    }
                }
            }.onFailure { err ->
                _homeState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = if (it.shelves.isEmpty()) (err.message ?: "Connexion impossible.") else null
                    )
                }
            }
            val lib = repo.library.value
            val seedArtist = RecommendationEngine.topRecommendedArtists(lib.recommendationState, 1).firstOrNull()
                ?: lib.recents.firstOrNull()?.let { RecommendationEngine.primaryArtist(it) }
            if (!seedArtist.isNullOrBlank()) {
                loadBasedOnListens(seedArtist)
            }
        }
    }

    private fun loadBasedOnListens(artistKey: String) {
        if (artistKey.isBlank() || repo.prefs.value.offlineMode) return
        lastLoadedRecsArtistKey = artistKey
        viewModelScope.launch {
            val res = runCatching { YouTubeClient.searchAll(artistKey) }.getOrNull() ?: return@launch
            val seedTracks = (res.songs + libTracksForArtist(artistKey)).distinctBy { it.id }
            val seed = seedTracks.firstOrNull() ?: return@launch
            val lib = repo.library.value
            val mixed = YouTubeClient.buildMix(
                seed = seed,
                state = lib.recommendationState,
                likedTracks = lib.likes,
                playLog = lib.playLog,
                dislikedIds = lib.dislikedTrackIds.toSet(),
                limit = 16
            )
            val artistDisplay = RecommendationEngine.primaryArtistDisplay(seed).ifBlank { artistKey }
            _homeState.update {
                it.copy(
                    artistRecsTitle = "Parce que tu écoutes $artistDisplay",
                    artistRecsTracks = mixed.take(12)
                )
            }
        }
    }

    private fun libTracksForArtist(artistKey: String): List<Track> {
        val lib = repo.library.value
        val norm = RecommendationEngine.normalizeKey(artistKey)
        return (lib.likes + lib.recents).filter {
            RecommendationEngine.normalizeKey(RecommendationEngine.primaryArtist(it)) == norm
        }
    }

    private suspend fun loadMoodsIfNeeded() {
        if (_searchState.value.moodGroups.isNotEmpty() || repo.prefs.value.offlineMode) return
        val groups = runCatching { YouTubeClient.moods() }.getOrDefault(emptyList())
        _searchState.update { it.copy(moodGroups = groups) }
    }

    fun onSearchFocusChanged(focused: Boolean) {
        _searchState.update { st ->
            when {
                focused && st.query.isBlank() && st.phase == SearchPhase.Idle ->
                    st.copy(phase = SearchPhase.FocusedEmpty)
                !focused && st.query.isBlank() ->
                    st.copy(phase = SearchPhase.Idle)
                else -> st
            }
        }
    }

    fun updateSearchQuery(newQuery: String) {
        suggestionJob?.cancel()
        instantSearchJob?.cancel()
        val trimmed = newQuery.trim()
        if (trimmed.isEmpty()) {
            _searchState.update {
                it.copy(
                    query = newQuery,
                    suggestions = emptyList(),
                    isLoading = false,
                    errorMessage = null,
                    phase = SearchPhase.FocusedEmpty
                )
            }
            return
        }
        if (repo.prefs.value.offlineMode) {
            val localHits = offline.searchOffline(trimmed)
            _searchState.update {
                it.copy(
                    query = newQuery,
                    phase = SearchPhase.Results(trimmed),
                    results = SearchResults(null, localHits, emptyList(), emptyList(), emptyList()),
                    suggestions = emptyList(),
                    isLoading = false,
                    errorMessage = null
                )
            }
            return
        }
        if (trimmed.length >= 2) {
            val hasResults = _searchState.value.phase is SearchPhase.Results
            _searchState.update {
                it.copy(
                    query = newQuery,
                    phase = SearchPhase.Results(trimmed),
                    isLoading = !hasResults,
                    errorMessage = null
                )
            }
            instantSearchJob = viewModelScope.launch {
                delay(150)
                val res = runCatching { YouTubeClient.searchAll(trimmed) }
                if (!isActive) return@launch // replaced by a newer search: its cancellation is not an error
                if (_searchState.value.query.trim() == trimmed) {
                    res.onSuccess { results ->
                        _searchState.update {
                            it.copy(
                                phase = SearchPhase.Results(trimmed),
                                results = results,
                                suggestions = emptyList(),
                                isLoading = false,
                                errorMessage = null
                            )
                        }
                    }.onFailure { err ->
                        if (err is kotlinx.coroutines.CancellationException || !isActive) return@launch
                        android.util.Log.w("ZsSearch", "Instant search failed for '$trimmed': ${err.message}", err)
                        _searchState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = if (it.results.songs.isEmpty() && it.results.artists.isEmpty()) {
                                    "Recherche impossible. Vérifie ta connexion."
                                } else null
                            )
                        }
                    }
                }
            }
        } else {
            _searchState.update {
                it.copy(
                    query = newQuery,
                    errorMessage = null,
                    isLoading = false,
                    phase = SearchPhase.Suggesting(newQuery)
                )
            }
            suggestionJob = viewModelScope.launch {
                delay(140)
                val list = runCatching { YouTubeClient.suggestions(trimmed) }.getOrDefault(emptyList())
                if (_searchState.value.query == newQuery) {
                    _searchState.update { it.copy(suggestions = list) }
                }
            }
        }
    }

    fun submitSearch(queryOverride: String? = null) {
        val q = (queryOverride ?: _searchState.value.query).trim()
        if (q.isEmpty()) return
        suggestionJob?.cancel()
        instantSearchJob?.cancel()
        repo.addSearchQuery(q)
        if (repo.prefs.value.offlineMode) {
            val localHits = offline.searchOffline(q)
            _searchState.update {
                it.copy(
                    query = q,
                    phase = SearchPhase.Results(q),
                    results = SearchResults(null, localHits, emptyList(), emptyList(), emptyList()),
                    isLoading = false,
                    errorMessage = null
                )
            }
            return
        }
        _searchState.update {
            it.copy(
                query = q,
                phase = SearchPhase.Results(q),
                isLoading = true,
                errorMessage = null
            )
        }
        instantSearchJob = viewModelScope.launch {
            val res = runCatching { YouTubeClient.searchAll(q) }
            if (!isActive) return@launch
            res.onSuccess { results ->
                _searchState.update {
                    it.copy(results = results, isLoading = false, errorMessage = null)
                }
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException || !isActive) return@launch
                android.util.Log.w("ZsSearch", "Search failed for '$q': ${err.message}", err)
                _searchState.update {
                    it.copy(isLoading = false, errorMessage = "Recherche impossible. Vérifie ta connexion.")
                }
            }
        }
    }

    fun cancelSearch() {
        suggestionJob?.cancel()
        instantSearchJob?.cancel()
        _searchState.update {
            it.copy(
                query = "",
                phase = SearchPhase.Idle,
                suggestions = emptyList(),
                results = SearchResults(null, emptyList(), emptyList(), emptyList(), emptyList()),
                isLoading = false,
                errorMessage = null
            )
        }
    }

    fun searchPrefilled(query: String) {
        _fullPlayerOpen.value = false
        _importState.update { it.copy(isOpen = false) }
        _selectedTab.value = RootTab.SEARCH
        _tabStacks.update { it + (RootTab.SEARCH to emptyList()) }
        submitSearch(query)
    }

    fun openArtistCredit(credit: TrackArtist) {
        val bid = credit.browseId
        if (!bid.isNullOrBlank()) {
            openArtist(bid, credit.name)
            return
        }
        viewModelScope.launch {
            val res = runCatching { YouTubeClient.searchAll(credit.name) }.getOrNull()
            val hit = ArtistParser.bestArtistMatch(credit.name, res?.top, res?.artists.orEmpty())
            if (hit != null) {
                openArtist(hit.id, hit.title)
            } else {
                player.showToast("Page artiste indisponible")
            }
        }
    }

    fun playTopSearchHit(topItem: CollectionItem, fallbackSongs: List<Track>) {
        repo.recordSearchCollection(topItem)
        if (fallbackSongs.isNotEmpty()) {
            player.playList(
                fallbackSongs,
                0,
                PlaySource(topItem.zsDisplayTitle, topItem.kind, topItem.id)
            )
            return
        }
        viewModelScope.launch {
            if (topItem.kind == CollectionKind.ARTIST) {
                val page = runCatching { YouTubeClient.artist(topItem.id) }.getOrNull()
                if (page != null && page.topSongs.isNotEmpty()) {
                    player.playList(page.topSongs, 0, PlaySource(page.name, CollectionKind.ARTIST, page.id))
                }
            } else {
                val col = runCatching { YouTubeClient.collection(topItem) }.getOrNull()
                if (col != null && col.tracks.isNotEmpty()) {
                    player.playList(col.tracks, 0, PlaySource(col.title, col.kind, col.id))
                }
            }
        }
    }

    fun radarItemFor(collectionId: String): ReleaseRadarItem? =
        radar.itemFor(collectionId)

    fun playCollectionById(item: CollectionItem) {
        viewModelScope.launch {
            val page = runCatching { YouTubeClient.collection(item) }.getOrNull()
            if (page == null || page.tracks.isEmpty()) {
                player.showToast("Impossible de lancer cette sortie.")
                return@launch
            }
            player.playList(
                page.tracks,
                0,
                PlaySource(item.zsDisplayTitle, item.kind, item.id)
            )
        }
    }

    fun refreshReleaseRadar(force: Boolean = true) {
        if (repo.prefs.value.offlineMode) return
        if (!force && !radar.isStale()) {
            _releaseRadarState.value = ReleaseRadarUiState(items = radar.items.value, isLoading = false)
            return
        }
        radarJob?.cancel()
        radarJob = viewModelScope.launch {
            _releaseRadarState.update { it.copy(isLoading = force || it.items.isEmpty()) }
            val fresh = runCatching { radar.refresh(repo.library.value, force = force) }.getOrDefault(radar.items.value)
            _releaseRadarState.value = ReleaseRadarUiState(items = fresh, isLoading = false)
        }
    }

    fun setFridayRadarNotifications(enabled: Boolean) {
        repo.updatePrefs { it.copy(fridayRadarNotifications = enabled) }
        FridayRadarScheduler.sync(app, enabled)
        player.showToast(if (enabled) "Notification du vendredi activée (09h00)" else "Notification désactivée")
    }

    fun openImportSheet() {
        _importState.update { it.copy(isOpen = true, errorText = null) }
    }

    fun dismissImportSheet() {
        importJob?.cancel()
        _importState.update { it.copy(isOpen = false, isWorking = false, statusText = "") }
    }

    fun resetImportReport() {
        _importState.update { PlaylistImportUiState(isOpen = true) }
    }

    fun cancelImport() {
        importJob?.cancel()
        _importState.update { it.copy(isWorking = false, statusText = "", progress = null) }
    }

    fun startLinkImport(rawUrl: String) {
        val clean = rawUrl.trim()
        if (clean.isEmpty()) return
        importJob?.cancel()
        _importState.update {
            it.copy(isWorking = true, statusText = "Extraction de la playlist…", errorText = null, report = null, progress = null)
        }
        importJob = viewModelScope.launch {
            runCatching {
                val draft = PlaylistLinkImporter.importFromUrl(clean)
                runMatchingDrafts(listOf(draft))
            }.onFailure { err ->
                _importState.update { it.copy(isWorking = false, errorText = err.message ?: "Impossible d'importer ce lien.") }
            }
        }
    }

    fun startFileImport(rawText: String, fileName: String) {
        importJob?.cancel()
        _importState.update {
            it.copy(isWorking = true, statusText = "Lecture du fichier…", errorText = null, report = null, progress = null)
        }
        importJob = viewModelScope.launch {
            runCatching {
                val drafts = PlaylistTransferParser.parseFileText(rawText, fileName)
                if (drafts.isEmpty()) throw IllegalStateException("Aucun titre trouvé dans ce fichier.")
                runMatchingDrafts(drafts)
            }.onFailure { err ->
                _importState.update { it.copy(isWorking = false, errorText = err.message ?: "Fichier illisible.") }
            }
        }
    }

    private suspend fun runMatchingDrafts(drafts: List<app.zsound.android.data.ImportedPlaylistDraft>) {
        val first = drafts.firstOrNull() ?: throw IllegalStateException("Aucun titre trouvé.")
        _importState.update { it.copy(statusText = "Correspondance sur Zsound…") }
        val allMatched = mutableListOf<Track>()
        val allUnmatched = mutableListOf<app.zsound.android.data.ImportedTrackSpec>()
        var createdId: String? = null

        for (draft in drafts) {
            val rep = PlaylistMatcher.matchTracks(draft) { prog ->
                _importState.update { it.copy(progress = prog) }
            }
            if (rep.matched.isNotEmpty()) {
                val created = repo.importPlaylist(rep.playlistName, rep.matched)
                if (createdId == null) createdId = created.id
            }
            allMatched.addAll(rep.matched)
            allUnmatched.addAll(rep.unmatched)
        }

        val finalReport = PlaylistImportReport(
            playlistId = createdId,
            playlistName = if (drafts.size > 1) "${drafts.size} playlists importées" else first.name,
            sourceLabel = first.sourceLabel,
            matched = allMatched,
            unmatched = allUnmatched
        )
        _importState.update { it.copy(isWorking = false, report = finalReport, statusText = "") }
        player.showToast("${allMatched.size} titre${if (allMatched.size > 1) "s" else ""} importé${if (allMatched.size > 1) "s" else ""}")
    }

    fun exportPlaylistsAndShare(context: Context, asJson: Boolean) {
        val lib = repo.library.value
        runCatching {
            val uri = PlaylistExporter.exportToShareUri(context, lib.playlists, lib.likes, asJson)
            val mime = if (asJson) "application/json" else "audio/x-mpegurl"
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Exporter mes playlists").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            player.showToast("Impossible d'exporter les playlists")
        }
    }

    fun setSearchFilter(filter: SearchFilter) {
        _searchState.update { it.copy(filter = filter) }
    }

    /** Opens the library list itself (not the sub-page left open there) on [filter]. */
    fun openLibrary(filter: LibraryFilter) {
        _libraryFilter.value = filter
        _tabStacks.update { it + (RootTab.LIBRARY to emptyList()) }
        _selectedTab.value = RootTab.LIBRARY
    }

    fun setPseudo(raw: String) {
        repo.updatePrefs { it.copy(pseudo = ZsPseudo.clean(raw)) }
    }

    fun setLibraryFilter(filter: LibraryFilter) {
        _libraryFilter.value = filter
    }

    fun openCollection(item: CollectionItem, fromSearch: Boolean = false) {
        if (fromSearch) repo.recordSearchCollection(item)
        if (item.kind == CollectionKind.ARTIST) {
            pushDestination(NavDestination.ArtistDetail(item.id, item.title))
        } else {
            pushDestination(NavDestination.CollectionDetail(item))
        }
    }

    fun openArtist(artistId: String, name: String) {
        _fullPlayerOpen.value = false
        _artistPicker.value = null
        _trackActionTarget.value = null
        pushDestination(NavDestination.ArtistDetail(artistId, name))
    }

    fun openAlbumFromPlayer(albumId: String, albumTitle: String) {
        _fullPlayerOpen.value = false
        _artistPicker.value = null
        pushDestination(
            NavDestination.CollectionDetail(
                CollectionItem(id = albumId, kind = CollectionKind.ALBUM, title = albumTitle)
            )
        )
    }

    /**
     * Strictly callable from FullPlayerScreen only (enforced by UI architecture).
     * Single artist opens directly; multiple artists open the Spotify-style bottom sheet.
     */
    fun onFullPlayerArtistsTapped(track: Track) {
        val artists = track.resolvedArtists
        if (artists.isEmpty()) return
        val singleId = artists.firstOrNull()?.browseId
        if (artists.size == 1 && !singleId.isNullOrBlank()) {
            openArtist(singleId, artists.first().name)
            return
        }
        val initialRows = artists.map { artist ->
            ArtistSheetRow(artist = artist, browseId = artist.browseId, avatarUrl = null, resolvedName = artist.name)
        }
        _artistPicker.value = ArtistPickerState(track = track, rows = initialRows, isLoading = true)
        viewModelScope.launch {
            val rawRows = coroutineScope {
                artists.mapIndexed { idx, artist ->
                    async {
                        val bId = artist.browseId
                        var resolvedRow: ArtistSheetRow? = null
                        if (!bId.isNullOrBlank()) {
                            val page = runCatching { YouTubeClient.artist(bId) }.getOrNull()
                            if (page != null && (page.name.isBlank() || ArtistParser.namesMatch(page.name, artist.name))) {
                                resolvedRow = ArtistSheetRow(
                                    artist = artist,
                                    browseId = bId,
                                    avatarUrl = page.thumbnail.ifBlank { null },
                                    resolvedName = page.name.ifBlank { artist.name }
                                )
                            }
                        }
                        if (resolvedRow == null) {
                            val res = runCatching { YouTubeClient.searchAll(artist.name) }.getOrNull()
                            val hit = ArtistParser.bestArtistMatch(artist.name, res?.top, res?.artists.orEmpty())
                            if (hit != null) {
                                var avatar = hit.thumbnail.ifBlank { null }
                                if (avatar == null) {
                                    avatar = runCatching { YouTubeClient.artist(hit.id)?.thumbnail }.getOrNull()?.ifBlank { null }
                                }
                                resolvedRow = ArtistSheetRow(
                                    artist = artist,
                                    browseId = hit.id,
                                    avatarUrl = avatar,
                                    resolvedName = hit.title.ifBlank { artist.name }
                                )
                            } else {
                                resolvedRow = ArtistSheetRow(
                                    artist = artist,
                                    browseId = null,
                                    avatarUrl = null,
                                    resolvedName = artist.name
                                )
                            }
                        }
                        idx to resolvedRow
                    }
                }.awaitAll()
            }.sortedBy { it.first }

            val usedBrowseIds = HashSet<String>()
            val usedThumbKeys = HashSet<String>()
            val coverKey = ArtistParser.canonicalThumbKey(track.thumbnail)
            if (coverKey.isNotEmpty()) usedThumbKeys.add(coverKey)

            val enriched = rawRows.map { (_, row) ->
                val cleanBrowseId = row.browseId?.takeIf { it.isNotBlank() && usedBrowseIds.add(it) }
                val cleanAvatar = row.avatarUrl?.takeIf { url ->
                    val key = ArtistParser.canonicalThumbKey(url)
                    key.isNotEmpty() && usedThumbKeys.add(key)
                }
                row.copy(browseId = cleanBrowseId, avatarUrl = cleanAvatar)
            }
            if (_artistPicker.value?.track?.id == track.id) {
                _artistPicker.value = ArtistPickerState(track = track, rows = enriched, isLoading = false)
            }
        }
    }

    fun dismissArtistPicker() {
        _artistPicker.value = null
    }

    fun openTrackActions(track: Track) {
        _trackActionTarget.value = track
    }

    fun dismissTrackActions() {
        _trackActionTarget.value = null
    }

    fun openPlaylistCreator(initialTrack: Track? = null) {
        _playlistCreatorTrack.value = initialTrack
        _showCreatePlaylistModal.value = true
    }

    fun dismissPlaylistCreator() {
        _showCreatePlaylistModal.value = false
        _playlistCreatorTrack.value = null
    }

    fun createPlaylist(title: String) {
        val track = _playlistCreatorTrack.value
        val pl = repo.createPlaylist(title, track)
        dismissPlaylistCreator()
        player.showToast("Playlist « ${pl.title} » créée")
    }

    fun addTrackToPlaylist(track: Track, playlist: LocalPlaylist) {
        val added = repo.addTrackToPlaylist(track, playlist.id)
        player.showToast(if (added) "Ajouté à ${playlist.title}" else "Déjà dans ${playlist.title}")
    }

    fun setThemeMode(mode: AppThemeMode) {
        repo.updatePrefs { it.copy(themeMode = mode) }
    }

    fun setWifiQuality(q: AudioQuality) {
        repo.updatePrefs { it.copy(wifiQuality = q) }
    }

    fun setCellularQuality(q: AudioQuality) {
        repo.updatePrefs { it.copy(cellularQuality = q) }
    }

    fun setNormalizeVolume(enabled: Boolean) {
        player.setNormalizeVolume(enabled)
    }

    fun setZsQualityEnhancement(enabled: Boolean) {
        repo.updatePrefs { it.copy(zsQualityEnhancement = enabled) }
    }

    fun setZsQualityProfile(key: String) {
        repo.updatePrefs { it.copy(zsQualityProfile = key) }
    }

    fun setAutoplay(enabled: Boolean) {
        repo.updatePrefs { it.copy(autoplay = enabled) }
    }

    fun setCrossfade(seconds: Int) {
        player.setCrossfadeSeconds(seconds.toDouble())
    }

    fun setPlaybackSpeed(speed: Float) {
        player.setPlaybackSpeed(speed.toDouble())
    }

    fun openOutputSwitcher() {
        player.openOutputSwitcher()
    }

    fun openBluetoothSettings() {
        player.openBluetoothSettings()
    }

    fun selectOutputDevice(deviceId: Int) {
        player.selectOutputDevice(deviceId)
    }

    fun setAudioCacheMaxMb(maxMb: Int) {
        repo.updatePrefs { it.copy(audioCacheMaxMb = maxMb) }
        AudioDiskCache.updateMaxSizeMb(getApplication(), maxMb)
    }

    fun clearAudioCache() {
        player.clearStreamCache()
        player.showToast("Cache audio vidé")
    }

    fun prewarmTracks(tracks: List<Track>, limit: Int = 3) {
        player.prewarmTracks(tracks, limit)
    }

    fun prewarmTouchDown(track: Track) {
        player.prewarmTouchDown(track)
    }

    fun setOfflineMode(enabled: Boolean) {
        repo.updatePrefs { it.copy(offlineMode = enabled) }
        if (enabled) {
            player.showToast("Mode hors-ligne activé")
        } else {
            player.showToast("Mode hors-ligne désactivé")
            loadHome(forceRefresh = false)
            viewModelScope.launch { loadMoodsIfNeeded() }
        }
    }

    fun setDownloadQuality(quality: AudioQuality) {
        val safe = if (quality == AudioQuality.AUTO) AudioQuality.ZS else quality
        repo.updatePrefs { it.copy(downloadQuality = safe) }
    }

    fun downloadTrack(track: Track) {
        offline.downloadTrack(track, repo.prefs.value.downloadQuality) { msg ->
            player.showToast(msg)
        }
    }

    fun cancelDownload(trackId: String) {
        offline.cancelDownload(trackId)
        player.showToast("Téléchargement annulé")
    }

    fun downloadBatch(tracks: List<Track>) {
        offline.downloadBatch(tracks, repo.prefs.value.downloadQuality) { msg ->
            player.showToast(msg)
        }
    }

    fun deleteOfflineTrack(trackId: String) {
        offline.deleteTrack(trackId)
        player.showToast("Téléchargement supprimé")
    }

    fun deleteAllOffline() {
        offline.deleteAll()
        player.showToast("Tous les téléchargements supprimés")
    }

    fun openDownloads() {
        _selectedTab.value = RootTab.LIBRARY
        _tabStacks.update { it + (RootTab.LIBRARY to listOf(NavDestination.DownloadsDetail)) }
    }

    fun setEqEnabled(on: Boolean) {
        repo.updatePrefs { it.copy(eqEnabled = on) }
        player.syncEqualizer()
    }

    fun setEqPreset(preset: EQPreset) {
        repo.updatePrefs {
            it.copy(
                eqPreset = preset,
                eqBands = if (preset == EQPreset.CUSTOM) it.eqBands else preset.bands,
                eqEnabled = if (preset != EQPreset.FLAT) true else it.eqEnabled
            )
        }
        player.syncEqualizer()
    }

    fun setEqBand(index: Int, gainDb: Double) {
        val cur = repo.prefs.value.eqBands.toMutableList()
        if (index !in cur.indices) return
        cur[index] = gainDb.coerceIn(-12.0, 12.0)
        repo.updatePrefs { it.copy(eqBands = cur, eqPreset = EQPreset.CUSTOM, eqEnabled = true) }
        player.syncEqualizer()
    }

    fun setBassBoost(db: Double) {
        val clamped = db.coerceIn(0.0, 6.0)
        repo.updatePrefs { it.copy(bassBoostDb = clamped, eqEnabled = if (clamped > 0.05) true else it.eqEnabled) }
        player.syncEqualizer()
    }

    fun resetEq() {
        repo.updatePrefs { it.copy(eqPreset = EQPreset.FLAT, eqBands = EQPreset.FLAT.bands, bassBoostDb = 0.0) }
        player.syncEqualizer()
    }

    fun redownloadPendingOffline() {
        val pending = _pendingRedownloadTracks.value
        if (pending.isEmpty()) return
        _pendingRedownloadTracks.value = emptyList()
        offline.downloadBatch(pending, repo.prefs.value.downloadQuality) { msg ->
            player.showToast(msg)
        }
    }

    fun exportBackupAndShare(context: Context) {
        viewModelScope.launch {
            runCatching {
                val backup = BackupManager.buildPortableBackup(
                    library = repo.library.value,
                    prefs = repo.prefs.value,
                    downloadedTracks = offline.entries.value.map { it.track }
                )
                val file = BackupManager.exportToFile(context, backup)
                val uri = androidx.core.content.FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(share, "Exporter sauvegarde Zsound (.zsound)"))
            }.onFailure {
                player.showToast("Erreur export sauvegarde")
            }
        }
    }

    fun importBackupFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("Fichier illisible")
                val backup = BackupManager.decodeBackup(raw) ?: error("Format .zsound invalide")
                val (addedLikes, addedPlaylists, manifest) = repo.importPortableBackup(backup)
                val existingIds = offline.entries.value.mapTo(HashSet()) { it.track.id }
                val missing = manifest.filterNot { existingIds.contains(it.id) }
                if (missing.isNotEmpty()) {
                    _pendingRedownloadTracks.value = missing
                }
                player.syncEqualizer()
                val extra = if (missing.isNotEmpty()) " · ${missing.size} à retélécharger" else ""
                player.showToast("Données restaurées (+$addedLikes likes, +$addedPlaylists playlists$extra)")
            }.onFailure { err ->
                player.showToast(err.message ?: "Sauvegarde invalide")
            }
        }
    }

    fun checkForUpdates() {
        if (_updateState.value.isChecking) return
        _updateState.update { it.copy(isChecking = true, statusText = "Vérification…") }
        viewModelScope.launch {
            val res = runCatching { AppUpdater.fetchLatestRelease() }
            res.onSuccess { rel ->
                val newer = rel.version.isNotEmpty() && AppUpdater.isNewerVersion(rel.version, BuildConfig.VERSION_NAME)
                _updateState.update {
                    it.copy(
                        isChecking = false,
                        updateAvailable = newer,
                        latestVersion = rel.version,
                        apkUrl = rel.apkUrl,
                        statusText = if (newer) {
                            "Nouvelle version v${rel.version} prête à installer (Sans PC)"
                        } else {
                            "À jour · v${BuildConfig.VERSION_NAME}"
                        }
                    )
                }
            }.onFailure {
                _updateState.update {
                    it.copy(isChecking = false, statusText = "Impossible de vérifier (hors ligne ?)")
                }
            }
        }
    }

    fun downloadAndInstallUpdate(context: Context) {
        val url = _updateState.value.apkUrl ?: return
        if (_updateState.value.isDownloading) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            runCatching {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(permIntent)
            }
            _updateState.update { it.copy(statusText = "Autorise l'installation d'applis inconnues puis réessaie") }
            player.showToast("Autorise l'installation d'applis inconnues puis réessaie")
            return
        }
        _updateState.update { it.copy(isDownloading = true, downloadProgress = 0f, statusText = "Téléchargement de la mise à jour…") }
        viewModelScope.launch {
            val res = runCatching {
                val apkFile = AppUpdater.downloadApk(context, url) { p ->
                    _updateState.update { it.copy(downloadProgress = p) }
                }
                val intent = AppUpdater.buildInstallIntent(context, apkFile)
                context.startActivity(intent)
            }
            res.onSuccess {
                _updateState.update { it.copy(isDownloading = false, statusText = "Installeur Android ouvert") }
            }.onFailure { err ->
                _updateState.update {
                    it.copy(isDownloading = false, statusText = err.message ?: "Échec du téléchargement")
                }
                player.showToast("Erreur mise à jour : ${err.message ?: "échec"}")
            }
        }
    }
}
