package app.zsound.android.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.zsound.android.model.AppThemeMode
import app.zsound.android.model.AudioQuality
import app.zsound.android.model.CollectionItem
import app.zsound.android.model.LocalPlaylist
import app.zsound.android.model.PlayRecord
import app.zsound.android.model.PlaySource
import app.zsound.android.model.RecentSearchItem
import app.zsound.android.model.RecommendationState
import app.zsound.android.model.RepeatMode
import app.zsound.android.model.Shelf
import app.zsound.android.model.Track
import app.zsound.android.model.ZSMix
import app.zsound.android.player.EQPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

private val Context.dataStore by preferencesDataStore(name = "zsound_prefs_v1")

@Serializable
data class LibraryPayload(
    val schemaVersion: Int = 1,
    val likes: List<Track> = emptyList(),
    val recents: List<Track> = emptyList(),
    val recentCols: List<CollectionItem> = emptyList(),
    val playlists: List<LocalPlaylist> = emptyList(),
    val saved: List<CollectionItem> = emptyList(),
    val recentSearchItems: List<RecentSearchItem> = emptyList(),
    val playLog: List<PlayRecord> = emptyList(),
    val dislikedTrackIds: List<String> = emptyList(),
    val cachedHomeShelves: List<Shelf> = emptyList(),
    val cachedHomeAtMs: Long = 0L,
    val recommendationState: RecommendationState = RecommendationState()
)

@Serializable
data class SavedSession(
    val queue: List<Track> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0L,
    val source: PlaySource? = null
)

data class UserPrefs(
    val themeMode: AppThemeMode = AppThemeMode.AMOLED,
    val wifiQuality: AudioQuality = AudioQuality.ZS,
    val cellularQuality: AudioQuality = AudioQuality.AUTO,
    val normalizeVolume: Boolean = true,
    val autoplay: Boolean = true,
    val crossfadeSeconds: Double = 0.0,
    val playbackSpeed: Double = 1.0,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val shuffle: Boolean = false,
    val offlineMode: Boolean = false,
    val downloadQuality: AudioQuality = AudioQuality.ZS,
    val fridayRadarNotifications: Boolean = false,
    val eqEnabled: Boolean = false,
    val eqPreset: EQPreset = EQPreset.FLAT,
    val eqBands: List<Double> = EQPreset.FLAT.bands,
    val bassBoostDb: Double = 0.0,
    val audioCacheMaxMb: Int = 2048,
    val zsQualityEnhancement: Boolean = true,
    val zsQualityProfile: String = "signature"
)

class LibraryRepository(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val primaryFile = File(context.filesDir, "library.json")
    private val backupFile = File(context.filesDir, "library.backup.json")
    private val sessionFile = File(context.filesDir, "session.json")

    private val _library = MutableStateFlow(readLibrarySync())
    val library: StateFlow<LibraryPayload> = _library.asStateFlow()

    private val _prefs = MutableStateFlow(UserPrefs())
    val prefs: StateFlow<UserPrefs> = _prefs.asStateFlow()

    /** Bumped on every local change (never on a cloud merge), so the account can sync it. */
    private val _localChanges = MutableStateFlow(0L)
    val localChanges: StateFlow<Long> = _localChanges.asStateFlow()
    @Volatile private var applyingCloud = false
    private val syncPrefs = context.getSharedPreferences("zs_sync", Context.MODE_PRIVATE)

    /** Last local change of a setting: settings from the cloud win only when they are newer. */
    val lastPrefsChangeAtMs: Long
        get() = syncPrefs.getLong("prefsChangedAt", 0L)

    private object Keys {
        val THEME = stringPreferencesKey("zs.theme")
        val WIFI_QUALITY = stringPreferencesKey("zs.wifiQuality")
        val CELL_QUALITY = stringPreferencesKey("zs.cellularQuality")
        val NORMALIZE = booleanPreferencesKey("zs.normalizeVolume")
        val AUTOPLAY = booleanPreferencesKey("zs.autoplay")
        val CROSSFADE = doublePreferencesKey("zs.crossfade")
        val SPEED = doublePreferencesKey("zs.speed")
        val REPEAT = stringPreferencesKey("zs.repeat")
        val SHUFFLE = booleanPreferencesKey("zs.shuffle")
        val OFFLINE_MODE = booleanPreferencesKey("zs.offlineMode")
        val DOWNLOAD_QUALITY = stringPreferencesKey("zs.downloadQuality")
        val FRIDAY_RADAR_NOTIF = booleanPreferencesKey("zs.fridayRadarNotif")
        val EQ_ENABLED = booleanPreferencesKey("zs.eqEnabled")
        val EQ_PRESET = stringPreferencesKey("zs.eqPreset")
        val EQ_BANDS = stringPreferencesKey("zs.eqBands")
        val BASS_BOOST = doublePreferencesKey("zs.bassBoost")
        val AUDIO_CACHE_MB = androidx.datastore.preferences.core.intPreferencesKey("zs.audioCacheMaxMb")
        val ZS_QUALITY_ENHANCEMENT = booleanPreferencesKey("zs.zsQualityEnhancement")
        val ZS_QUALITY_PROFILE = stringPreferencesKey("zs.zsQualityProfile")
    }

    init {
        scope.launch {
            val map = runCatching { context.dataStore.data.first() }.getOrNull() ?: return@launch
            _prefs.value = UserPrefs(
                themeMode = map[Keys.THEME]?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() } ?: AppThemeMode.AMOLED,
                wifiQuality = map[Keys.WIFI_QUALITY]?.let { runCatching { AudioQuality.valueOf(it) }.getOrNull() } ?: AudioQuality.ZS,
                cellularQuality = map[Keys.CELL_QUALITY]?.let { runCatching { AudioQuality.valueOf(it) }.getOrNull() } ?: AudioQuality.AUTO,
                normalizeVolume = map[Keys.NORMALIZE] ?: true,
                autoplay = map[Keys.AUTOPLAY] ?: true,
                crossfadeSeconds = map[Keys.CROSSFADE] ?: 0.0,
                playbackSpeed = map[Keys.SPEED] ?: 1.0,
                repeatMode = map[Keys.REPEAT]?.let { runCatching { RepeatMode.valueOf(it) }.getOrNull() } ?: RepeatMode.OFF,
                shuffle = map[Keys.SHUFFLE] ?: false,
                offlineMode = map[Keys.OFFLINE_MODE] ?: false,
                downloadQuality = map[Keys.DOWNLOAD_QUALITY]?.let { runCatching { AudioQuality.valueOf(it) }.getOrNull() }
                    ?.takeIf { it != AudioQuality.AUTO } ?: AudioQuality.ZS,
                fridayRadarNotifications = map[Keys.FRIDAY_RADAR_NOTIF] ?: false,
                eqEnabled = map[Keys.EQ_ENABLED] ?: false,
                eqPreset = map[Keys.EQ_PRESET]?.let { runCatching { EQPreset.valueOf(it) }.getOrNull() } ?: EQPreset.FLAT,
                eqBands = map[Keys.EQ_BANDS]?.split(",")?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 6 } ?: EQPreset.FLAT.bands,
                bassBoostDb = map[Keys.BASS_BOOST] ?: 0.0,
                audioCacheMaxMb = AudioDiskCache.normalizeCapMb(map[Keys.AUDIO_CACHE_MB] ?: AudioDiskCache.DEFAULT_MAX_MB),
                zsQualityEnhancement = map[Keys.ZS_QUALITY_ENHANCEMENT] ?: true,
                zsQualityProfile = map[Keys.ZS_QUALITY_PROFILE] ?: "signature"
            )
        }
    }

    private fun readLibrarySync(): LibraryPayload {
        for (file in listOf(primaryFile, backupFile)) {
            if (file.exists() && file.length() > 2) {
                val parsed = runCatching { json.decodeFromString<LibraryPayload>(file.readText()) }.getOrNull()
                if (parsed != null) return parsed
            }
        }
        return LibraryPayload()
    }

    private fun mutateLibrary(transform: (LibraryPayload) -> LibraryPayload) {
        _library.update { cur ->
            val next = transform(cur)
            scope.launch { persistLibrary(next) }
            next
        }
        if (!applyingCloud) _localChanges.update { it + 1 }
    }

    /** Merges the cloud library into this one without duplicates (union of likes, playlists, saved, recents). */
    fun mergeCloudBackup(remote: ZsoundPortableBackup, applyPreferences: Boolean) {
        applyingCloud = true
        try {
            importPortableBackup(
                remote.copy(playLog = emptyList(), preferences = remote.preferences.takeIf { applyPreferences })
            )
            mutateLibrary { cur ->
                val seen = cur.playLog.mapTo(HashSet()) { "${it.track.id}|${it.atMs / 1000}" }
                val extra = remote.playLog.filter { seen.add("${it.track.id}|${it.atMs / 1000}") }
                cur.copy(playLog = (cur.playLog + extra).sortedBy { it.atMs }.takeLast(2000))
            }
        } finally {
            applyingCloud = false
        }
    }

    private fun persistLibrary(payload: LibraryPayload) {
        runCatching {
            val encoded = json.encodeToString(payload)
            val tmp = File(context.filesDir, "library.json.tmp")
            tmp.writeText(encoded)
            tmp.renameTo(primaryFile)
            backupFile.writeText(encoded)
        }
    }

    fun updatePrefs(transform: (UserPrefs) -> UserPrefs) {
        if (!applyingCloud) {
            syncPrefs.edit().putLong("prefsChangedAt", System.currentTimeMillis()).apply()
            _localChanges.update { it + 1 }
        }
        _prefs.update { cur ->
            val next = transform(cur)
            scope.launch {
                runCatching {
                    context.dataStore.edit { p ->
                        p[Keys.THEME] = next.themeMode.name
                        p[Keys.WIFI_QUALITY] = next.wifiQuality.name
                        p[Keys.CELL_QUALITY] = next.cellularQuality.name
                        p[Keys.NORMALIZE] = next.normalizeVolume
                        p[Keys.AUTOPLAY] = next.autoplay
                        p[Keys.CROSSFADE] = next.crossfadeSeconds
                        p[Keys.SPEED] = next.playbackSpeed
                        p[Keys.REPEAT] = next.repeatMode.name
                        p[Keys.SHUFFLE] = next.shuffle
                        p[Keys.OFFLINE_MODE] = next.offlineMode
                        p[Keys.DOWNLOAD_QUALITY] = next.downloadQuality.name
                        p[Keys.FRIDAY_RADAR_NOTIF] = next.fridayRadarNotifications
                        p[Keys.EQ_ENABLED] = next.eqEnabled
                        p[Keys.EQ_PRESET] = next.eqPreset.name
                        p[Keys.EQ_BANDS] = next.eqBands.joinToString(",")
                        p[Keys.BASS_BOOST] = next.bassBoostDb
                        p[Keys.AUDIO_CACHE_MB] = next.audioCacheMaxMb
                        p[Keys.ZS_QUALITY_ENHANCEMENT] = next.zsQualityEnhancement
                        p[Keys.ZS_QUALITY_PROFILE] = next.zsQualityProfile
                    }
                }
            }
            next
        }
    }

    fun isLiked(trackId: String): Boolean = _library.value.likes.any { it.id == trackId }

    fun toggleLike(track: Track): Boolean {
        val nowLiked = !isLiked(track.id)
        mutateLibrary { cur ->
            val nextLikes = if (nowLiked) {
                listOf(track) + cur.likes.filter { it.id != track.id }
            } else {
                cur.likes.filter { it.id != track.id }
            }
            val nextRec = RecommendationEngine.recordLike(track, nowLiked, cur.recommendationState)
            cur.copy(likes = nextLikes, recommendationState = nextRec)
        }
        return nowLiked
    }

    fun isSaved(id: String): Boolean = _library.value.saved.any { it.id == id }

    fun toggleSave(item: CollectionItem): Boolean {
        val nowSaved = !isSaved(item.id)
        mutateLibrary { cur ->
            val nextSaved = if (nowSaved) {
                listOf(item) + cur.saved.filter { it.id != item.id }
            } else {
                cur.saved.filter { it.id != item.id }
            }
            cur.copy(saved = nextSaved)
        }
        return nowSaved
    }

    fun recordTrackPlay(track: Track) {
        mutateLibrary { cur ->
            val nextRecents = (listOf(track) + cur.recents.filter { it.id != track.id }).take(120)
            cur.copy(recents = nextRecents)
        }
    }

    fun recordListen(track: Track, seconds: Int) {
        if (seconds < 1) return
        mutateLibrary { cur ->
            val rec = PlayRecord(track = track, secs = seconds)
            val nextLog = (cur.playLog + rec).takeLast(2000)
            val isFull = seconds >= 30 || (track.seconds > 0 && seconds >= track.seconds * 0.6)
            val nextRec = if (isFull) {
                RecommendationEngine.recordFullListen(track, cur.recommendationState)
            } else {
                cur.recommendationState
            }
            cur.copy(playLog = nextLog, recommendationState = nextRec)
        }
    }

    fun recordEarlySkip(track: Track) {
        mutateLibrary { cur ->
            val nextRec = RecommendationEngine.recordEarlySkip(track, cur.recommendationState)
            cur.copy(recommendationState = nextRec)
        }
    }

    fun addSearchQuery(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val item = RecentSearchItem.forQuery(q)
        mutateLibrary { cur ->
            val next = (listOf(item) + cur.recentSearchItems.filter { it.id != item.id }).take(20)
            cur.copy(recentSearchItems = next)
        }
    }

    fun recordSearchTrack(track: Track) {
        val item = RecentSearchItem.forTrack(track)
        mutateLibrary { cur ->
            val next = (listOf(item) + cur.recentSearchItems.filter { it.id != item.id }).take(20)
            cur.copy(recentSearchItems = next)
        }
    }

    fun recordSearchCollection(col: CollectionItem) {
        val item = RecentSearchItem.forCollection(col)
        mutateLibrary { cur ->
            val next = (listOf(item) + cur.recentSearchItems.filter { it.id != item.id }).take(20)
            cur.copy(recentSearchItems = next)
        }
    }

    fun removeRecentSearchItem(id: String) {
        mutateLibrary { cur ->
            cur.copy(recentSearchItems = cur.recentSearchItems.filter { it.id != id })
        }
    }

    fun clearSearches() {
        mutateLibrary { it.copy(recentSearchItems = emptyList()) }
    }

    fun createPlaylist(title: String, initialTrack: Track? = null): LocalPlaylist {
        val clean = title.trim().ifEmpty { "Ma playlist n° ${_library.value.playlists.size + 1}" }
        val pl = LocalPlaylist(
            id = "zs-${UUID.randomUUID().toString().take(8)}",
            title = clean,
            tracks = initialTrack?.let { listOf(it) } ?: emptyList()
        )
        mutateLibrary { cur -> cur.copy(playlists = listOf(pl) + cur.playlists) }
        return pl
    }

    fun importPlaylist(title: String, tracks: List<Track>): LocalPlaylist {
        val clean = title.trim().ifEmpty { "Playlist importée" }
        val unique = tracks.distinctBy { it.id }
        val pl = LocalPlaylist(
            id = "zs-${UUID.randomUUID().toString().take(8)}",
            title = clean,
            tracks = unique
        )
        mutateLibrary { cur -> cur.copy(playlists = listOf(pl) + cur.playlists) }
        return pl
    }

    fun artistListenCount(artistName: String, artistId: String?): Int {
        val norm = artistName.lowercase().trim()
        val ids = HashSet<String>()
        var hits = 0
        for (rec in _library.value.playLog) {
            val matchId = !artistId.isNullOrBlank() &&
                (rec.track.artistId == artistId || rec.track.resolvedArtists.any { it.browseId == artistId })
            val matchName = norm.isNotEmpty() &&
                rec.track.resolvedArtists.any { it.name.lowercase().trim() == norm }
            if (matchId || matchName) {
                hits += 1
                ids.add(rec.track.id)
            }
        }
        return maxOf(ids.size, hits.coerceAtMost(ids.size))
    }

    fun addTrackToPlaylist(track: Track, playlistId: String): Boolean {
        var added = false
        mutateLibrary { cur ->
            val next = cur.playlists.map { pl ->
                if (pl.id == playlistId && pl.tracks.none { it.id == track.id }) {
                    added = true
                    pl.copy(tracks = pl.tracks + track)
                } else pl
            }
            cur.copy(playlists = next)
        }
        return added
    }

    fun saveHomeCache(shelves: List<Shelf>) {
        if (shelves.isEmpty()) return
        mutateLibrary { it.copy(cachedHomeShelves = shelves, cachedHomeAtMs = System.currentTimeMillis()) }
    }

    fun zsMixes(): List<ZSMix> {
        val cur = _library.value
        val pool = (cur.likes + cur.recents).distinctBy { RecommendationEngine.primaryArtist(it) }
        val palette = listOf("2A5BF0", "1C3FB8", "4A63E0", "2D3F8F", "3B4FC9", "1F5FB0")
        return pool.take(6).mapIndexed { idx, seed ->
            val name = RecommendationEngine.primaryArtistDisplay(seed).ifEmpty { seed.title }
            ZSMix(
                id = "zs-mix-${idx + 1}",
                index = idx + 1,
                title = "ZS Mix ${idx + 1}",
                subtitle = "Avec $name et plus",
                thumbnail = seed.thumbnail,
                seed = seed,
                accentHex = palette[idx % palette.size]
            )
        }
    }

    fun importPortableBackup(backup: ZsoundPortableBackup): Triple<Int, Int, List<Track>> {
        var addedLikes = 0
        var addedPlaylists = 0
        mutateLibrary { cur ->
            val likeIds = cur.likes.mapTo(HashSet()) { it.id }
            val newLikes = backup.likes.filterNot { likeIds.contains(it.id) }
            addedLikes = newLikes.size
            val plIds = cur.playlists.mapTo(HashSet()) { it.id }
            val newPlaylists = backup.playlists.filterNot { plIds.contains(it.id) }
            addedPlaylists = newPlaylists.size
            val savedIds = cur.saved.mapTo(HashSet()) { it.id }
            val newSaved = backup.saved.filterNot { savedIds.contains(it.id) }
            val recentIds = cur.recents.mapTo(HashSet()) { it.id }
            val newRecents = backup.recents.filterNot { recentIds.contains(it.id) }
            cur.copy(
                likes = newLikes + cur.likes,
                playlists = newPlaylists + cur.playlists,
                saved = newSaved + cur.saved,
                recents = (cur.recents + newRecents).take(120),
                dislikedTrackIds = (cur.dislikedTrackIds + backup.dislikedTrackIds).distinct(),
                playLog = (cur.playLog + backup.playLog).takeLast(2000)
            )
        }
        backup.preferences?.let { bp ->
            updatePrefs { p ->
                p.copy(
                    themeMode = BackupManager.parseTheme(backup.theme) ?: p.themeMode,
                    wifiQuality = BackupManager.parseQuality(bp.wifiQuality) ?: p.wifiQuality,
                    cellularQuality = BackupManager.parseQuality(bp.cellularQuality) ?: p.cellularQuality,
                    normalizeVolume = bp.normalizeVolume ?: p.normalizeVolume,
                    autoplay = bp.autoplay ?: p.autoplay,
                    crossfadeSeconds = bp.crossfadeSeconds ?: p.crossfadeSeconds,
                    playbackSpeed = bp.playbackSpeed ?: p.playbackSpeed,
                    downloadQuality = BackupManager.parseQuality(bp.downloadQuality)?.takeIf { it != AudioQuality.AUTO } ?: p.downloadQuality,
                    fridayRadarNotifications = bp.fridayRadarNotifications ?: p.fridayRadarNotifications,
                    eqEnabled = bp.eqEnabled ?: p.eqEnabled,
                    eqPreset = BackupManager.parseEQPreset(bp.eqPreset) ?: p.eqPreset,
                    eqBands = bp.eqBands?.takeIf { it.size == 6 } ?: p.eqBands,
                    bassBoostDb = bp.bassBoostDb ?: p.bassBoostDb,
                    zsQualityEnhancement = bp.zsQualityEnhancement ?: p.zsQualityEnhancement,
                    zsQualityProfile = bp.zsQualityProfile ?: p.zsQualityProfile
                )
            }
        }
        return Triple(addedLikes, addedPlaylists, backup.downloadedTrackManifest)
    }

    fun saveSession(session: SavedSession) {
        scope.launch {
            runCatching { sessionFile.writeText(json.encodeToString(session)) }
        }
    }

    fun loadSession(): SavedSession? {
        if (!sessionFile.exists()) return null
        return runCatching { json.decodeFromString<SavedSession>(sessionFile.readText()) }.getOrNull()
    }
}
