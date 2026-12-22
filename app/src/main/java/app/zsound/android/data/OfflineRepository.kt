package app.zsound.android.data

import android.content.Context
import app.zsound.android.model.AudioQuality
import app.zsound.android.model.LyricsResult
import app.zsound.android.model.OfflineLibraryIndex
import app.zsound.android.model.OfflineTrackEntry
import app.zsound.android.model.ResolvedStream
import app.zsound.android.model.Track
import app.zsound.android.model.sizedThumb
import app.zsound.android.player.ZsTrackDuration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

data class BatchDownloadStatus(
    val downloaded: Int,
    val total: Int,
    val isDownloading: Boolean,
    val progress: Float
)

class OfflineRepository(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val offlineDir = File(context.filesDir, "offline").apply { mkdirs() }
    private val indexFile = File(offlineDir, "offline_library.json")
    private val manifestFile = File(context.filesDir, "offline_manifest.json")
    private val downloadJobs = ConcurrentHashMap<String, Job>()

    private val _entries = MutableStateFlow(loadIndexSync())
    val entries: StateFlow<List<OfflineTrackEntry>> = _entries.asStateFlow()

    fun loadSavedManifestTracks(): List<Track> {
        if (!manifestFile.exists() || manifestFile.length() <= 2) return emptyList()
        return runCatching { json.decodeFromString<List<Track>>(manifestFile.readText()) }.getOrDefault(emptyList())
    }

    private fun saveManifestTracks(list: List<OfflineTrackEntry>) {
        runCatching {
            val tracks = list.map { it.track }
            manifestFile.writeText(json.encodeToString(tracks))
        }
    }

    private val _activeProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val activeProgress: StateFlow<Map<String, Float>> = _activeProgress.asStateFlow()

    private val _totalBytes = MutableStateFlow(_entries.value.sumOf { it.totalBytes })
    val totalBytes: StateFlow<Long> = _totalBytes.asStateFlow()

    fun isDownloaded(trackId: String): Boolean = getLocalAudioFile(trackId) != null

    fun isDownloading(trackId: String): Boolean = _activeProgress.value.containsKey(trackId)

    fun getEntry(trackId: String): OfflineTrackEntry? =
        _entries.value.firstOrNull { it.track.id == trackId }

    fun getLocalAudioFile(trackId: String): File? {
        val entry = getEntry(trackId) ?: return null
        val file = File(offlineDir, entry.audioFileName)
        return file.takeIf { it.exists() && it.length() > 1024L }
    }

    fun getLocalCoverFile(trackId: String): File? {
        val name = getEntry(trackId)?.coverFileName ?: return null
        val file = File(offlineDir, name)
        return file.takeIf { it.exists() && it.length() > 0L }
    }

    fun getLocalLyrics(trackId: String): LyricsResult? {
        val name = getEntry(trackId)?.lyricsFileName ?: return null
        val file = File(offlineDir, name)
        if (!file.exists()) return null
        return runCatching { json.decodeFromString<LyricsResult>(file.readText()) }.getOrNull()
    }

    fun batchStatus(tracks: List<Track>): BatchDownloadStatus {
        if (tracks.isEmpty()) return BatchDownloadStatus(0, 0, false, 0f)
        val entryIds = _entries.value.mapTo(HashSet()) { it.track.id }
        val progMap = _activeProgress.value
        var done = 0
        var active = 0
        var sum = 0f
        for (t in tracks) {
            if (entryIds.contains(t.id)) {
                done++
                sum += 1f
            } else {
                val p = progMap[t.id]
                if (p != null) {
                    active++
                    sum += p.coerceIn(0.02f, 0.99f)
                }
            }
        }
        return BatchDownloadStatus(
            downloaded = done,
            total = tracks.size,
            isDownloading = active > 0,
            progress = (sum / tracks.size.toFloat()).coerceIn(0f, 1f)
        )
    }

    fun searchOffline(query: String): List<Track> = filterOfflineTracks(_entries.value, query)

    fun downloadTrack(track: Track, quality: AudioQuality, onStatus: ((String) -> Unit)? = null) {
        if (track.id.isBlank()) return
        if (isDownloaded(track.id)) {
            onStatus?.invoke("Déjà téléchargé hors-ligne")
            return
        }
        if (isDownloading(track.id)) {
            cancelDownload(track.id)
            onStatus?.invoke("Téléchargement annulé")
            return
        }
        val effectiveQuality = if (quality == AudioQuality.AUTO) AudioQuality.ZS else quality
        _activeProgress.update { it + (track.id to 0.02f) }
        val job = scope.launch {
            val ok = performDownload(track, effectiveQuality, onStatus)
            if (!ok) {
                File(offlineDir, "${safeFileId(track.id)}.part").delete()
            }
        }
        downloadJobs[track.id] = job
    }

    fun downloadBatch(tracks: List<Track>, quality: AudioQuality, onStatus: ((String) -> Unit)? = null) {
        val pending = tracks.distinctBy { it.id }.filter { !isDownloaded(it.id) && !isDownloading(it.id) }
        if (pending.isEmpty()) {
            onStatus?.invoke("Tout est déjà disponible hors-ligne")
            return
        }
        val effectiveQuality = if (quality == AudioQuality.AUTO) AudioQuality.ZS else quality
        _activeProgress.update { map ->
            val mutable = map.toMutableMap()
            pending.forEach { mutable[it.id] = 0.01f }
            mutable
        }
        onStatus?.invoke("Téléchargement de ${pending.size} titre${if (pending.size > 1) "s" else ""}…")
        scope.launch {
            var count = 0
            for (t in pending) {
                if (_activeProgress.value.containsKey(t.id)) {
                    if (performDownload(t, effectiveQuality, null)) {
                        count++
                    }
                }
            }
            if (count > 0) {
                onStatus?.invoke("$count titre${if (count > 1) "s" else ""} prêt${if (count > 1) "s" else ""} hors-ligne")
            }
        }
    }

    fun cancelDownload(trackId: String) {
        downloadJobs.remove(trackId)?.cancel()
        _activeProgress.update { it - trackId }
        File(offlineDir, "${safeFileId(trackId)}.part").delete()
    }

    fun deleteTrack(trackId: String) {
        cancelDownload(trackId)
        val cur = _entries.value
        val victim = cur.firstOrNull { it.track.id == trackId } ?: return
        removeFiles(victim)
        val next = cur.filterNot { it.track.id == trackId }
        _entries.value = next
        _totalBytes.value = next.sumOf { it.totalBytes }
        scope.launch {
            persistIndex(next)
            saveManifestTracks(next)
        }
    }

    fun deleteAll() {
        downloadJobs.values.forEach { it.cancel() }
        downloadJobs.clear()
        _activeProgress.value = emptyMap()
        offlineDir.listFiles()?.forEach { f ->
            if (f.name != "offline_library.json") f.delete()
        }
        _entries.value = emptyList()
        _totalBytes.value = 0L
        scope.launch {
            persistIndex(emptyList())
            saveManifestTracks(emptyList())
        }
    }

    private suspend fun performDownload(
        track: Track,
        quality: AudioQuality,
        onStatus: ((String) -> Unit)?
    ): Boolean {
        val tid = track.id
        val safeId = safeFileId(tid)
        val partFile = File(offlineDir, "$safeId.part")
        return try {
            // Same official song as playback: YouTube Music's Titre / Vidéo pairing first.
            val known = ZsOfficialAudio.ref(tid)
            val song = if (known != null) null else YouTubeClient.officialVersion(track)
            val streamTid = known?.id ?: song?.id ?: tid
            val resolved = YouTubeClient.resolveAudio(streamTid)
            if (song != null) {
                val seconds = ZsTrackDuration.trueEnd(resolved.durationSeconds, song.seconds) ?: 0.0
                ZsOfficialAudio.remember(tid, song.id, if (song.id == tid) 0.0 else seconds, song)
            }
            val directFormats = resolved.formats.filter { !it.isHLS }
            val source = ResolvedStream(
                formats = directFormats.ifEmpty { resolved.formats },
                loudnessDb = resolved.loudnessDb,
                expiresAtMs = resolved.expiresAtMs,
                durationSeconds = resolved.durationSeconds
            )
            val (fmt, effective) = YouTubeClient.pickFormat(source, quality, isCellular = false)
                ?: throw IllegalStateException("Aucun flux téléchargeable disponible")
            if (fmt.isHLS) throw IllegalStateException("Flux HLS non téléchargeable")

            val ext = when {
                fmt.isLossless && fmt.codec.equals("FLAC", ignoreCase = true) -> "flac"
                fmt.codec.equals("Opus", ignoreCase = true) -> "webm"
                else -> "m4a"
            }
            val audioFileName = "$safeId.$ext"
            val finalAudioFile = File(offlineDir, audioFileName)

            val ua = fmt.userAgent.ifBlank { YouTubeClient.PRODUCER_USER_AGENT }
            val req = Request.Builder().url(fmt.url).header("User-Agent", ua).build()

            var received = 0L
            YouTubeClient.okHttp.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    throw IllegalStateException("Erreur HTTP ${res.code} pendant le téléchargement")
                }
                val body = res.body ?: throw IllegalStateException("Réponse vide")
                val expected = body.contentLength().coerceAtLeast(fmt.contentLength)
                partFile.delete()
                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buf = ByteArray(32 * 1024)
                        var lastEmitAt = 0L
                        var lastProg = 0.02f
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            received += n
                            val frac = if (expected > 0L) {
                                (0.05f + 0.87f * (received.toFloat() / expected.toFloat())).coerceIn(0.05f, 0.92f)
                            } else {
                                (lastProg + 0.02f).coerceAtMost(0.90f)
                            }
                            val now = System.currentTimeMillis()
                            if (frac - lastProg >= 0.02f || now - lastEmitAt >= 110L) {
                                lastProg = frac
                                lastEmitAt = now
                                _activeProgress.update { it + (tid to frac) }
                            }
                        }
                    }
                }
            }
            if (received <= 2048L) throw IllegalStateException("Fichier audio incomplet")
            if (finalAudioFile.exists()) finalAudioFile.delete()
            if (!partFile.renameTo(finalAudioFile)) {
                partFile.copyTo(finalAudioFile, overwrite = true)
                partFile.delete()
            }

            _activeProgress.update { it + (tid to 0.94f) }

            // The file is the official song: so are its title, cover and length.
            val shown = ZsOfficialAudio.display(track)
            val (coverPair, lyricsPair) = coroutineScope {
                val c = async { downloadCover(shown, safeId) }
                val l = async { downloadLyrics(shown, safeId) }
                c.await() to l.await()
            }

            val resolvedTrack = if (shown.seconds > 0) shown else {
                val d = ((fmt.durationSeconds ?: resolved.durationSeconds) ?: 0.0).toInt()
                shown.copy(seconds = d)
            }

            val entry = OfflineTrackEntry(
                track = resolvedTrack,
                audioFileName = audioFileName,
                coverFileName = coverPair.first,
                lyricsFileName = lyricsPair.first,
                codec = fmt.codec,
                kbps = fmt.kbps,
                sampleRate = fmt.sampleRate,
                quality = effective,
                audioBytes = received,
                coverBytes = coverPair.second,
                lyricsBytes = lyricsPair.second,
                downloadedAtMs = System.currentTimeMillis(),
                bitDepth = fmt.bitDepth
            )

            val updated = listOf(entry) + _entries.value.filterNot { it.track.id == tid }
            _entries.value = updated
            _totalBytes.value = updated.sumOf { it.totalBytes }
            persistIndex(updated)
            onStatus?.invoke("Téléchargé hors-ligne")
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            onStatus?.invoke(t.message ?: "Échec du téléchargement")
            false
        } finally {
            downloadJobs.remove(tid)
            _activeProgress.update { it - tid }
            partFile.delete()
        }
    }

    /** Official title, artists and cover on earlier downloads; the audio file and its length stay as they are. */
    suspend fun applyOfficialMetadata() = withContext(Dispatchers.IO) {
        for (entry in _entries.value) {
            val old = entry.track
            val shown = ZsOfficialAudio.display(old).copy(seconds = old.seconds)
            if (shown == old) continue
            val cover = if (shown.thumbnail != old.thumbnail) downloadCover(shown, safeFileId(old.id)) else null to 0L
            if (cover.first == null && shown.thumbnail != old.thumbnail) continue // no network: next launch
            _entries.update { list ->
                list.map {
                    if (it.track.id != old.id) it
                    else if (cover.first == null) it.copy(track = shown)
                    else it.copy(track = shown, coverFileName = cover.first, coverBytes = cover.second)
                }
            }
            persistIndex(_entries.value)
        }
        _totalBytes.value = _entries.value.sumOf { it.totalBytes }
    }

    private fun downloadCover(track: Track, safeId: String): Pair<String?, Long> {
        val url = sizedThumb(track.thumbnail, 544)
        if (url.isBlank()) return null to 0L
        return runCatching {
            val req = Request.Builder().url(url).build()
            YouTubeClient.okHttp.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null to 0L
                val bytes = res.body?.bytes() ?: return@use null to 0L
                if (bytes.isEmpty()) return@use null to 0L
                val name = "$safeId.cover.jpg"
                File(offlineDir, name).writeBytes(bytes)
                name to bytes.size.toLong()
            }
        }.getOrDefault(null to 0L)
    }

    private suspend fun downloadLyrics(track: Track, safeId: String): Pair<String?, Long> {
        val res = runCatching { LyricsClient.fetch(track) }.getOrNull() ?: return null to 0L
        if (res.synced.isNullOrEmpty() && res.plain.isNullOrBlank()) return null to 0L
        return runCatching {
            val encoded = json.encodeToString(res)
            val name = "$safeId.lyrics.json"
            val f = File(offlineDir, name)
            f.writeText(encoded)
            name to f.length()
        }.getOrDefault(null to 0L)
    }

    private fun loadIndexSync(): List<OfflineTrackEntry> {
        if (!indexFile.exists() || indexFile.length() <= 2L) return emptyList()
        val parsed = runCatching {
            json.decodeFromString<OfflineLibraryIndex>(indexFile.readText())
        }.getOrNull() ?: return emptyList()
        return parsed.entries.filter { entry ->
            File(offlineDir, entry.audioFileName).let { it.exists() && it.length() > 1024L }
        }
    }

    private suspend fun persistIndex(list: List<OfflineTrackEntry>) = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = json.encodeToString(OfflineLibraryIndex(schemaVersion = 1, entries = list))
            val tmp = File(offlineDir, "offline_library.json.tmp")
            tmp.writeText(encoded)
            if (indexFile.exists()) indexFile.delete()
            tmp.renameTo(indexFile)
        }
        saveManifestTracks(list)
    }

    private fun removeFiles(entry: OfflineTrackEntry) {
        File(offlineDir, entry.audioFileName).delete()
        entry.coverFileName?.let { File(offlineDir, it).delete() }
        entry.lyricsFileName?.let { File(offlineDir, it).delete() }
    }

    private fun safeFileId(raw: String): String {
        val cleaned = raw.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")
        return cleaned.ifBlank { "track_${raw.hashCode()}" }
    }

    companion object {
        fun filterOfflineTracks(entries: List<OfflineTrackEntry>, query: String): List<Track> {
            val q = query.trim()
            if (q.isEmpty()) return entries.map { it.track }
            return entries.map { it.track }.filter { t ->
                t.title.contains(q, ignoreCase = true)
                    || t.artist.contains(q, ignoreCase = true)
                    || t.album.contains(q, ignoreCase = true)
            }
        }
    }
}
