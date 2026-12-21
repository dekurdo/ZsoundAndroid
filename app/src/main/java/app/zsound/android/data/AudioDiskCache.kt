package app.zsound.android.data

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import app.zsound.android.model.AudioFormat
import app.zsound.android.model.AudioQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.TreeSet
import java.util.concurrent.ConcurrentHashMap

/** Format of a cached file, stored in the cache index next to its bytes. */
@Serializable
data class CachedFormat(
    val itag: Int,
    val codec: String,
    val kbps: Int,
    val sampleRate: Int,
    val bitDepth: Int?,
    val durationSeconds: Double?,
    val quality: AudioQuality,
    val loudnessDb: Double?
) {
    /** The host is never contacted: every byte is already on disk. */
    fun toAudioFormat() = AudioFormat(itag, "https://cache.invalid/$itag", codec, kbps, sampleRate, 0L, false, "", durationSeconds, bitDepth)
}

data class LruCacheEntry(
    val id: String,
    val sizeBytes: Long,
    val lastAccessedAtMs: Long
)

@OptIn(UnstableApi::class)
private class DynamicLruCacheEvictor(initialMaxBytes: Long) : CacheEvictor {
    @Volatile
    var maxBytes: Long = initialMaxBytes

    private val leastRecentlyUsed = TreeSet<CacheSpan> { lhs, rhs ->
        val dt = lhs.lastTouchTimestamp - rhs.lastTouchTimestamp
        if (dt != 0L) if (dt < 0L) -1 else 1
        else lhs.compareTo(rhs)
    }
    private var currentSize = 0L

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() {}

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != -1L) {
            evictCache(cache, length)
        }
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        leastRecentlyUsed.add(span)
        currentSize += span.length
        evictCache(cache, 0L)
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        leastRecentlyUsed.remove(span)
        currentSize -= span.length
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }

    fun trimNow(cache: Cache) {
        evictCache(cache, 0L)
    }

    private fun evictCache(cache: Cache, requiredSpace: Long) {
        val cap = maxBytes
        while (currentSize + requiredSpace > cap && leastRecentlyUsed.isNotEmpty()) {
            val victim = leastRecentlyUsed.first()
            cache.removeSpan(victim)
        }
    }
}

@OptIn(UnstableApi::class)
object AudioDiskCache {
    const val DEFAULT_MAX_MB = 2048
    const val PREFS_NAME = "zs_cache_prefs"
    const val KEY_MAX_MB = "audio_cache_max_mb"
    private const val META_FORMAT = "zs_format"
    private const val PREFIX_BYTES = 4_000_000L
    val ALLOWED_CAPS_MB = listOf(1024, 2048, 5120)

    @Volatile
    private var cache: SimpleCache? = null

    @Volatile
    private var evictor: DynamicLruCacheEvictor? = null

    @Volatile
    private var currentMaxBytes: Long = DEFAULT_MAX_MB * 1024L * 1024L

    @Volatile
    private var cacheDirRef: File? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefetchJobs = ConcurrentHashMap<String, Job>()
    private val prefetchSlots = Semaphore(2)
    private val lock = Any()

    fun normalizeCapMb(raw: Int): Int {
        if (raw in ALLOWED_CAPS_MB) return raw
        if (raw == 250 || raw == 500) return 1024
        return DEFAULT_MAX_MB
    }

    fun init(context: Context, maxMb: Int = DEFAULT_MAX_MB) {
        val validMb = normalizeCapMb(maxMb)
        currentMaxBytes = validMb * 1024L * 1024L
        synchronized(lock) {
            if (cache != null) {
                evictor?.maxBytes = currentMaxBytes
                return
            }
            val dir = File(context.cacheDir, "zs_audio_cache")
            if (!dir.exists()) dir.mkdirs()
            cacheDirRef = dir
            runCatching {
                val db = StandaloneDatabaseProvider(context.applicationContext)
                val dynEvictor = DynamicLruCacheEvictor(currentMaxBytes)
                evictor = dynEvictor
                cache = SimpleCache(dir, dynEvictor, db)
            }
        }
    }

    fun getCache(): SimpleCache? = cache

    /** [writeToCache] is false for the standby player: its open connection would lock the file and block [precache]. */
    fun buildDataSourceFactory(userAgent: String, writeToCache: Boolean = true): DataSource.Factory {
        val httpFactory = OkHttpDataSource.Factory(YouTubeClient.okHttp)
            .setUserAgent(userAgent.ifBlank { YouTubeClient.PRODUCER_USER_AGENT })
        val simpleCache = cache ?: return httpFactory
        return CacheDataSource.Factory()
            .setCache(simpleCache)
            .setUpstreamDataSourceFactory(httpFactory)
            .setCacheWriteDataSinkFactory(
                if (writeToCache) {
                    CacheDataSink.Factory()
                        .setCache(simpleCache)
                        .setFragmentSize(2L * 1024L * 1024L)
                } else null
            )
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /** Formats of one track never share a key: mixing their bytes would corrupt the file. */
    fun cacheKey(trackId: String, format: AudioFormat): String = "$trackId#${format.itag}"

    /** True when the beginning of this exact format is on disk, which is enough to start instantly. */
    fun hasPrefix(trackId: String, format: AudioFormat): Boolean {
        val simpleCache = cache ?: return false
        return runCatching {
            simpleCache.getCachedBytes(cacheKey(trackId, format), 0L, 1_024_000L) >= 512_000L
        }.getOrDefault(false)
    }

    /** Stores what is needed to replay the file later without resolving the track on the network. */
    fun rememberFormat(trackId: String, format: AudioFormat, quality: AudioQuality, loudnessDb: Double?) {
        val simpleCache = cache ?: return
        if (format.isHLS) return
        val meta = CachedFormat(format.itag, format.codec, format.kbps, format.sampleRate, format.bitDepth, format.durationSeconds, quality, loudnessDb)
        scope.launch {
            runCatching {
                simpleCache.applyContentMetadataMutations(
                    cacheKey(trackId, format),
                    ContentMetadataMutations().set(META_FORMAT, Json.encodeToString(meta))
                )
            }
        }
    }

    /** Best format of this track that is entirely on disk. */
    fun fullyCached(trackId: String): CachedFormat? {
        val simpleCache = cache ?: return null
        return runCatching {
            simpleCache.keys.filter { it.startsWith("$trackId#") }.mapNotNull { key ->
                val meta = simpleCache.getContentMetadata(key)
                val length = ContentMetadata.getContentLength(meta)
                if (length <= 0L || !simpleCache.isCached(key, 0L, length)) return@mapNotNull null
                meta.get(META_FORMAT, null as String?)?.let { Json.decodeFromString<CachedFormat>(it) }
            }.maxByOrNull { it.kbps }
        }.getOrNull()
    }

    fun precache(trackId: String, format: AudioFormat, quality: AudioQuality, loudnessDb: Double?, wholeFile: Boolean) {
        val simpleCache = cache ?: return
        if (trackId.isBlank() || format.url.isBlank() || format.isHLS) return
        val key = cacheKey(trackId, format)
        val jobKey = if (wholeFile) "$key full" else key
        if (prefetchJobs.containsKey(jobKey) || (!wholeFile && hasPrefix(trackId, format))) return
        rememberFormat(trackId, format, quality, loudnessDb)

        val job = scope.launch {
            prefetchSlots.withPermit {
                runCatching {
                    val httpFactory = OkHttpDataSource.Factory(YouTubeClient.okHttp)
                        .setUserAgent(format.userAgent.ifBlank { YouTubeClient.PRODUCER_USER_AGENT })
                    val cacheDs = CacheDataSource.Factory()
                        .setCache(simpleCache)
                        .setUpstreamDataSourceFactory(httpFactory)
                        .setFlags(CacheDataSource.FLAG_BLOCK_ON_CACHE or CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                        .createDataSource()
                    val spec = DataSpec.Builder()
                        .setUri(Uri.parse(format.url))
                        .setKey(key)
                        .setLength(if (wholeFile) C.LENGTH_UNSET.toLong() else PREFIX_BYTES)
                        .build()
                    runInterruptible { CacheWriter(cacheDs, spec, null, null).cache() }
                }
            }
        }
        prefetchJobs[jobKey] = job
        job.invokeOnCompletion { prefetchJobs.remove(jobKey, job) }
    }

    fun totalUsageBytes(): Long {
        val simpleCache = cache
        if (simpleCache != null) {
            return runCatching { simpleCache.cacheSpace }.getOrDefault(0L)
        }
        val dir = cacheDirRef ?: return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /** Drops the downloads of tracks that left the queue or are no longer next. [keep] holds audio ids. */
    fun cancelPrefetchesExcept(keep: Set<String>) {
        prefetchJobs.forEach { (key, job) -> if (key.substringBefore('#') !in keep) job.cancel() }
    }

    fun cancelBackgroundPrefetches() {
        prefetchJobs.values.forEach { it.cancel() }
        prefetchJobs.clear()
    }

    fun clearAll() {
        cancelBackgroundPrefetches()
        val simpleCache = cache ?: return
        runCatching {
            simpleCache.keys.toList().forEach { key ->
                simpleCache.removeResource(key)
            }
        }
    }

    fun updateMaxSizeMb(context: Context, maxMb: Int) {
        val validMb = normalizeCapMb(maxMb)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY_MAX_MB, validMb).apply()
        val nextBytes = validMb * 1024L * 1024L
        currentMaxBytes = nextBytes
        val dyn = evictor
        dyn?.maxBytes = nextBytes
        val simpleCache = cache ?: return
        scope.launch {
            runCatching {
                dyn?.trimNow(simpleCache)
            }
        }
    }

    /** Pure LRU eviction planner (unit-tested in CoreLogicTest). */
    fun computeLruEvictions(entries: List<LruCacheEntry>, maxBytes: Long): Pair<List<LruCacheEntry>, List<LruCacheEntry>> {
        if (maxBytes < 0L) return emptyList<LruCacheEntry>() to entries
        val sorted = entries.sortedByDescending { it.lastAccessedAtMs }
        var used = 0L
        val kept = mutableListOf<LruCacheEntry>()
        val evicted = mutableListOf<LruCacheEntry>()
        for (item in sorted) {
            val sz = item.sizeBytes.coerceAtLeast(0L)
            if (used + sz <= maxBytes) {
                used += sz
                kept.add(item)
            } else {
                evicted.add(item)
            }
        }
        return kept to evicted
    }
}
