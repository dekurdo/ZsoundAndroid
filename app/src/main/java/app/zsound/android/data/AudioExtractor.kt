package app.zsound.android.data

import app.zsound.android.player.ZsTrackDuration
import app.zsound.android.model.AudioFormat
import app.zsound.android.model.AudioQuality
import app.zsound.android.model.AudioVersionFilter
import app.zsound.android.model.ResolvedStream
import app.zsound.android.model.Track
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Official song ("Titre") that plays for each track, kept on the device: a known clip needs no lookup at all. */
object ZsOfficialAudio {
    /** [track]: official title, artists, album, length and square artwork. */
    @Serializable
    data class Ref(val id: String, val seconds: Double, val track: Track? = null)

    private const val LIMIT = 1500
    private val json = Json { ignoreUnknownKeys = true }
    private val refs = ConcurrentHashMap<String, Ref>()

    @Volatile
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        context.deleteSharedPreferences("zs_official_audio") // looser matching: some entries were another song
        prefs = context.getSharedPreferences("zs_official_audio_v2", Context.MODE_PRIVATE)
    }

    internal fun encode(ref: Ref): String = json.encodeToString(ref)

    /** Entries of 0.0.10.2 had no metadata: they are ignored and looked up again. */
    internal fun decode(raw: String?): Ref? =
        raw?.takeIf { it.startsWith("{") }?.let { runCatching { json.decodeFromString<Ref>(it) }.getOrNull() }

    fun ref(trackId: String): Ref? = refs[trackId]
        ?: decode(prefs?.getString(trackId, null))?.also { refs[trackId] = it }

    /** Id of the audio that really plays for this track. */
    fun idFor(trackId: String): String = ref(trackId)?.id ?: trackId

    /** Exact length of the official song when it replaces the track's own audio, else 0. */
    fun replacedSeconds(trackId: String): Double = ref(trackId)?.takeIf { it.id != trackId }?.seconds ?: 0.0

    /** [track] with its official title, artists and square artwork. The id stays the same (likes, playlists, queue). */
    fun display(track: Track): Track {
        val r = ref(track.id) ?: return track
        val song = r.track?.takeIf { it.title != "Inconnu" && it.artist != "Inconnu" } ?: return track
        if (r.id == track.id && track.seconds > 0 && AudioVersionFilter.isOfficialSquareThumb(track.thumbnail)) return track
        return track.copy(
            title = song.title,
            artist = song.artist,
            artistId = song.artistId ?: track.artistId,
            artists = song.artists,
            album = song.album.ifEmpty { track.album },
            albumId = song.albumId ?: track.albumId,
            seconds = if (song.seconds > 0) song.seconds else track.seconds,
            thumbnail = if (AudioVersionFilter.isOfficialSquareThumb(song.thumbnail)) song.thumbnail else track.thumbnail,
            isMusicVideo = r.id != track.id
        )
    }

    fun remember(trackId: String, id: String, seconds: Double, track: Track? = null) {
        val value = Ref(id, seconds, track)
        if (refs[trackId] == value) return
        // shortcut: drops everything at the cap, switch to LRU if lookups after a purge become noticeable
        if ((prefs?.all?.size ?: refs.size) >= LIMIT) clear()
        refs[trackId] = value
        prefs?.edit()?.putString(trackId, encode(value))?.apply()
    }

    fun remove(trackId: String) {
        refs.remove(trackId)
        prefs?.edit()?.remove(trackId)?.apply()
    }

    fun purgeStale(tracks: List<Track>): Set<String> {
        val stale = HashSet<String>()
        for (track in tracks) {
            val r = ref(track.id) ?: continue
            if (app.zsound.android.model.OfficialTrackResolver.isCacheEntryStale(r.track, r.seconds)) {
                stale.add(track.id)
                remove(track.id)
            }
        }
        return stale
    }

    fun clear() {
        refs.clear()
        prefs?.edit()?.clear()?.apply()
    }
}

/**
 * Maison yt-dlp-inspired audio extractor for Android.
 * Resolves native `bestaudio` streams directly (FLAC/ALAC, Opus/WebM 48 kHz, AAC/M4A)
 * with zero transcoding, bounded TTL cache, and in-flight request coalescing on Dispatchers.IO.
 */
object ZsoundAudioExtractor {
    const val PRODUCER_UA = "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
    const val ANDROID_VR_UA = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
    const val IOS_UA = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"

    private data class ClientProfile(
        val id: String,
        val name: String,
        val version: String,
        val userAgent: String,
        val host: String,
        val origin: String,
        val extra: Map<String, Any>,
        val sendVisitor: Boolean = false
    )

    /**
     * IOS_PRODUCER comes first: its addresses really play. The two others answer "OK", but their audio is often
     * refused (403) once opened, so they are only used after [opens] has checked them.
     */
    private val clientProfiles = listOf(
        ClientProfile(
            id = "92",
            name = "IOS_PRODUCER",
            version = "0.147.945",
            userAgent = PRODUCER_UA,
            host = "https://www.youtube.com",
            origin = "https://www.youtube.com",
            extra = mapOf(
                "deviceMake" to "Apple",
                "deviceModel" to "iPhone16,2",
                "osName" to "iOS",
                "osVersion" to "18.3.2"
            )
        ),
        ClientProfile(
            id = "5",
            name = "IOS",
            version = "20.10.4",
            userAgent = IOS_UA,
            host = "https://www.youtube.com",
            origin = "https://www.youtube.com",
            extra = mapOf(
                "deviceMake" to "Apple",
                "deviceModel" to "iPhone16,2",
                "osName" to "iOS",
                "osVersion" to "18.3.2"
            )
        ),
        ClientProfile(
            id = "28",
            name = "ANDROID_VR",
            version = "1.65.10",
            userAgent = ANDROID_VR_UA,
            host = "https://www.youtube.com",
            origin = "https://www.youtube.com",
            extra = mapOf(
                "deviceMake" to "Oculus",
                "deviceModel" to "Quest 3",
                "osName" to "Android",
                "osVersion" to "12L",
                "androidSdkVersion" to 32
            ),
            sendVisitor = true
        )
    )

    const val REFRESH_MARGIN_MS = 10 * 60_000L
    private const val MAX_CACHE_ENTRIES = 200
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .build()

    private val streamCache = ConcurrentHashMap<String, ResolvedStream>()
    private val officialLookups = ConcurrentHashMap<String, Deferred<ResolvedStream?>>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<ResolvedStream>>()
    private val diskCodec = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val refreshScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var diskCacheFile: java.io.File? = null

    @Volatile
    private var visitorData: String? = null

    @Volatile
    private var verifyUntilMs = 0L

    @kotlinx.serialization.Serializable
    private data class DiskFormat(
        val itag: Int,
        val url: String,
        val codec: String,
        val kbps: Int,
        val sampleRate: Int,
        val contentLength: Long,
        val isHLS: Boolean,
        val userAgent: String = "",
        val durationSeconds: Double? = null,
        val bitDepth: Int? = null
    )

    @kotlinx.serialization.Serializable
    private data class DiskStream(
        val formats: List<DiskFormat>,
        val loudnessDb: Double? = null,
        val expiresAtMs: Long,
        val durationSeconds: Double? = null
    )

    fun initDiskCache(cacheDir: java.io.File) {
        val file = java.io.File(cacheDir, "zs_stream_urls_v2.json") // v1 kept refused addresses
        diskCacheFile = file
        runCatching {
            if (!file.exists()) return
            val now = System.currentTimeMillis()
            val map = diskCodec.decodeFromString<Map<String, DiskStream>>(file.readText())
            for ((k, v) in map) {
                if (v.expiresAtMs > now && v.formats.isNotEmpty()) {
                    streamCache[k] = ResolvedStream(
                        formats = v.formats.map { f ->
                            AudioFormat(
                                f.itag, f.url, f.codec, f.kbps, f.sampleRate,
                                f.contentLength, f.isHLS, f.userAgent, f.durationSeconds, f.bitDepth
                            )
                        },
                        loudnessDb = v.loudnessDb,
                        expiresAtMs = v.expiresAtMs,
                        durationSeconds = v.durationSeconds,
                        videoId = k
                    )
                }
            }
        }
    }

    private fun saveDiskCacheAsync() {
        val file = diskCacheFile ?: return
        val now = System.currentTimeMillis()
        val snapshot = streamCache.entries
            .filter { it.value.expiresAtMs > now }
            .sortedByDescending { it.value.expiresAtMs }
            .take(150)
            .associate { (k, s) ->
                k to DiskStream(
                    formats = s.formats.map { f ->
                        DiskFormat(
                            f.itag, f.url, f.codec, f.kbps, f.sampleRate,
                            f.contentLength, f.isHLS, f.userAgent, f.durationSeconds, f.bitDepth
                        )
                    },
                    loudnessDb = s.loudnessDb,
                    expiresAtMs = s.expiresAtMs,
                    durationSeconds = s.durationSeconds
                )
            }
        refreshScope.launch {
            runCatching {
                file.writeText(diskCodec.encodeToString(kotlinx.serialization.serializer<Map<String, DiskStream>>(), snapshot))
            }
        }
    }

    fun updateVisitorData(value: String?) {
        if (!value.isNullOrBlank()) {
            visitorData = value
        }
    }

    fun clearCache() {
        streamCache.clear()
        ZsOfficialAudio.clear()
        runCatching { diskCacheFile?.delete() }
    }

    /**
     * A player was refused an address (403, 410): the others come from the same network or client, so all are dropped
     * and every client is checked for real during the next half hour.
     */
    fun onRefused() {
        verifyUntilMs = System.currentTimeMillis() + 30 * 60_000L
        streamCache.clear()
        saveDiskCacheAsync()
    }

    fun evict(videoId: String) {
        streamCache.remove(videoId)
        streamCache.remove(ZsOfficialAudio.idFor(videoId))
    }

    /**
     * Audio of [track]: its official song when YouTube Music has one. [urgent] (the user is waiting) gives a slow
     * lookup 0.8 s (2 s for a clip) after the track's own stream is ready, then plays that one; the answer is kept.
     */
    suspend fun resolve(track: Track, bypassCache: Boolean = false, urgent: Boolean = false): ResolvedStream {
        ZsOfficialAudio.ref(track.id)?.let { ref ->
            if (app.zsound.android.model.OfficialTrackResolver.isCacheEntryStale(ref.track, ref.seconds)) {
                ZsOfficialAudio.remove(track.id)
            } else {
                return resolve(ref.id, bypassCache)
            }
        }
        // Outside the caller's scope on purpose: a clip's own stream must never hold back its official song.
        val own = refreshScope.async { resolve(track.id, bypassCache) }
        val lookup = officialLookup(track, own)
        val official = if (urgent) firstAnswer(lookup, own, graceMs = if (AudioVersionFilter.isExplicitClip(track)) 2_000L else 800L) else lookup.await()
        return official ?: own.await()
    }

    private fun officialLookup(track: Track, own: Deferred<ResolvedStream>): Deferred<ResolvedStream?> {
        val lookup = officialLookups.computeIfAbsent(track.id) {
            refreshScope.async(start = CoroutineStart.LAZY) {
                try {
                    runCatching { findOfficial(track, own) }.getOrNull()
                } finally {
                    officialLookups.remove(track.id)
                }
            }
        }
        lookup.start()
        return lookup
    }

    /** Official song's stream, or null when the track's own audio is the right one (or nothing better exists). */
    private suspend fun findOfficial(track: Track, own: Deferred<ResolvedStream>): ResolvedStream? {
        var song = YouTubeClient.officialVersion(track)
        if (song?.id == track.id) {
            ZsOfficialAudio.remember(track.id, track.id, 0.0, song)
            return null
        }
        if (song == null) {
            // No pairing known and longer than the song itself: look for the official audio of the same length.
            val ownSeconds = runCatching { own.await() }.getOrNull()?.durationSeconds
            if (ZsTrackDuration.needsOfficialAudio(track.seconds, ownSeconds)) {
                song = YouTubeClient.findStudioVersion(track, matchingLength = true)
            }
        }
        if (song == null || song.id == track.id) return null
        val stream = resolve(song.id)
        ZsOfficialAudio.remember(track.id, song.id, ZsTrackDuration.trueEnd(stream.durationSeconds, song.seconds) ?: 0.0, song)
        return stream
    }

    /** The lookup's answer, or null once [graceMs] have passed after the track's own stream became ready. */
    private suspend fun firstAnswer(
        lookup: Deferred<ResolvedStream?>,
        own: Deferred<ResolvedStream>,
        graceMs: Long
    ): ResolvedStream? {
        val deadline = refreshScope.async {
            if (runCatching { own.await() }.isSuccess) delay(graceMs) else lookup.join()
        }
        return try {
            select<ResolvedStream?> {
                lookup.onAwait { it }
                deadline.onAwait { null }
            }
        } finally {
            deadline.cancel()
        }
    }

    suspend fun resolve(videoId: String, bypassCache: Boolean = false): ResolvedStream = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!bypassCache) {
            streamCache[videoId]?.takeIf { it.expiresAtMs > now }?.let { hit ->
                if (hit.expiresAtMs - now < REFRESH_MARGIN_MS) {
                    refreshScope.launch { runCatching { resolve(videoId, bypassCache = true) } }
                }
                return@withContext hit
            }
            val existing: Deferred<ResolvedStream>? = inFlight[videoId]
            if (existing != null) return@withContext existing.await()
        }

        val deferred = CompletableDeferred<ResolvedStream>()
        val racer = inFlight.putIfAbsent(videoId, deferred)
        if (!bypassCache && racer != null) {
            return@withContext racer.await()
        }

        try {
            val resolved = fetchBestNativeStream(videoId).copy(videoId = videoId)
            putStream(videoId, resolved)
            deferred.complete(resolved)
            resolved
        } catch (t: Throwable) {
            deferred.completeExceptionally(t)
            throw t
        } finally {
            inFlight.remove(videoId, deferred)
        }
    }

    private fun putStream(key: String, stream: ResolvedStream) {
        if (streamCache.size >= MAX_CACHE_ENTRIES) {
            val now = System.currentTimeMillis()
            streamCache.entries.removeIf { it.value.expiresAtMs <= now }
            if (streamCache.size >= MAX_CACHE_ENTRIES) {
                streamCache.entries.sortedBy { it.value.expiresAtMs }.take(24).forEach { streamCache.remove(it.key) }
            }
        }
        streamCache[key] = stream
        saveDiskCacheAsync()
    }

    private fun fetchBestNativeStream(videoId: String): ResolvedStream {
        var retryable = false
        clientProfiles.forEachIndexed { i, profile ->
            val json = runCatching { postPlayer(profile, videoId) }.onFailure { retryable = true }.getOrNull()
            val stream = json?.let { parseStream(it, profile.userAgent) } ?: return@forEachIndexed
            if ((i > 0 || System.currentTimeMillis() < verifyUntilMs) && !opens(stream, profile.name)) {
                retryable = true
                return@forEachIndexed
            }
            Log.i("ZsExtractor", "Source ${profile.name}, ${stream.formats.size} formats")
            return stream
        }
        // An IOException is retried by the player, the other one is final (removed or blocked video).
        if (retryable) throw IOException("Flux audio temporairement indisponible")
        throw IllegalStateException("Titre indisponible pour le moment")
    }

    /** Opens the audio like the player does: a request for two bytes is accepted even when playback is refused. */
    private fun opens(stream: ResolvedStream, client: String): Boolean {
        val format = stream.formats.firstOrNull { !it.isHLS } ?: return true
        val req = Request.Builder().url(format.url).header("User-Agent", format.userAgent).header("Range", "bytes=0-").build()
        val code = runCatching { httpClient.newCall(req).execute().use { it.code } }.getOrDefault(0)
        if (code >= 400) Log.w("ZsExtractor", "Source $client refused: HTTP $code")
        return code < 400
    }

    private fun postPlayer(profile: ClientProfile, videoId: String): JSONObject? {
        val client = JSONObject().apply {
            put("clientName", profile.name)
            put("clientVersion", profile.version)
            put("hl", "fr")
            put("gl", "FR")
            profile.extra.forEach { (k, v) -> put(k, v) }
            if (profile.sendVisitor) {
                visitorData?.takeIf { it.isNotBlank() }?.let { put("visitorData", it) }
            }
        }
        val body = JSONObject().apply {
            put("context", JSONObject().apply { put("client", client) })
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }
        val req = Request.Builder()
            .url("${profile.host}/youtubei/v1/player?prettyPrint=false")
            .post(body.toString().toRequestBody(jsonMedia))
            .header("Content-Type", "application/json")
            .header("Origin", profile.origin)
            .header("User-Agent", profile.userAgent)
            .header("X-YouTube-Client-Name", profile.id)
            .header("X-YouTube-Client-Version", profile.version)
            .apply {
                if (profile.sendVisitor) {
                    visitorData?.takeIf { it.isNotBlank() }?.let { header("X-Goog-Visitor-Id", it) }
                }
            }
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return null
            val text = res.body?.string() ?: return null
            return JSONObject(text)
        }
    }

    private fun parseStream(json: JSONObject, ua: String): ResolvedStream? {
        val playability = json.optJSONObject("playabilityStatus")
        if (playability?.optString("status") != "OK") {
            Log.w("ZsExtractor", "Refused: ${playability?.optString("status")} ${playability?.optString("reason")}")
            return null
        }
        val streaming = json.optJSONObject("streamingData") ?: return null
        val adaptive = streaming.optJSONArray("adaptiveFormats") ?: JSONArray()
        val formats = mutableListOf<AudioFormat>()
        for (i in 0 until adaptive.length()) {
            val raw = adaptive.optJSONObject(i) ?: continue
            val url = raw.optString("url")
            val mime = raw.optString("mimeType")
            val lowMime = mime.lowercase(Locale.ROOT)
            val isFlac = lowMime.startsWith("audio/flac") || lowMime.startsWith("audio/x-flac") || lowMime.contains("codecs=\"flac")
            val isAlac = lowMime.contains("alac")
            val isMp4 = lowMime.startsWith("audio/mp4")
            val isWebm = lowMime.startsWith("audio/webm")
            if (url.isEmpty() || (!isMp4 && !isWebm && !isFlac && !isAlac)) continue
            val itag = raw.optInt("itag")
            val codecLabel = when {
                isFlac -> "FLAC"
                isAlac -> "ALAC"
                isWebm || lowMime.contains("opus") || itag in setOf(249, 250, 251, 774) -> "Opus"
                else -> "AAC"
            }
            val br = raw.optInt("averageBitrate").takeIf { it > 0 } ?: raw.optInt("bitrate")
            val kbps = (br / 1000.0).toInt().takeIf { it > 0 }
                ?: when (itag) {
                    139, 249 -> 48
                    141, 774 -> 256
                    251 -> 160
                    else -> 128
                }
            val sr = raw.optString("audioSampleRate").toIntOrNull()
                ?: raw.optInt("audioSampleRate", if (codecLabel == "Opus") 48000 else 44100)
            val len = raw.optString("contentLength").toLongOrNull() ?: raw.optLong("contentLength", 0L)
            val durMs = raw.optString("approxDurationMs").toDoubleOrNull() ?: raw.optDouble("approxDurationMs", 0.0)
            val durSecs = if (durMs > 1000.0) durMs / 1000.0 else null
            val depth = if (isFlac || isAlac) (if (sr > 48000) 24 else 16) else null
            formats.add(AudioFormat(itag, url, codecLabel, kbps, sr, len, false, ua, durSecs, depth))
        }
        val videoDetailsLen = json.optJSONObject("videoDetails")?.optString("lengthSeconds")?.toDoubleOrNull()
        val fmtDur = formats.firstNotNullOfOrNull { it.durationSeconds?.takeIf { d -> d > 1.0 } }
        val streamDuration = fmtDur ?: videoDetailsLen?.takeIf { it > 0.0 }
        if (formats.isEmpty()) {
            val hls = streaming.optString("hlsManifestUrl")
            if (hls.isNotEmpty()) {
                formats.add(AudioFormat(0, hls, "AAC HLS", 128, 44100, 0L, true, ua, streamDuration))
            }
        }
        if (formats.isEmpty()) return null
        val loudness = json.optJSONObject("playerConfig")?.optJSONObject("audioConfig")?.optDouble("loudnessDb")?.takeIf { !it.isNaN() }
        val expMs = formats.firstNotNullOfOrNull { f ->
            Regex("[?&]expire=(\\d+)").find(f.url)?.groupValues?.getOrNull(1)?.toLongOrNull()?.times(1000L)
        } ?: (System.currentTimeMillis() + 4 * 3600_000L)
        return ResolvedStream(formats, loudness, expMs - 600_000L, streamDuration)
    }

    /**
     * Selects native `bestaudio` without ever transcoding.
     * Priority in ZS Quality: FLAC/ALAC lossless -> Opus 256 (itag 774) / AAC 256 (itag 141) -> Opus 160 (itag 251) -> max bitrate direct.
     */
    fun pickFormat(resolved: ResolvedStream, quality: AudioQuality, isCellular: Boolean): Pair<AudioFormat, AudioQuality>? {
        val formats = resolved.formats
        if (formats.isEmpty()) return null
        val effective = when (quality) {
            AudioQuality.AUTO -> if (isCellular) AudioQuality.NORMAL else AudioQuality.ZS
            else -> quality
        }
        val direct = formats.filter { !it.isHLS }.ifEmpty { formats }
        val picked = when (effective) {
            AudioQuality.LOW -> direct.firstOrNull { it.itag == 249 }
                ?: direct.firstOrNull { it.itag == 139 }
                ?: direct.minByOrNull { it.kbps }
            AudioQuality.NORMAL -> direct.firstOrNull { it.itag == 140 }
                ?: direct.firstOrNull { it.itag == 251 }
                ?: direct.maxByOrNull { it.kbps }
            AudioQuality.ZS, AudioQuality.AUTO -> direct
                .filter { it.isLossless }
                .maxWithOrNull(compareBy<AudioFormat> { it.sampleRate }.thenBy { it.bitDepth ?: 16 }.thenBy { it.kbps })
                ?: direct.filter { it.itag == 774 || it.itag == 141 || it.kbps >= 256 }
                    .maxWithOrNull(compareBy<AudioFormat> { it.kbps }.thenBy { it.sampleRate })
                ?: direct.firstOrNull { it.itag == 251 }
                ?: direct.maxWithOrNull(compareBy<AudioFormat> { it.kbps }.thenBy { it.sampleRate })
        } ?: formats.first()
        return picked to effective
    }

    /** Picks a lighter direct format for weak-network fast fallback (> 850 ms stall). */
    fun pickFastFallbackFormat(resolved: ResolvedStream, excludingItag: Int): AudioFormat? {
        val light = resolved.formats.filter { !it.isHLS && it.itag != excludingItag && it.kbps <= 140 }
        return light.firstOrNull { it.itag == 140 }
            ?: light.firstOrNull { it.itag == 249 }
            ?: light.firstOrNull { it.itag == 139 }
            ?: light.minByOrNull { it.kbps }
    }
}
