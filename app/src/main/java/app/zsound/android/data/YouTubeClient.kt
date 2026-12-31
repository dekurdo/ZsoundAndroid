package app.zsound.android.data

import app.zsound.android.player.ZsTrackDuration
import app.zsound.android.model.ArtistPage
import app.zsound.android.model.ArtistParser
import app.zsound.android.model.AudioFormat
import app.zsound.android.model.AudioQuality
import app.zsound.android.model.AudioVersionFilter
import app.zsound.android.model.CollectionItem
import app.zsound.android.model.CollectionKind
import app.zsound.android.model.CollectionPage
import app.zsound.android.model.LyricLine
import app.zsound.android.model.LyricsResult
import app.zsound.android.model.MoodGroup
import app.zsound.android.model.MoodItem
import app.zsound.android.model.PlayRecord
import app.zsound.android.model.RecommendationState
import app.zsound.android.model.ResolvedStream
import app.zsound.android.model.SearchResults
import app.zsound.android.model.Shelf
import app.zsound.android.model.Track
import app.zsound.android.model.TrackArtist
import app.zsound.android.model.sizedThumb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import java.util.Locale
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object YouTubeClient {
    const val PRODUCER_USER_AGENT =
        "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
    private const val WEB_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
    private const val CLIENT_VERSION = "1.20261213.16.00"
    private const val CONSENT_COOKIE = "SOCS=CAI"
    private const val SONGS_ONLY_PARAMS = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"
    private const val MUSIC_BASE = "https://music.youtube.com/youtubei/v1/"

    val okHttp = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        // Without a Range header YouTube slows an audio file down to its playback speed (6 s before the first byte).
        .addInterceptor { chain ->
            val req = chain.request()
            chain.proceed(
                if (needsRangeHeader(req.url.host, req.header("Range"))) req.newBuilder().header("Range", "bytes=0-").build() else req
            )
        }
        .build()

    internal fun needsRangeHeader(host: String, range: String?): Boolean = range == null && host.endsWith(".googlevideo.com")

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    @Volatile
    private var cachedVisitor: String? = null

    @Serializable
    private data class DiskArtistEnvelope(val savedAtMs: Long, val page: ArtistPage)

    @Serializable
    private data class DiskSearchEnvelope(val savedAtMs: Long, val results: SearchResults)

    private data class CachedEntry<T>(val value: T, val expiresAtMs: Long)

    private val searchMemCache = ConcurrentHashMap<String, CachedEntry<SearchResults>>()
    private val artistMemCache = ConcurrentHashMap<String, CachedEntry<ArtistPage>>()
    private val studioUpgradeCache = ConcurrentHashMap<String, CachedEntry<Track?>>()
    private val officialSongCache = ConcurrentHashMap<String, CachedEntry<Track?>>()
    @Volatile
    private var newReleasesCache: CachedEntry<List<CollectionItem>>? = null
    private val codec = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    @Volatile
    private var artistDiskDir: File? = null
    @Volatile
    private var searchDiskDir: File? = null

    fun initCache(cacheRoot: File) {
        val dir = File(cacheRoot, "zs_artist_cache")
        if (!dir.exists()) dir.mkdirs()
        artistDiskDir = dir
        val sDir = File(cacheRoot, "zs_search_cache")
        if (!sDir.exists()) sDir.mkdirs()
        searchDiskDir = sDir
    }

    fun clearMemoryCaches() {
        searchMemCache.clear()
        artistMemCache.clear()
        studioUpgradeCache.clear()
        newReleasesCache = null
    }

    private fun searchDiskFile(key: String): File? {
        val dir = searchDiskDir ?: return null
        val safe = key.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("").take(80)
        return File(dir, "${safe}_${kotlin.math.abs(key.hashCode())}.json")
    }

    private fun artistDiskFile(id: String): File? {
        val dir = artistDiskDir ?: return null
        val safe = id.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")
        return File(dir, "$safe.json")
    }

    private fun webContext(): JSONObject = JSONObject().apply {
        put("client", JSONObject().apply {
            put("clientName", "WEB_REMIX")
            put("clientVersion", CLIENT_VERSION)
            put("hl", "fr")
            put("gl", "FR")
        })
    }

    private suspend fun postMusic(endpoint: String, body: JSONObject): JSONObject? = withContext(Dispatchers.IO) {
        val rawUrl = if (endpoint.startsWith("http")) endpoint else MUSIC_BASE + endpoint
        val sep = if (rawUrl.contains("?")) "&" else "?"
        val url = "$rawUrl${sep}prettyPrint=false"
        val reqBody = body.toString().toRequestBody(jsonMedia)
        val req = Request.Builder()
            .url(url)
            .post(reqBody)
            .header("Content-Type", "application/json")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("Cookie", CONSENT_COOKIE)
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", CLIENT_VERSION)
            .header("User-Agent", WEB_USER_AGENT)
            .apply { cachedVisitor?.let { header("X-Goog-Visitor-Id", it) } }
            .build()
        okHttp.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                val snippet = runCatching { res.body?.string()?.take(200).orEmpty() }.getOrDefault("")
                android.util.Log.w("ZsSearch", "YouTube Music refused ${endpoint.take(32)}: HTTP ${res.code} $snippet")
                return@withContext null
            }
            val text = res.body?.string() ?: return@withContext null
            val obj = try {
                JSONObject(text)
            } catch (e: Exception) {
                android.util.Log.w("ZsSearch", "YouTube Music JSON decode error for ${endpoint.take(32)}: ${e.message}")
                throw e
            }
            obj.optJSONObject("responseContext")?.optString("visitorData")?.takeIf { it.isNotEmpty() }?.let {
                cachedVisitor = it
                ZsoundAudioExtractor.updateVisitorData(it)
            }
            obj
        }
    }

    private suspend fun postPlayer(
        clientName: String,
        clientId: String,
        clientVersion: String,
        userAgent: String,
        deviceExtra: Map<String, Any>,
        videoId: String
    ): JSONObject? = withContext(Dispatchers.IO) {
        val client = JSONObject().apply {
            put("clientName", clientName)
            put("clientVersion", clientVersion)
            put("hl", "fr")
            put("gl", "FR")
            deviceExtra.forEach { (k, v) -> put(k, v) }
        }
        val body = JSONObject().apply {
            put("context", JSONObject().apply { put("client", client) })
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(body.toString().toRequestBody(jsonMedia))
            .header("Content-Type", "application/json")
            .header("Origin", "https://www.youtube.com")
            .header("User-Agent", userAgent)
            .header("X-YouTube-Client-Name", clientId)
            .header("X-YouTube-Client-Version", clientVersion)
            .build()
        okHttp.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@withContext null
            val text = res.body?.string() ?: return@withContext null
            JSONObject(text)
        }
    }

    suspend fun home(): List<Shelf> {
        val body = JSONObject().apply {
            put("context", webContext())
            put("browseId", "FEmusic_home")
        }
        val first = postMusic("browse", body) ?: return emptyList()
        val tabContent = first.optJSONObject("contents")
        val single = tabContent?.optJSONObject("singleColumnBrowseResultsRenderer")
        val tabs = single?.optJSONArray("tabs")
        val tab = tabs?.optJSONObject(0)?.optJSONObject("tabRenderer")
        val content = tab?.optJSONObject("content")
        var section = content?.optJSONObject("sectionListRenderer")

        val collected = mutableListOf<JSONObject>()
        section?.optJSONArray("contents")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(collected::add)
        }

        for (step in 0 until 2) {
            val conts = section?.optJSONArray("continuations")
            val token = conts?.optJSONObject(0)
                ?.optJSONObject("nextContinuationData")
                ?.optString("continuation")
                ?.takeIf { it.isNotEmpty() } ?: break
            val encoded = URLEncoder.encode(token, "UTF-8")
            val more = runCatching {
                postMusic(
                    "browse?ctoken=$encoded&continuation=$encoded&type=next",
                    JSONObject().apply { put("context", webContext()) }
                )
            }.getOrNull() ?: break
            section = more.optJSONObject("continuationContents")?.optJSONObject("sectionListContinuation")
            section?.optJSONArray("contents")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(collected::add)
            }
        }

        val out = mutableListOf<Shelf>()
        for (sec in collected) {
            parseShelf(sec.optJSONObject("musicCarouselShelfRenderer"))?.let(out::add)
            parseShelf(sec.optJSONObject("musicShelfRenderer"))?.let(out::add)
        }
        val hasNew = out.any {
            val low = it.title.lowercase()
            low.contains("nouvel") || low.contains("sortie")
        }
        if (!hasNew) {
            val fresh = newReleases()
            if (fresh.isNotEmpty()) {
                out.add(minOf(1, out.size), Shelf(id = "zs-new-releases", title = "Sorties de la semaine", collections = fresh.take(12)))
            }
        }
        return out
    }

    suspend fun newReleases(): List<CollectionItem> = coroutineScope {
        val now = System.currentTimeMillis()
        newReleasesCache?.takeIf { it.expiresAtMs > now }?.let { return@coroutineScope it.value }
        val mainDef = async {
            runCatching {
                postMusic("browse", JSONObject().apply {
                    put("context", webContext())
                    put("browseId", "FEmusic_new_releases")
                })
            }.getOrNull()
        }
        val albumsDef = async {
            runCatching {
                postMusic("browse", JSONObject().apply {
                    put("context", webContext())
                    put("browseId", "FEmusic_new_releases_albums")
                })
            }.getOrNull()
        }
        val responses = listOfNotNull(mainDef.await(), albumsDef.await())
        if (responses.isEmpty()) return@coroutineScope emptyList()
        val out = mutableListOf<CollectionItem>()
        for (json in responses) {
            val sections = browseSections(json)
            for (i in 0 until sections.length()) {
                val sec = sections.optJSONObject(i) ?: continue
                parseShelf(sec.optJSONObject("musicCarouselShelfRenderer"))?.let { out.addAll(it.collections) }
                val grid = sec.optJSONObject("gridRenderer")?.optJSONArray("items")
                if (grid != null) {
                    for (j in 0 until grid.length()) {
                        val r = grid.optJSONObject(j)?.optJSONObject("musicTwoRowItemRenderer") ?: continue
                        val bid = browseId(r)
                        val kind = kindOf(bid)
                        if (bid != null && kind != null) {
                            out.add(CollectionItem(bid, kind, runsText(r.optJSONObject("title")), runsText(r.optJSONObject("subtitle")), thumbs(r)))
                        }
                    }
                }
            }
        }
        val unique = out.distinctBy { it.id }
        if (unique.isNotEmpty()) {
            newReleasesCache = CachedEntry(unique, now + 15 * 60_000L)
        }
        unique
    }

    suspend fun suggestions(query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val body = JSONObject().apply {
            put("context", webContext())
            put("input", q)
        }
        val json = postMusic("music/get_search_suggestions", body) ?: return emptyList()
        val out = mutableListOf<String>()
        val contents = json.optJSONArray("contents") ?: return out
        for (i in 0 until contents.length()) {
            val sec = contents.optJSONObject(i)
                ?.optJSONObject("searchSuggestionsSectionRenderer")
                ?.optJSONArray("contents") ?: continue
            for (j in 0 until sec.length()) {
                val sugg = sec.optJSONObject(j)?.optJSONObject("searchSuggestionRenderer") ?: continue
                val epQuery = sugg.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("searchEndpoint")
                    ?.optString("query")
                    ?.trim()
                val text = epQuery?.takeIf { it.isNotEmpty() }
                    ?: runsText(sugg.optJSONObject("suggestion")).trim()
                if (text.isNotEmpty() && out.none { it.equals(text, ignoreCase = true) }) {
                    out.add(text)
                    if (out.size >= 6) return out
                }
            }
        }
        return out
    }

    suspend fun search(query: String): List<Track> {
        val body = JSONObject().apply {
            put("context", webContext())
            put("query", query)
            put("params", SONGS_ONLY_PARAMS)
        }
        val json = postMusic("search", body) ?: return emptyList()
        return AudioVersionFilter.filterAndRankStudio(parseSearchJson(json), query)
    }

    suspend fun searchAll(query: String): SearchResults = coroutineScope {
        val cacheKey = query.trim().lowercase()
        val now = System.currentTimeMillis()
        searchMemCache[cacheKey]?.takeIf { it.expiresAtMs > now }?.let { return@coroutineScope it.value }
        if (cacheKey.isNotEmpty()) {
            searchDiskFile(cacheKey)?.let { file ->
                if (file.exists()) {
                    val env = runCatching { codec.decodeFromString<DiskSearchEnvelope>(file.readText()) }.getOrNull()
                    if (env != null && now - env.savedAtMs < 24 * 3600_000L) {
                        searchMemCache[cacheKey] = CachedEntry(env.results, now + 10 * 60_000L)
                        return@coroutineScope env.results
                    }
                }
            }
        }

        val coreQ = AudioVersionFilter.coreSearchQuery(query)
        val songsDeferred = async {
            try {
                search(query)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("ZsSearch", "searchAll songsOnly failed for '$query': ${e.message}")
                null
            }
        }
        val coreSongsDeferred = async {
            if (coreQ != null) {
                try {
                    search(coreQ)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("ZsSearch", "searchAll coreSongs failed for '$coreQ': ${e.message}")
                    emptyList()
                }
            } else emptyList()
        }
        val unfilteredDeferred = async {
            try {
                val body = JSONObject().apply {
                    put("context", webContext())
                    put("query", query)
                }
                postMusic("search", body)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("ZsSearch", "searchAll unfiltered failed for '$query': ${e.message}")
                null
            }
        }

        val songsOnly = songsDeferred.await().orEmpty()
        val coreSongs = coreSongsDeferred.await()
        val unfiltered = unfilteredDeferred.await()
        if (songsOnly.isEmpty() && coreSongs.isEmpty() && unfiltered == null) {
            throw IllegalStateException("Impossible d'effectuer la recherche.")
        }

        val parsed = unfiltered?.let { parseSearchAllJson(it) }
            ?: SearchResults(null, emptyList(), emptyList(), emptyList(), emptyList())

        val combined = mutableListOf<Track>()
        // parsed.songs already puts Top Result Song (if any) first and excludes Vidéos shelf
        combined.addAll(coreSongs)
        songsOnly.forEach { tr ->
            if (combined.none { it.id == tr.id }) combined.add(tr)
        }
        parsed.songs.forEach { tr ->
            if (combined.none { it.id == tr.id }) combined.add(tr)
        }
        // Keep Top Result Song (first element of parsed.songs) prioritized if it's clean studio
        parsed.songs.firstOrNull()?.let { firstParsed ->
            if (!AudioVersionFilter.isExplicitClip(firstParsed)) {
                combined.removeAll { it.id == firstParsed.id }
                combined.add(0, firstParsed)
            }
        }

        // Expand top matching Single / Album if its clean track is missing from top results
        val qLow = query.trim().lowercase()
        val topAlbum = parsed.albums.firstOrNull()
        if (topAlbum != null && qLow.isNotEmpty() &&
            (topAlbum.title.lowercase().contains(qLow) || qLow.contains(topAlbum.title.lowercase()))
        ) {
            val alreadyPresent = combined.take(4).any {
                !AudioVersionFilter.isExplicitClip(it) &&
                    AudioVersionFilter.cleanTitle(it.title).lowercase().contains(qLow)
            }
            if (!alreadyPresent) {
                val colPage = runCatching { collection(topAlbum) }.getOrNull()
                if (colPage != null && colPage.tracks.isNotEmpty()) {
                    combined.addAll(0, colPage.tracks)
                }
            }
        }

        // Fallback to auto-generated "- Topic" YouTube Art Tracks if clean studio results are scarce
        val cleanCount = combined.count { !AudioVersionFilter.isExplicitClip(it) }
        if (cleanCount < 2 && !AudioVersionFilter.queryWantsVideo(query)) {
            combined.addAll(searchTopicArtTracks(query))
        }

        val rankedSongs = AudioVersionFilter.filterAndRankStudio(combined, query).ifEmpty {
            if (combined.isNotEmpty()) AudioVersionFilter.deduplicateTracks(combined, query = null, preserveOrder = true) else emptyList()
        }
        val res = SearchResults(
            top = parsed.top,
            songs = rankedSongs,
            artists = parsed.artists,
            albums = parsed.albums,
            playlists = parsed.playlists
        )
        if (searchMemCache.size > 80) searchMemCache.clear()
        searchMemCache[cacheKey] = CachedEntry(res, now + 10 * 60_000L)
        if (cacheKey.isNotEmpty()) {
            searchDiskFile(cacheKey)?.let { file ->
                runCatching { file.writeText(codec.encodeToString(DiskSearchEnvelope(now, res))) }
            }
        }
        res
    }

    /**
     * Official audio of [track]. With [matchingLength], the track is not a known clip but its stream runs longer
     * than the song: only a version of the song's own length (±4 s) is accepted.
     */
    suspend fun findStudioVersion(track: Track, matchingLength: Boolean = false): Track? {
        if (!matchingLength && !AudioVersionFilter.isExplicitClip(track)) return null
        val now = System.currentTimeMillis()
        studioUpgradeCache[track.id]?.takeIf { it.expiresAtMs > now }?.let { return it.value }
        val cleanTitle = AudioVersionFilter.cleanTrackTitle(track.title)
        val primaryArtist = ArtistParser.splitArtistNames(track.artist).firstOrNull() ?: track.artist
        val q = listOf(primaryArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ")
        if (q.isBlank()) return null
        val candidates = runCatching { search(q) }.getOrDefault(emptyList())
        var best = candidates.firstOrNull { cand ->
            AudioVersionFilter.isStudioVersionOf(cand, track) &&
                !app.zsound.android.model.OfficialTrackResolver.isSuspiciousCandidate(cand, query = null) &&
                (!matchingLength || app.zsound.android.model.OfficialTrackResolver.matchesOfficialDuration(cand.seconds, track.seconds))
        }
        if (best == null && !AudioVersionFilter.queryWantsVideo(track.title)) {
            val topicCandidates = searchTopicArtTracks(q)
            best = topicCandidates.firstOrNull { cand ->
                AudioVersionFilter.isStudioVersionOf(cand, track) &&
                    !app.zsound.android.model.OfficialTrackResolver.isSuspiciousCandidate(cand, query = null) &&
                    (!matchingLength || app.zsound.android.model.OfficialTrackResolver.matchesOfficialDuration(cand.seconds, track.seconds))
            }
        }
        if (candidates.isEmpty() && best == null) return null // often a network failure: not an answer to remember
        if (studioUpgradeCache.size > 160) studioUpgradeCache.clear()
        studioUpgradeCache[track.id] = CachedEntry(best, now + 30 * 60_000L)
        return best
    }

    /**
     * Official audio of [track], or null when the catalog has none. YouTube Music no longer pairs a clip with its
     * song for signed-out clients, so a clip is looked up in the "Titres" catalog first.
     */
    suspend fun officialVersion(track: Track): Track? = findStudioVersion(track) ?: officialSong(track.id)

    private suspend fun searchTopicArtTracks(query: String): List<Track> = withContext(Dispatchers.IO) {
        val client = JSONObject().apply {
            put("clientName", "WEB")
            put("clientVersion", "2.20261213.01.00")
            put("hl", "fr")
            put("gl", "FR")
        }
        val body = JSONObject().apply {
            put("context", JSONObject().apply { put("client", client) })
            put("query", "$query topic")
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
            .post(body.toString().toRequestBody(jsonMedia))
            .header("Content-Type", "application/json")
            .header("Origin", "https://www.youtube.com")
            .header("Referer", "https://www.youtube.com/")
            .header("Cookie", CONSENT_COOKIE)
            .header("User-Agent", WEB_USER_AGENT)
            .build()
        val root = runCatching {
            okHttp.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null
                res.body?.string()?.let(::JSONObject)
            }
        }.getOrNull() ?: return@withContext emptyList()
        val out = mutableListOf<Track>()
        collectTopicVideos(root, out)
        out.distinctBy { it.id }
    }

    private fun collectTopicVideos(node: Any?, out: MutableList<Track>) {
        if (out.size >= 8 || node == null) return
        when (node) {
            is JSONArray -> for (i in 0 until node.length()) collectTopicVideos(node.opt(i), out)
            is JSONObject -> {
                val vr = node.optJSONObject("videoRenderer")
                if (vr != null) {
                    val vid = vr.optString("videoId")
                    val title = runsText(vr.optJSONObject("title"))
                    val owner = runsText(vr.optJSONObject("ownerText"))
                    val desc = runsText(vr.optJSONObject("detailedMetadataSnippets"))
                    val isTopic = owner.lowercase().endsWith("- topic") ||
                        desc.lowercase().contains("provided to youtube") ||
                        desc.lowercase().contains("auto-generated by youtube")
                    if (vid.isNotEmpty() && isTopic && title.isNotEmpty() && !AudioVersionFilter.isClipTitle(title)) {
                        val artistName = owner.replace(" - Topic", "", ignoreCase = true).ifBlank { "Inconnu" }
                        out.add(
                            Track(
                                id = vid,
                                title = AudioVersionFilter.cleanTitle(title),
                                artist = artistName,
                                seconds = parseDuration(runsText(vr.optJSONObject("lengthText"))),
                                thumbnail = hiRes(vr.optJSONObject("thumbnail")),
                                isMusicVideo = false
                            )
                        )
                    }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext()) collectTopicVideos(node.opt(keys.next()), out)
            }
        }
    }

    fun parseSearchJson(node: Any?): List<Track> {
        val out = mutableListOf<Track>()
        collectSearchTracks(node, out)
        return out.distinctBy { it.id }
    }

    private fun collectSearchTracks(node: Any?, out: MutableList<Track>) {
        when (node) {
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectSearchTracks(node.opt(i), out)
                }
            }
            is JSONObject -> {
                val row = node.optJSONObject("musicResponsiveListItemRenderer")
                if (row != null) {
                    parseListItem(row)?.let(out::add)
                    return
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    collectSearchTracks(node.opt(key), out)
                }
            }
        }
    }

    fun parseSearchAllJson(json: JSONObject): SearchResults {
        val tabs = json.optJSONObject("contents")
            ?.optJSONObject("tabbedSearchResultsRenderer")
            ?.optJSONArray("tabs")
        val sections = tabs?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")
            ?: return SearchResults(null, emptyList(), emptyList(), emptyList(), emptyList())

        var top: CollectionItem? = null
        var topSong: Track? = null
        val songs = mutableListOf<Track>()
        val artists = mutableListOf<CollectionItem>()
        val albums = mutableListOf<CollectionItem>()
        val playlists = mutableListOf<CollectionItem>()

        for (i in 0 until sections.length()) {
            val sec = sections.optJSONObject(i) ?: continue
            sec.optJSONObject("musicCardShelfRenderer")?.let { card ->
                val titleRuns = card.optJSONObject("title")?.optJSONArray("runs")
                val firstRun = titleRuns?.optJSONObject(0)
                val cardId = browseId(firstRun) ?: browseId(card)
                val kind = kindOf(cardId)
                if (cardId != null && kind != null && top == null) {
                    top = CollectionItem(
                        id = cardId,
                        kind = kind,
                        title = runsText(card.optJSONObject("title")),
                        subtitle = runsText(card.optJSONObject("subtitle")),
                        thumbnail = thumbs(card)
                    )
                } else if (topSong == null) {
                    val cardWatch = watchEndpointOf(card) ?: watchEndpointOf(firstRun)
                    val vid = cardWatch?.optString("videoId")?.takeIf { it.isNotEmpty() }
                    if (vid != null) {
                        val subRuns = runs(card.optJSONObject("subtitle"))
                        val parsedArtist = artistOf(subRuns, runsText(card.optJSONObject("subtitle")))
                        val cardTitle = runsText(card.optJSONObject("title")).ifEmpty { "Inconnu" }
                        val isVideo = isVideoType(musicVideoType(cardWatch)) || AudioVersionFilter.isClipTitle(cardTitle)
                        topSong = Track(
                            id = vid,
                            title = cardTitle,
                            artist = parsedArtist.first,
                            artistId = parsedArtist.second,
                            artists = parsedArtist.third.takeIf { it.isNotEmpty() },
                            thumbnail = thumbs(card),
                            isMusicVideo = isVideo
                        )
                    }
                }
            }

            val musicShelf = sec.optJSONObject("musicShelfRenderer")
            val shelfTitle = runsText(musicShelf?.optJSONObject("title")).lowercase()
            val isVideoShelf = shelfTitle.contains("vidéo") || shelfTitle.contains("video")
            val items = sec.optJSONObject("itemSectionRenderer")?.optJSONArray("contents")
                ?: musicShelf?.optJSONArray("contents")
                ?: continue

            for (j in 0 until items.length()) {
                val r = items.optJSONObject(j)?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                val vid = videoIdOf(r)
                val pt = pageType(r)
                val bid = browseId(r)
                val kind = kindOf(bid)
                if (pt != null || (vid == null && kind != null)) {
                    toCollection(r)?.let { col ->
                        when (col.kind) {
                            CollectionKind.ARTIST -> artists.add(col)
                            CollectionKind.ALBUM -> albums.add(col)
                            CollectionKind.PLAYLIST -> playlists.add(col)
                            else -> {}
                        }
                    }
                } else if (vid != null && !isVideoShelf) {
                    parseListItem(r)?.let(songs::add)
                }
            }
        }
        val combinedSongs = buildList {
            topSong?.let(::add)
            addAll(songs)
        }.distinctBy { it.id }
        val mergedArtists = buildList {
            if (top != null && top.kind == CollectionKind.ARTIST) add(top)
            addAll(artists)
        }.distinctBy { it.id }
        return SearchResults(
            top = top,
            songs = combinedSongs,
            artists = mergedArtists,
            albums = albums.distinctBy { it.id },
            playlists = playlists.distinctBy { it.id }
        )
    }

    suspend fun moods(): List<MoodGroup> {
        val body = JSONObject().apply {
            put("context", webContext())
            put("browseId", "FEmusic_moods_and_genres")
        }
        val json = postMusic("browse", body) ?: return emptyList()
        val sections = browseSections(json)
        val out = mutableListOf<MoodGroup>()
        for (i in 0 until sections.length()) {
            val grid = sections.optJSONObject(i)?.optJSONObject("gridRenderer") ?: continue
            val title = runsText(grid.optJSONObject("header")?.optJSONObject("gridHeaderRenderer")?.optJSONObject("title"))
            val items = grid.optJSONArray("items") ?: continue
            val moodItems = mutableListOf<MoodItem>()
            for (j in 0 until items.length()) {
                val btn = items.optJSONObject(j)?.optJSONObject("musicNavigationButtonRenderer") ?: continue
                val name = runsText(btn.optJSONObject("buttonText"))
                val params = btn.optJSONObject("clickCommand")?.optJSONObject("browseEndpoint")?.optString("params").orEmpty()
                val argb = btn.optJSONObject("solid")?.optLong("leftStripeColor") ?: 0xFF2A5BF0L
                val hex = "%06X".format(argb and 0xFFFFFF)
                if (name.isNotEmpty() && params.isNotEmpty()) {
                    moodItems.add(MoodItem(name, params, hex))
                }
            }
            if (moodItems.isNotEmpty()) {
                out.add(MoodGroup(title.ifEmpty { "Genres" }, moodItems))
            }
        }
        return out
    }

    suspend fun mood(params: String): List<Shelf> {
        val body = JSONObject().apply {
            put("context", webContext())
            put("browseId", "FEmusic_moods_and_genres_category")
            put("params", params)
        }
        val json = postMusic("browse", body) ?: return emptyList()
        val sections = browseSections(json)
        val out = mutableListOf<Shelf>()
        for (i in 0 until sections.length()) {
            val sec = sections.optJSONObject(i) ?: continue
            parseShelf(sec.optJSONObject("musicCarouselShelfRenderer"))?.let(out::add)
            parseShelf(sec.optJSONObject("musicShelfRenderer"))?.let(out::add)
            sec.optJSONObject("gridRenderer")?.let { grid ->
                val gridTitle = runsText(grid.optJSONObject("header")?.optJSONObject("gridHeaderRenderer")?.optJSONObject("title"))
                val wrapped = JSONObject().apply {
                    put("header", JSONObject().apply {
                        put("musicCarouselShelfBasicHeaderRenderer", JSONObject().apply {
                            put("title", JSONObject().apply {
                                put("runs", JSONArray().apply { put(JSONObject().apply { put("text", gridTitle) }) })
                            })
                        })
                    })
                    put("contents", grid.optJSONArray("items") ?: JSONArray())
                }
                parseShelf(wrapped)?.let(out::add)
            }
        }
        return out
    }

    suspend fun collection(item: CollectionItem): CollectionPage? {
        val reqId = if (item.id.startsWith("PL") || item.id.startsWith("RD")) "VL${item.id}" else item.id
        val body = JSONObject().apply {
            put("context", webContext())
            put("browseId", reqId)
        }
        val json = postMusic("browse", body) ?: return null
        val contentsObj = json.optJSONObject("contents")
        val twoCol = contentsObj?.optJSONObject("twoColumnBrowseResultsRenderer")

        val head: JSONObject?
        val trackNodes = mutableListOf<JSONObject>()
        var continuationToken: String? = null

        if (twoCol != null) {
            val headSections = twoCol.optJSONArray("tabs")
                ?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents")
            head = headSections?.optJSONObject(0)?.optJSONObject("musicResponsiveHeaderRenderer")

            val secShelf = twoCol.optJSONObject("secondaryContents")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents")
                ?.optJSONObject(0)
            val shelfBody = secShelf?.optJSONObject("musicShelfRenderer")
                ?: secShelf?.optJSONObject("musicPlaylistShelfRenderer")
            val rawArr = shelfBody?.optJSONArray("contents") ?: JSONArray()
            for (i in 0 until rawArr.length()) {
                rawArr.optJSONObject(i)?.let(trackNodes::add)
            }
        } else {
            val sections = browseSections(json)
            head = json.optJSONObject("header")?.optJSONObject("musicDetailHeaderRenderer")
                ?: json.optJSONObject("header")?.optJSONObject("musicResponsiveHeaderRenderer")
                ?: sections.optJSONObject(0)?.optJSONObject("musicResponsiveHeaderRenderer")
            for (i in 0 until sections.length()) {
                val sec = sections.optJSONObject(i) ?: continue
                val arr = sec.optJSONObject("musicPlaylistShelfRenderer")?.optJSONArray("contents")
                    ?: sec.optJSONObject("musicShelfRenderer")?.optJSONArray("contents")
                    ?: continue
                for (j in 0 until arr.length()) arr.optJSONObject(j)?.let(trackNodes::add)
            }
        }

        for (step in 0 until 2) {
            val last = trackNodes.lastOrNull()
            continuationToken = last?.optJSONObject("continuationItemRenderer")
                ?.optJSONObject("continuationEndpoint")
                ?.optJSONObject("continuationCommand")
                ?.optString("token")
                ?.takeIf { it.isNotEmpty() } ?: break
            trackNodes.removeAt(trackNodes.lastIndex)
            val more = runCatching {
                postMusic("browse", JSONObject().apply {
                    put("context", webContext())
                    put("continuation", continuationToken)
                })
            }.getOrNull() ?: break
            val append = more.optJSONArray("onResponseReceivedActions")
                ?.optJSONObject(0)
                ?.optJSONObject("appendContinuationItemsAction")
                ?.optJSONArray("continuationItems") ?: break
            for (i in 0 until append.length()) append.optJSONObject(i)?.let(trackNodes::add)
        }

        val title = runsText(head?.optJSONObject("title")).ifEmpty { item.title }
        val strap = head?.optJSONObject("straplineTextOne")
        val strapArtist = runsText(strap)
        val strapArtistId = browseId(strap?.optJSONArray("runs")?.optJSONObject(0))
        val subtitle = runsText(head?.optJSONObject("subtitle")).ifEmpty { item.subtitle }
        val thumb = thumbs(head).ifEmpty { item.thumbnail }
        val isAlbum = item.id.startsWith("MPRE") || item.id.startsWith("OLAK")

        val rawTracks = trackNodes.mapNotNull { node ->
            parseListItem(
                r = node.optJSONObject("musicResponsiveListItemRenderer"),
                fallbackArtist = strapArtist.ifEmpty { null },
                fallbackArtistId = strapArtistId,
                fallbackAlbum = if (isAlbum) title else null,
                fallbackAlbumId = if (isAlbum) item.id else null,
                fallbackThumb = thumb.ifEmpty { null }
            )
        }
        val tracks = AudioVersionFilter.deduplicateTracks(rawTracks, preserveOrder = true)
        return CollectionPage(item.id, item.kind, title, strapArtist, strapArtistId, subtitle, thumb, tracks)
    }

    suspend fun artist(id: String, forceRefresh: Boolean = false): ArtistPage? {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            artistMemCache[id]?.takeIf { it.expiresAtMs > now }?.let { return it.value }
            artistDiskFile(id)?.takeIf { it.exists() && it.length() > 2 }?.let { file ->
                val env = runCatching { codec.decodeFromString<DiskArtistEnvelope>(file.readText()) }.getOrNull()
                if (env != null && (now - env.savedAtMs) < 30 * 60_000L) {
                    artistMemCache[id] = CachedEntry(env.page, env.savedAtMs + 30 * 60_000L)
                    return env.page
                }
            }
        }

        val body = JSONObject().apply {
            put("context", webContext())
            put("browseId", id)
        }
        val json = postMusic("browse", body) ?: return null
        val header = json.optJSONObject("header")?.optJSONObject("musicImmersiveHeaderRenderer")
            ?: json.optJSONObject("header")?.optJSONObject("musicVisualHeaderRenderer")
        val name = runsText(header?.optJSONObject("title")).ifEmpty { "Artiste" }
        val sub = runsText(header?.optJSONObject("subscriptionButton")?.optJSONObject("subscribeButtonRenderer")?.optJSONObject("subscriberCountText"))
        val rawThumb = thumbs(header)
        val thumb = rawThumb.replace("=w544-h544", "=w1080-h1080")
        val sections = browseSections(json)
        val topSongs = mutableListOf<Track>()
        val shelves = mutableListOf<Shelf>()
        for (i in 0 until sections.length()) {
            val sec = sections.optJSONObject(i) ?: continue
            sec.optJSONObject("musicShelfRenderer")?.optJSONArray("contents")?.let { arr ->
                for (j in 0 until arr.length()) {
                    parseListItem(arr.optJSONObject(j)?.optJSONObject("musicResponsiveListItemRenderer"), fallbackArtist = name, fallbackArtistId = id)
                        ?.let(topSongs::add)
                }
            }
            parseShelf(sec.optJSONObject("musicCarouselShelfRenderer"))?.let(shelves::add)
        }
        val page = ArtistPage(id, name, sub, thumb, null, null, topSongs, shelves)
        if (artistMemCache.size > 80) artistMemCache.clear()
        artistMemCache[id] = CachedEntry(page, now + 30 * 60_000L)
        artistDiskFile(id)?.let { file ->
            runCatching { file.writeText(codec.encodeToString(DiskArtistEnvelope(now, page))) }
        }
        return page
    }

    suspend fun radio(videoId: String, playlistId: String? = null): List<Track> {
        val listId = playlistId ?: "RDAMVM$videoId"
        val body = JSONObject().apply {
            put("context", webContext())
            put("videoId", videoId)
            put("playlistId", listId)
            put("isAudioOnly", true)
        }
        val json = postMusic("next", body) ?: return emptyList()
        val keepSeed = listId.startsWith("RDEM")
        val out = mutableListOf<Track>()
        for (item in panelItems(json)) {
            // Rows paired Titre / Vidéo by YouTube Music give their official song, like the YouTube Music app.
            val row = officialRow(panelRows(item)) ?: continue
            parsePanelItem(row)?.let { tr ->
                if (keepSeed || tr.id != videoId) out.add(tr)
            }
        }
        return AudioVersionFilter.deduplicateTracks(out, preserveOrder = true)
    }

    suspend fun buildMix(
        seed: Track,
        state: RecommendationState,
        likedTracks: List<Track>,
        playLog: List<PlayRecord>,
        dislikedIds: Set<String>,
        limit: Int = 30
    ): List<Track> = coroutineScope {
        val extra = likedTracks.firstOrNull { it.id != seed.id }
        val seeds = listOfNotNull(seed, extra)
        val pool = seeds.map { s ->
            // The radio of a clip only holds clips, the one of a song only songs.
            async { runCatching { radio(ZsOfficialAudio.idFor(s.id)) }.getOrDefault(emptyList()) }
        }.awaitAll().flatten()
        AudioVersionFilter.deduplicateTracks(
            RecommendationEngine.buildSmartMix(
                candidates = pool,
                seed = seed,
                state = state,
                likedTracks = likedTracks,
                playLog = playLog,
                dislikedIds = dislikedIds,
                limit = limit
            ),
            preserveOrder = true
        )
    }

    suspend fun resolveAudio(videoId: String): ResolvedStream = ZsoundAudioExtractor.resolve(videoId)

    fun pickFormat(resolved: ResolvedStream, quality: AudioQuality, isCellular: Boolean): Pair<AudioFormat, AudioQuality>? =
        ZsoundAudioExtractor.pickFormat(resolved, quality, isCellular)

    private fun browseSections(json: JSONObject): JSONArray {
        val contents = json.optJSONObject("contents") ?: return JSONArray()
        val sc = contents.optJSONObject("singleColumnBrowseResultsRenderer")
            ?: contents.optJSONObject("twoColumnBrowseResultsRenderer")?.optJSONObject("secondaryContents")
        val tabs = contents.optJSONObject("singleColumnBrowseResultsRenderer")?.optJSONArray("tabs")
        val list = tabs?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")
            ?: sc?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")
        return list ?: JSONArray()
    }

    private fun parseShelf(c: JSONObject?): Shelf? {
        c ?: return null
        val header = c.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
            ?: c.optJSONObject("header")?.optJSONObject("musicShelfBasicHeaderRenderer")
        val title = runsText(header?.optJSONObject("title")).ifEmpty { runsText(c.optJSONObject("title")) }
        if (title.isEmpty()) return null
        val arr = c.optJSONArray("contents") ?: return null
        val tracks = mutableListOf<Track>()
        val cols = mutableListOf<CollectionItem>()
        for (i in 0 until arr.length()) {
            val it = arr.optJSONObject(i) ?: continue
            it.optJSONObject("musicResponsiveListItemRenderer")?.let { lr ->
                parseListItem(lr)?.let(tracks::add)
                return@let
            }
            val r = it.optJSONObject("musicTwoRowItemRenderer") ?: continue
            val thumb = thumbs(r)
            val watch = r.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
            val vid = watch?.optString("videoId")?.takeIf { it.isNotEmpty() }
            if (vid != null) {
                val subRuns = runs(r.optJSONObject("subtitle"))
                val parsed = artistOf(subRuns, runsText(r.optJSONObject("subtitle")))
                val rowTitle = runsText(r.optJSONObject("title"))
                val isVideo = isVideoType(musicVideoType(watch)) || AudioVersionFilter.isClipTitle(rowTitle)
                tracks.add(Track(vid, rowTitle, parsed.first, parsed.second, parsed.third.takeIf { it.isNotEmpty() }, seconds = 0, thumbnail = thumb, isMusicVideo = isVideo))
            } else {
                val bid = browseId(r)
                val kind = kindOf(bid)
                if (bid != null && kind != null) {
                    cols.add(CollectionItem(bid, kind, runsText(r.optJSONObject("title")), runsText(r.optJSONObject("subtitle")), thumb))
                }
            }
        }
        val cleanTracks = AudioVersionFilter.deduplicateTracks(tracks, preserveOrder = true)
        return if (cleanTracks.isEmpty() && cols.isEmpty()) null else Shelf(
            id = title,
            title = title,
            tracks = cleanTracks,
            collections = cols.distinctBy { it.id }
        )
    }

    private fun toCollection(r: JSONObject): CollectionItem? {
        val bid = browseId(r) ?: return null
        val kind = kindOf(bid) ?: return null
        val cols = r.optJSONArray("flexColumns") ?: JSONArray()
        val c0 = cols.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
        val c1 = cols.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
        val title = runsText(c0).ifEmpty { runsText(r.optJSONObject("title")) }
        val sub = runsText(c1).ifEmpty { runsText(r.optJSONObject("subtitle")) }
        return CollectionItem(bid, kind, title, sub, thumbs(r))
    }

    fun parseListItem(
        r: JSONObject?,
        fallbackArtist: String? = null,
        fallbackArtistId: String? = null,
        fallbackAlbum: String? = null,
        fallbackAlbumId: String? = null,
        fallbackThumb: String? = null
    ): Track? {
        r ?: return null
        val vid = videoIdOf(r) ?: return null
        val cols = r.optJSONArray("flexColumns") ?: JSONArray()
        val textCols = (0 until cols.length()).map { idx ->
            cols.optJSONObject(idx)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
        }
        val title = runsText(textCols.firstOrNull())

        val metaCols = textCols.drop(1)
        val metaRuns = metaCols.flatMap { runs(it) }
        val fixedRuns = runs(
            r.optJSONArray("fixedColumns")?.optJSONObject(0)
                ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                ?.optJSONObject("text")
        )

        val artistCol = metaCols.map { runs(it) }.firstOrNull { rs -> rs.any { isArtistRun(it) } }.orEmpty()
        val col1Runs = runs(textCols.getOrNull(1))
        val firstMeta = col1Runs.firstOrNull { run ->
            val t = run.optString("text")
            !isSeparator(t) && parseDuration(t) == 0
        }?.optString("text")?.takeIf { it.isNotEmpty() }

        val bulletParts = if (firstMeta != null && firstMeta.contains(" • ")) {
            firstMeta.split(" • ").map { it.trim() }
        } else {
            emptyList()
        }
        val resolvedFirstMeta = bulletParts.firstOrNull() ?: firstMeta

        val albumRun = metaRuns.firstOrNull { pageType(it) == "MUSIC_PAGE_TYPE_ALBUM" }
        val durText = (metaRuns + fixedRuns)
            .flatMap { it.optString("text").split("•") }
            .map { it.trim() }
            .firstOrNull { parseDuration(it) > 0 }
            ?: bulletParts.lastOrNull { parseDuration(it) > 0 }

        val parsed = artistOf(artistCol, resolvedFirstMeta ?: fallbackArtist)
        val resolvedTitle = title.ifEmpty { "Inconnu" }
        val overlayWatch = r.optJSONObject("overlay")
            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicPlayButtonRenderer")
            ?.optJSONObject("playNavigationEndpoint")
            ?.optJSONObject("watchEndpoint")
        val titleWatch = runs(textCols.firstOrNull()).firstOrNull()?.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
        val isVideo = isVideoType(musicVideoType(overlayWatch) ?: musicVideoType(titleWatch)) || AudioVersionFilter.isClipTitle(resolvedTitle)
        val thumb = thumbs(r).ifEmpty { fallbackThumb.orEmpty() }
        return Track(
            id = vid,
            title = resolvedTitle,
            artist = parsed.first,
            artistId = parsed.second ?: fallbackArtistId,
            artists = parsed.third.takeIf { it.isNotEmpty() },
            album = albumRun?.optString("text")?.takeIf { it.isNotEmpty() } ?: fallbackAlbum.orEmpty(),
            albumId = browseId(albumRun) ?: fallbackAlbumId,
            seconds = parseDuration(durText),
            thumbnail = thumb,
            isMusicVideo = isVideo
        )
    }

    private fun parsePanelItem(v: JSONObject): Track? {
        val vid = v.optString("videoId").takeIf { it.isNotEmpty() } ?: return null
        val by = runs(v.optJSONObject("longBylineText"))
        val albumRun = by.firstOrNull { pageType(it) == "MUSIC_PAGE_TYPE_ALBUM" }
        val fb = by.firstOrNull()?.optString("text")?.takeIf { it.isNotEmpty() }
            ?: runsText(v.optJSONObject("shortBylineText"))
        val parsed = artistOf(by, fb)
        val dur = parseDuration(runsText(v.optJSONObject("lengthText")))
        val thumb = hiRes(v.optJSONObject("thumbnail"))
        val resolvedTitle = runsText(v.optJSONObject("title")).ifEmpty { "Inconnu" }
        val navWatch = v.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
        val isVideo = isVideoType(musicVideoType(navWatch)) || AudioVersionFilter.isClipTitle(resolvedTitle)
        return Track(
            id = vid,
            title = resolvedTitle,
            artist = parsed.first,
            artistId = parsed.second,
            artists = parsed.third.takeIf { it.isNotEmpty() },
            album = albumRun?.optString("text").orEmpty(),
            albumId = browseId(albumRun),
            seconds = dur,
            thumbnail = thumb,
            isMusicVideo = isVideo
        )
    }

    private fun isSeparator(s: String): Boolean {
        val trimmed = s.trim()
        return trimmed.isEmpty() || trimmed == "•" || trimmed == "&" || trimmed == ","
    }

    private fun isArtistRun(r: JSONObject): Boolean = pageType(r) == "MUSIC_PAGE_TYPE_ARTIST"

    private fun bylineArtists(rs: List<JSONObject>): List<String> {
        val first = rs.indexOfFirst { isArtistRun(it) }
        if (first < 0) return emptyList()
        var a = first
        while (a > 0 && rs[a - 1].optString("text").trim() != "•") a--
        var b = first
        while (b < rs.size - 1 && rs[b + 1].optString("text").trim() != "•") b++
        val names = mutableListOf<String>()
        for (i in a..b) {
            val r = rs[i]
            if (isArtistRun(r)) {
                val t = r.optString("text").trim()
                if (t.isNotEmpty()) names.add(t)
                continue
            }
            val raw = r.optString("text")
            val norm = raw
                .replace(" feat. ", ",", ignoreCase = true)
                .replace(" ft. ", ",", ignoreCase = true)
                .replace(" & ", ",")
                .replace(" et ", ",", ignoreCase = true)
                .replace(" × ", ",")
            for (p in norm.split(",")) {
                val t = p.trim()
                if (t.isNotEmpty()) names.add(t)
            }
        }
        return names
    }

    private fun artistOf(rs: List<JSONObject>, fallback: String?): Triple<String, String?, List<TrackArtist>> {
        val raw = mutableListOf<TrackArtist>()
        for (r in rs) {
            if (isArtistRun(r)) {
                val txt = r.optString("text").trim()
                if (txt.isNotEmpty()) raw.add(TrackArtist(txt, browseId(r)))
            }
        }
        for (name in bylineArtists(rs)) {
            val clean = name.trim()
            if (clean.isNotEmpty()) raw.add(TrackArtist(clean, null))
        }
        if (raw.isEmpty() && !fallback.isNullOrBlank()) {
            val rawLeft = fallback.split("•").firstOrNull()?.trim().orEmpty()
            for (n in ArtistParser.splitArtistNames(rawLeft)) {
                raw.add(TrackArtist(n, null))
            }
            if (raw.isEmpty()) raw.add(TrackArtist(fallback.trim(), null))
        }
        val out = ArtistParser.merge(raw)
        val artist = if (out.isEmpty()) "Inconnu" else out.joinToString(", ") { it.name }
        val primaryId = out.firstOrNull { !it.browseId.isNullOrEmpty() }?.browseId
        return Triple(artist, primaryId, out)
    }

    private fun runs(obj: JSONObject?): List<JSONObject> {
        val arr = obj?.optJSONArray("runs") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    private fun runsText(obj: JSONObject?): String {
        val arr = obj?.optJSONArray("runs") ?: return ""
        return buildString {
            for (i in 0 until arr.length()) append(arr.optJSONObject(i)?.optString("text").orEmpty())
        }
    }

    private fun videoIdOf(r: JSONObject): String? {
        r.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotEmpty() }?.let { return it }
        return r.optJSONObject("overlay")
            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicPlayButtonRenderer")
            ?.optJSONObject("playNavigationEndpoint")
            ?.optJSONObject("watchEndpoint")
            ?.optString("videoId")
            ?.takeIf { it.isNotEmpty() }
    }

    private fun pageType(r: JSONObject?): String? =
        r?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
            ?.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")
            ?.optString("pageType")
            ?.takeIf { it.isNotEmpty() }

    private fun browseId(r: JSONObject?): String? =
        (r?.optJSONObject("navigationEndpoint") ?: r?.optJSONObject("clickCommand") ?: r?.optJSONObject("onTap"))
            ?.optJSONObject("browseEndpoint")
            ?.optString("browseId")
            ?.takeIf { it.isNotEmpty() }

    private fun watchEndpointOf(r: JSONObject?): JSONObject? =
        (r?.optJSONObject("navigationEndpoint") ?: r?.optJSONObject("onTap"))
            ?.optJSONObject("watchEndpoint")

    // Official song ("Titre"), as YouTube Music pairs it with the clip ("Vidéo")

    internal fun panelItems(json: JSONObject?): List<JSONObject> {
        val contents = json?.optJSONObject("contents")
            ?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
            ?.optJSONObject("tabbedRenderer")
            ?.optJSONObject("watchNextTabbedResultsRenderer")
            ?.optJSONArray("tabs")
            ?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicQueueRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("playlistPanelRenderer")
            ?.optJSONArray("contents") ?: return emptyList()
        return (0 until contents.length()).mapNotNull { contents.optJSONObject(it) }
    }

    /** Every version of one queue row: a plain row, or the song and its clip when YouTube Music pairs them. */
    internal fun panelRows(item: JSONObject): List<JSONObject> {
        item.optJSONObject("playlistPanelVideoRenderer")?.let { return listOf(it) }
        val wrapper = item.optJSONObject("playlistPanelVideoWrapperRenderer") ?: return emptyList()
        val primary = wrapper.optJSONObject("primaryRenderer")?.optJSONObject("playlistPanelVideoRenderer")
        val counterparts = wrapper.optJSONArray("counterpart")?.let { arr ->
            (0 until arr.length()).mapNotNull {
                arr.optJSONObject(it)?.optJSONObject("counterpartRenderer")?.optJSONObject("playlistPanelVideoRenderer")
            }
        }.orEmpty()
        return listOfNotNull(primary) + counterparts
    }

    /** The official song (MUSIC_VIDEO_TYPE_ATV) among the versions of a row, else its first version. */
    internal fun officialRow(rows: List<JSONObject>): JSONObject? = rows.firstOrNull { isOfficialSongRow(it) } ?: rows.firstOrNull()

    private fun isOfficialSongRow(row: JSONObject): Boolean =
        musicVideoType(row.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")) == "MUSIC_VIDEO_TYPE_ATV"

    /**
     * Official song id for [seedId] in a `next` response: the seed itself when it is the song, its paired song
     * when it is a clip, null when YouTube Music has no official song for it.
     */
    internal fun officialSongId(json: JSONObject?, seedId: String): String? =
        officialSongRow(json, seedId)?.optString("videoId")?.takeIf { it.isNotEmpty() }

    private fun officialSongRow(json: JSONObject?, seedId: String): JSONObject? {
        for (item in panelItems(json)) {
            val rows = panelRows(item)
            if (rows.none { it.optString("videoId") == seedId }) continue
            return rows.firstOrNull { isOfficialSongRow(it) }
        }
        return null
    }

    /**
     * The official song YouTube Music plays for [videoId] (same Titre / Vidéo pairing as its app), with its real
     * title, artists, length and square artwork. Cached.
     */
    suspend fun officialSong(videoId: String): Track? {
        val now = System.currentTimeMillis()
        officialSongCache[videoId]?.takeIf { it.expiresAtMs > now }?.let { return it.value }
        val body = JSONObject().apply {
            put("context", webContext())
            put("videoId", videoId)
            put("isAudioOnly", true)
        }
        val json = runCatching { postMusic("next", body) }.getOrNull() ?: return null
        val official = officialSongRow(json, videoId)?.let(::parsePanelItem)
            // A clip saved without its type is recognised here.
            ?: panelItems(json).flatMap(::panelRows).firstOrNull { it.optString("videoId") == videoId }
                ?.let(::parsePanelItem)?.let { findStudioVersion(it) }
        if (officialSongCache.size > 400) officialSongCache.clear()
        officialSongCache[videoId] = CachedEntry(official, now + if (official == null) 600_000L else 6 * 3_600_000L)
        return official
    }

    private fun musicVideoType(watch: JSONObject?): String? =
        watch?.optJSONObject("watchEndpointMusicSupportedConfigs")
            ?.optJSONObject("watchEndpointMusicConfig")
            ?.optString("musicVideoType")
            ?.takeIf { it.isNotEmpty() }

    private fun isVideoType(mvt: String?): Boolean =
        mvt == "MUSIC_VIDEO_TYPE_OMV" || mvt == "MUSIC_VIDEO_TYPE_UGC"

    private fun kindOf(id: String?): CollectionKind? {
        id ?: return null
        return when {
            id.startsWith("MPRE") || id.startsWith("OLAK") -> CollectionKind.ALBUM
            id.startsWith("UC") -> CollectionKind.ARTIST
            id.startsWith("VL") || id.startsWith("PL") || id.startsWith("RD") -> CollectionKind.PLAYLIST
            else -> null
        }
    }

    private fun thumbs(r: JSONObject?): String {
        r ?: return ""
        return hiRes(r.optJSONObject("thumbnail")).ifEmpty { hiRes(r.optJSONObject("thumbnailRenderer")) }
    }

    private fun hiRes(container: JSONObject?): String {
        val list = container?.optJSONObject("musicThumbnailRenderer")?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            ?: container?.optJSONArray("thumbnails")
            ?: return ""
        if (list.length() == 0) return ""
        val raw = list.optJSONObject(list.length() - 1)?.optString("url").orEmpty()
        return sizedThumb(raw, 544)
    }

    fun parseDuration(s: String?): Int {
        if (s.isNullOrBlank()) return 0
        val parts = s.trim().split(":").mapNotNull { it.toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }
}

object LyricsClient {
    suspend fun fetch(track: Track): LyricsResult? = withContext(Dispatchers.IO) {
        val artist = URLEncoder.encode(ArtistParser.splitArtistNames(track.artist).firstOrNull() ?: track.artist, "UTF-8")
        val title = URLEncoder.encode(track.title, "UTF-8")
        val req = Request.Builder()
            .url("https://lrclib.net/api/get?artist_name=$artist&track_name=$title")
            .header("User-Agent", "Zsound-Android/0.0.2")
            .build()
        runCatching {
            YouTubeClient.okHttp.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null
                val obj = JSONObject(res.body?.string() ?: return@use null)
                val syncedRaw = obj.optString("syncedLyrics")
                val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() }
                val synced = parseLRC(syncedRaw)
                if (synced != null || plain != null) LyricsResult(synced, plain) else null
            }
        }.getOrNull()
    }

    private fun parseLRC(raw: String): List<LyricLine>? {
        if (raw.isBlank()) return null
        val regex = Regex("\\[(\\d+):(\\d+(?:\\.\\d+)?)\\](.*)")
        val lines = mutableListOf<LyricLine>()
        var idx = 0
        for (line in raw.lines()) {
            val m = regex.find(line) ?: continue
            val min = m.groupValues[1].toDoubleOrNull() ?: continue
            val sec = m.groupValues[2].toDoubleOrNull() ?: continue
            val txt = m.groupValues[3].trim()
            if (txt.isNotEmpty()) lines.add(LyricLine(idx++, min * 60.0 + sec, txt))
        }
        return lines.takeIf { it.isNotEmpty() }
    }
}
