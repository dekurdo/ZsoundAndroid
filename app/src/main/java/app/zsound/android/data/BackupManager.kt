package app.zsound.android.data

import android.content.Context
import app.zsound.android.model.AppThemeMode
import app.zsound.android.model.AudioQuality
import app.zsound.android.model.CollectionItem
import app.zsound.android.model.LocalPlaylist
import app.zsound.android.model.PlayRecord
import app.zsound.android.model.RecentSearchItem
import app.zsound.android.model.RecommendationState
import app.zsound.android.model.Track
import app.zsound.android.player.EQPreset
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
data class ZsoundPortablePreferences(
    val wifiQuality: String? = null,
    val cellularQuality: String? = null,
    val normalizeVolume: Boolean? = null,
    val autoplay: Boolean? = null,
    val crossfadeSeconds: Double? = null,
    val playbackSpeed: Double? = null,
    val downloadQuality: String? = null,
    val fridayRadarNotifications: Boolean? = null,
    val eqEnabled: Boolean? = null,
    val eqPreset: String? = null,
    val eqBands: List<Double>? = null,
    val bassBoostDb: Double? = null,
    val zsQualityEnhancement: Boolean? = null,
    val zsQualityProfile: String? = null,
    val pseudo: String? = null
)

@Serializable
data class ZsoundPortableBackup(
    val schemaVersion: Int = 4,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val theme: String? = null,
    val likes: List<Track> = emptyList(),
    val recents: List<Track> = emptyList(),
    val recentCols: List<CollectionItem> = emptyList(),
    val playlists: List<LocalPlaylist> = emptyList(),
    val saved: List<CollectionItem> = emptyList(),
    val recentSearchItems: List<RecentSearchItem> = emptyList(),
    val playLog: List<PlayRecord> = emptyList(),
    val dislikedTrackIds: List<String> = emptyList(),
    val recommendationState: RecommendationState = RecommendationState(),
    val preferences: ZsoundPortablePreferences? = null,
    val downloadedTrackManifest: List<Track> = emptyList()
) {
    val hasMeaningfulData: Boolean
        get() = likes.isNotEmpty() || playlists.isNotEmpty() || saved.isNotEmpty() ||
            recents.isNotEmpty() || playLog.isNotEmpty() || downloadedTrackManifest.isNotEmpty()
}

/**
 * Handles Android Auto Backup reinstall detection (via `noBackupFilesDir`)
 * and cross-platform `.zsound` / `.json` manual backup export & import.
 */
object BackupManager {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private fun installFlagFile(context: Context): File = File(context.noBackupFilesDir, "zs_installed.flag")

    fun detectAutoBackupRestore(context: Context, library: LibraryPayload, manifestTracks: List<Track>): Boolean {
        val flag = installFlagFile(context)
        if (flag.exists()) return false
        runCatching { flag.writeText(System.currentTimeMillis().toString()) }
        return library.likes.isNotEmpty() || library.playlists.isNotEmpty() ||
            library.saved.isNotEmpty() || library.recents.isNotEmpty() || manifestTracks.isNotEmpty()
    }

    fun buildPortableBackup(
        library: LibraryPayload,
        prefs: UserPrefs,
        downloadedTracks: List<Track>
    ): ZsoundPortableBackup = ZsoundPortableBackup(
        schemaVersion = 4,
        updatedAtMs = System.currentTimeMillis(),
        theme = prefs.themeMode.name.lowercase(Locale.ROOT),
        likes = library.likes,
        recents = library.recents,
        recentCols = library.recentCols,
        playlists = library.playlists,
        saved = library.saved,
        recentSearchItems = library.recentSearchItems,
        playLog = library.playLog,
        dislikedTrackIds = library.dislikedTrackIds,
        recommendationState = library.recommendationState,
        preferences = ZsoundPortablePreferences(
            wifiQuality = prefs.wifiQuality.name.lowercase(Locale.ROOT),
            cellularQuality = prefs.cellularQuality.name.lowercase(Locale.ROOT),
            normalizeVolume = prefs.normalizeVolume,
            autoplay = prefs.autoplay,
            crossfadeSeconds = prefs.crossfadeSeconds,
            playbackSpeed = prefs.playbackSpeed,
            downloadQuality = prefs.downloadQuality.name.lowercase(Locale.ROOT),
            fridayRadarNotifications = prefs.fridayRadarNotifications,
            eqEnabled = prefs.eqEnabled,
            eqPreset = prefs.eqPreset.name.lowercase(Locale.ROOT),
            eqBands = prefs.eqBands,
            bassBoostDb = prefs.bassBoostDb,
            zsQualityEnhancement = prefs.zsQualityEnhancement,
            zsQualityProfile = prefs.zsQualityProfile,
            pseudo = prefs.pseudo
        ),
        downloadedTrackManifest = downloadedTracks
    )

    fun exportToFile(context: Context, backup: ZsoundPortableBackup): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val outFile = File(dir, "Zsound-backup-$stamp.zsound")
        outFile.writeText(json.encodeToString(backup), Charsets.UTF_8)
        return outFile
    }

    fun decodeBackup(rawText: String): ZsoundPortableBackup? =
        runCatching { json.decodeFromString<ZsoundPortableBackup>(rawText) }.getOrNull()

    fun parseTheme(raw: String?): AppThemeMode? = when (raw?.lowercase(Locale.ROOT)) {
        "oled", "amoled" -> AppThemeMode.AMOLED
        "zsound" -> AppThemeMode.ZSOUND
        else -> null
    }

    fun parseQuality(raw: String?): AudioQuality? = when (raw?.lowercase(Locale.ROOT)) {
        "auto" -> AudioQuality.AUTO
        "low" -> AudioQuality.LOW
        "normal" -> AudioQuality.NORMAL
        "zs" -> AudioQuality.ZS
        else -> null
    }

    fun parseEQPreset(raw: String?): EQPreset? = when (raw?.lowercase(Locale.ROOT)) {
        "flat" -> EQPreset.FLAT
        "bassboost", "bass_boost" -> EQPreset.BASS_BOOST
        "pop" -> EQPreset.POP
        "rock" -> EQPreset.ROCK
        "hiphop", "hip_hop" -> EQPreset.HIP_HOP
        "electronic" -> EQPreset.ELECTRONIC
        "vocal" -> EQPreset.VOCAL
        "acoustic" -> EQPreset.ACOUSTIC
        "latenight", "late_night" -> EQPreset.LATE_NIGHT
        "custom" -> EQPreset.CUSTOM
        else -> null
    }
}
