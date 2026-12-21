package app.zsound.android.player

import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import app.zsound.android.data.AudioDiskCache
import app.zsound.android.data.CachedFormat
import app.zsound.android.data.LibraryRepository
import app.zsound.android.data.OfflineRepository
import app.zsound.android.data.RecommendationEngine
import app.zsound.android.data.SavedSession
import app.zsound.android.data.YouTubeClient
import app.zsound.android.data.ZsoundAudioExtractor
import app.zsound.android.model.AudioFormat
import app.zsound.android.model.AudioQuality
import app.zsound.android.model.AudioVersionFilter
import app.zsound.android.model.PlaySource
import app.zsound.android.model.RepeatMode
import app.zsound.android.model.ResolvedStream
import app.zsound.android.model.StreamMeta
import app.zsound.android.model.Track
import app.zsound.android.model.sizedThumb
import coil.Coil
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

@Immutable
data class PlaybackClockState(
    val currentTimeSec: Double = 0.0,
    val durationSec: Double = 0.0
)

@Immutable
data class PlayerUiState(
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    val current: Track? = null,
    val source: PlaySource? = null,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val isBuffering: Boolean = false,
    val trackSlideDirection: Int = 1,
    val shuffle: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val streamMeta: StreamMeta? = null,
    val toastMessage: String? = null,
    val sleepTimerEndMs: Long? = null,
    val sleepAtEndOfTrack: Boolean = false,
    /** Ids of upcoming tracks the user added by hand (Lire ensuite / Ajouter à la file): they play first. */
    val manualIds: Set<String> = emptySet()
)

/** Upcoming tracks split into the ones added by hand (played first) and the rest of the playlist or radio. */
fun PlayerUiState.upcomingSplit(): Pair<List<Track>, List<Track>> {
    val manual = ArrayList<Track>()
    val next = ArrayList<Track>()
    val seen = HashSet<String>()
    for (t in queue.drop((index + 1).coerceAtLeast(0))) {
        if (t.id in manualIds && seen.add(t.id)) manual.add(t) else next.add(t)
    }
    return manual to next
}

/** Keeps only the hand-added ids still waiting after [index]. */
internal fun prunedManualIds(queue: List<Track>, index: Int, ids: Set<String>): Set<String> =
    if (ids.isEmpty()) ids else ids.intersect(queue.drop((index + 1).coerceAtLeast(0)).map { it.id }.toSet())

/** Moves one element to the final position [to] (drag & drop in the queue). */
internal fun <T> List<T>.movedTo(from: Int, to: Int): List<T> {
    if (from !in indices) return this
    val m = toMutableList()
    val item = m.removeAt(from)
    m.add(to.coerceIn(0, m.size), item)
    return m
}

object ZsTrackDuration {
    /** Extra seconds of stream past the catalog length tolerated before playback is cut at the real end. */
    const val SILENT_TAIL_TOLERANCE = 4.0

    /**
     * Playback length of a track. A stream or file notably longer than the catalog length carries a silent
     * tail (e.g. a video with minutes of blank after the song): the catalog length wins and playback stops there.
     */
    fun resolve(trackSeconds: Int, streamDuration: Double?, assetDuration: Double?): Double {
        val validStream = if (streamDuration != null && streamDuration.isFinite() && streamDuration > 0) streamDuration else 0.0
        val validTrack = if (trackSeconds > 0) trackSeconds.toDouble() else 0.0
        val validAsset = if (assetDuration != null && assetDuration.isFinite() && assetDuration > 0) assetDuration else 0.0
        if (validTrack > 30 && maxOf(validStream, validAsset) > validTrack + SILENT_TAIL_TOLERANCE) return validTrack
        val bestKnown = if (validStream > 0) validStream else validTrack
        if (bestKnown > 0) {
            if (validAsset > 0 && abs(validAsset - bestKnown) <= 3.0) return validAsset
            return bestKnown
        }
        return validAsset
    }
}

/** AudioTrack handles speed itself, so Media3 would size its buffer for 8x. The app never exceeds 2x. */
@OptIn(UnstableApi::class)
private object ZsBufferSizeProvider : DefaultAudioSink.AudioTrackBufferSizeProvider {
    override fun getBufferSizeInBytes(
        minBufferSizeInBytes: Int,
        encoding: Int,
        outputMode: Int,
        pcmFrameSize: Int,
        sampleRate: Int,
        bitrate: Int,
        maxAudioTrackPlaybackSpeed: Double
    ): Int = DefaultAudioSink.AudioTrackBufferSizeProvider.DEFAULT.getBufferSizeInBytes(
        minBufferSizeInBytes, encoding, outputMode, pcmFrameSize, sampleRate, bitrate, min(maxAudioTrackPlaybackSpeed, 2.0)
    )
}

@OptIn(UnstableApi::class)
class PlayerController(
    private val context: Context,
    private val library: LibraryRepository,
    private val offline: OfflineRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val _clock = MutableStateFlow(PlaybackClockState())
    val clock: StateFlow<PlaybackClockState> = _clock.asStateFlow()

    private val outputMonitor = AudioOutputMonitor(context)
    val outputDevice: StateFlow<AudioOutputInfo> = outputMonitor.outputDevice
    val availableOutputs: StateFlow<List<AudioOutputDeviceOption>> = outputMonitor.availableOutputs

    fun openOutputSwitcher() {
        outputMonitor.openOutputSwitcher()
    }

    fun openBluetoothSettings() {
        outputMonitor.openBluetoothSettings()
    }

    fun selectOutputDevice(deviceId: Int): Boolean = outputMonitor.selectOutputDevice(deviceId)

    private fun effectiveCrossfadeSeconds(): Double =
        library.prefs.value.crossfadeSeconds

    private val audioAttrs = AudioAttributes.Builder()
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .setUsage(C.USAGE_MEDIA)
        .build()

    private val processors = HashMap<ExoPlayer, ZsQualityAudioProcessor>()
    private var activePlayer: ExoPlayer = buildPlayer()
    private var standbyPlayer: ExoPlayer = buildPlayer()
    private val zsoundEq = ZsoundEqualizer()
    var onSessionPlayerChanged: ((Player) -> Unit)? = null

    private val streamCache = mutableMapOf<String, ResolvedStream>()
    private val upgradedStudioIds = mutableSetOf<String>()
    private val prewarmedIds = mutableSetOf<String>()
    private var originalOrder: List<Track>? = null
    private var loadJob: Job? = null
    private var standbyJob: Job? = null
    private var fallbackJob: Job? = null
    private var crossfadeJob: Job? = null
    private var toastJob: Job? = null
    private var mixJob: Job? = null

    private var activeLoudnessDb: Double? = null
    private var outgoingLoudnessDb: Double? = null
    private var outgoingStartVolume: Float = 1.0f
    private var activeAuthoritativeDuration: Double? = null
    private var standbyIndex: Int? = null
    private var standbyTrack: Track? = null
    private var standbyLoudnessDb: Double? = null
    private var standbyAuthoritativeDuration: Double? = null
    private var standbyStreamMeta: StreamMeta? = null
    private var standbyReady = false
    private var isCrossfading = false
    private var listenedTrack: Track? = null
    private var listenedSeconds = 0
    private var lastWholeSecond = -1
    private var serviceBound = false
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var retryJob: Job? = null
    private var retryAttempt = 0
    private var waitingForNetwork = false
    private var sleepJob: Job? = null
    private var prefetchedForTrackId: String? = null
    private var activeFromStandby = false

    private val activeListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                _state.update { it.copy(isLoading = false, isBuffering = false) }
                refreshDurationFromActive()
                triggerProactivePreload()
            } else if (playbackState == Player.STATE_BUFFERING && activePlayer.playWhenReady) {
                _state.update { it.copy(isLoading = true, isBuffering = true) }
            } else if (playbackState == Player.STATE_ENDED) {
                handleTrackEnded()
            }
        }

        override fun onIsPlayingChanged(playing: Boolean) {
            val s = _state.value
            if (!playing && s.isLoading && activePlayer.playWhenReady) return
            _state.update { it.copy(isPlaying = playing) }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (audioSessionId > 0) {
                zsoundEq.attachToSession(audioSessionId)
                syncEqualizer()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.value.current?.let { scheduleRetry(it) }
        }
    }

    private val standbyListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                standbyReady = true
            } else if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
                standbyReady = false
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val failedTrack = standbyTrack
            standbyReady = false
            if (failedTrack != null) {
                streamCache.remove(failedTrack.id)
                ZsoundAudioExtractor.evict(failedTrack.id)
            }
            standbyIndex = null
            standbyTrack = null
        }
    }

    init {
        activePlayer.addListener(activeListener)
        standbyPlayer.addListener(standbyListener)
        val p = library.prefs.value
        _state.update { it.copy(shuffle = p.shuffle, repeatMode = p.repeatMode) }
        syncEqualizer()
        scope.launch {
            library.prefs.collect { prefs ->
                zsoundEq.apply(prefs.eqEnabled, prefs.eqBands, prefs.bassBoostDb)
                processors.values.forEach {
                    it.enhancementEnabled = prefs.zsQualityEnhancement
                    it.profile = ZsQualityProfile.fromKey(prefs.zsQualityProfile)
                }
            }
        }
        runCatching {
            connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scope.launch { resumeAfterReconnect() }
                }
            })
        }
        restoreSession()
        startTicker()
    }

    fun syncEqualizer() {
        val prefs = library.prefs.value
        if (activePlayer.audioSessionId > 0) {
            zsoundEq.attachToSession(activePlayer.audioSessionId)
        }
        zsoundEq.apply(prefs.eqEnabled, prefs.eqBands, prefs.bassBoostDb)
    }

    fun currentSessionPlayer(): Player = activePlayer

    private fun buildPlayer(): ExoPlayer {
        val dsFactory = AudioDiskCache.buildDataSourceFactory(YouTubeClient.PRODUCER_USER_AGENT)
        val processor = ZsQualityAudioProcessor().also {
            it.enhancementEnabled = library.prefs.value.zsQualityEnhancement
            it.profile = ZsQualityProfile.fromKey(library.prefs.value.zsQualityProfile)
        }
        // 16-bit decoders go through the ZS float processor. FLAC / Hi-Res already decodes to float and is left untouched.
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(true)
                .setEnableAudioTrackPlaybackParams(true)
                .setAudioProcessorChain(ZsQualityProcessorChain(processor))
                .setAudioTrackBufferSizeProvider(ZsBufferSizeProvider)
                .build()
        }
        val loadControl = DefaultLoadControl.Builder()
            // Deep reserve so a network drop does not cut the music (audio only: about 3 MB at 256 kbps).
            .setBufferDurationsMs(30_000, 90_000, 350, 1_000)
            .build()
        return ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dsFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .also { processors[it] = processor }
    }

    /** Silent retry after 1, 2, 4 then 8 s. Offline, it waits for the network instead of using up the attempts. */
    private fun scheduleRetry(track: Track) {
        fallbackJob?.cancel()
        retryJob?.cancel()
        _state.update { it.copy(isLoading = true, isBuffering = true) }
        waitingForNetwork = !isOnline()
        if (waitingForNetwork) return
        if (retryAttempt >= 4) {
            activePlayer.playWhenReady = false
            _state.update { it.copy(isLoading = false, isBuffering = false, isPlaying = false) }
            showToast("Connexion instable · Réessaie dans un instant")
            return
        }
        val waitMs = 1_000L shl retryAttempt
        retryAttempt++
        retryJob = scope.launch {
            delay(waitMs)
            if (_state.value.current?.id != track.id) return@launch
            streamCache.remove(track.id)
            ZsoundAudioExtractor.evict(track.id)
            loadJob?.cancel()
            loadJob = scope.launch {
                loadAndPlay(track, (_clock.value.currentTimeSec * 1000).toLong(), forceNormalQuality = retryAttempt >= 2)
            }
        }
    }

    private fun resumeAfterReconnect() {
        val cur = _state.value.current ?: return
        if (!waitingForNetwork || !_state.value.isPlaying) return
        retryAttempt = 0
        scheduleRetry(cur)
    }

    private fun resetRetry() {
        retryJob?.cancel()
        retryAttempt = 0
        waitingForNetwork = false
    }

    private fun ensureServiceStarted() {
        if (serviceBound) return
        serviceBound = true
        runCatching {
            val token = SessionToken(context, ComponentName(context, ZsoundPlaybackService::class.java))
            val future = MediaController.Builder(context, token).buildAsync()
            controllerFuture = future
            future.addListener({
                runCatching { future.get() }
            }, ContextCompat.getMainExecutor(context))
        }.onFailure {
            serviceBound = false
        }
    }

    private fun startTicker() {
        scope.launch {
            while (true) {
                // Fast ticks only while playing (crossfade timing); paused playback ticks slowly to save battery.
                delay(if (_state.value.isPlaying) 250 else 1000)
                runCatching {
                    val s = _state.value
                    if (s.current != null && activePlayer.playbackState != Player.STATE_IDLE) {
                        val posSec = max(0.0, activePlayer.currentPosition / 1000.0)
                        val playerDurSec = activePlayer.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.div(1000.0) ?: 0.0
                        val dur = resolveDuration(
                            trackSeconds = s.current.seconds,
                            streamDuration = activeAuthoritativeDuration,
                            assetDuration = playerDurSec
                        )
                        if (s.isPlaying) {
                            val whole = posSec.toInt()
                            if (whole != lastWholeSecond) {
                                lastWholeSecond = whole
                                listenedSeconds++
                                if (whole % 15 == 0) retryAttempt = 0 // playback is healthy again
                                if (dur > 10 && posSec >= dur * 0.10 && prefetchedForTrackId != s.current.id) {
                                    // Weak or metered network: start loading the next track earlier.
                                    if (posSec >= dur * 0.25 || connectivity.isActiveNetworkMetered) prefetchUpcoming()
                                }
                            }
                        }
                        _clock.update { prev ->
                            val keepPrev = prev.durationSec.takeIf { d -> abs(d - dur) < 1.0 } ?: dur
                            val shown = max(dur, keepPrev)
                            // The bar and the timers never go past the real end.
                            PlaybackClockState(currentTimeSec = if (shown > 0) min(posSec, shown) else posSec, durationSec = shown)
                        }
                        checkCrossfadeWindow(posSec, dur)
                        endAtRealEndIfNeeded(s, posSec, dur, playerDurSec)
                    }
                }
            }
        }
    }

    private var endedEarlyFor: String? = null

    /**
     * Silent tail: the stream runs past the real song. Ends the track at its real length, or after 2.5 s of
     * digital silence in the last 20 % (ZS Audio Engine detector) when the catalog length is missing.
     */
    private fun endAtRealEndIfNeeded(s: PlayerUiState, posSec: Double, dur: Double, playerDurSec: Double) {
        val cur = s.current ?: return
        if (posSec < dur * 0.5) endedEarlyFor = null
        if (!s.isPlaying || isCrossfading || dur <= 30 || endedEarlyFor == cur.id) return
        val pastRealEnd = playerDurSec > dur + ZsTrackDuration.SILENT_TAIL_TOLERANCE && posSec >= dur + 0.5
        val silentTail = posSec >= dur * 0.8 && (processors[activePlayer]?.trailingSilenceSec ?: 0.0) >= 2.5
        if (pastRealEnd || silentTail) {
            endedEarlyFor = cur.id
            handleTrackEnded()
        }
    }

    private fun refreshDurationFromActive() {
        val cur = _state.value.current ?: return
        val playerDur = activePlayer.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.div(1000.0)
        val resolved = resolveDuration(cur.seconds, activeAuthoritativeDuration, playerDur)
        if (resolved > 0) {
            activeAuthoritativeDuration = resolved
            _clock.update { it.copy(durationSec = resolved) }
        }
    }

    private fun resolveDuration(trackSeconds: Int, streamDuration: Double?, assetDuration: Double?): Double =
        ZsTrackDuration.resolve(trackSeconds, streamDuration, assetDuration)

    fun playList(tracks: List<Track>, startAt: Int = 0, source: PlaySource? = null, overrideShuffle: Boolean? = null) {
        if (tracks.isEmpty()) return
        ensureServiceStarted()
        cancelCrossfade()
        mixJob?.cancel()
        val shuffleNow = overrideShuffle ?: _state.value.shuffle
        if (overrideShuffle != null) {
            library.updatePrefs { it.copy(shuffle = overrideShuffle) }
        }
        val safeIdx = startAt.coerceIn(tracks.indices)
        val nextQueue: List<Track>
        val startIdx: Int
        if (shuffleNow) {
            originalOrder = tracks
            val chosen = tracks[safeIdx]
            val rest = tracks.filterIndexed { idx, _ -> idx != safeIdx }.shuffled()
            nextQueue = listOf(chosen) + rest
            startIdx = 0
        } else {
            originalOrder = null
            nextQueue = tracks
            startIdx = safeIdx
        }
        _state.update { it.copy(queue = nextQueue, source = source, shuffle = shuffleNow) }
        playAt(startIdx, autoplay = true)
    }

    fun playMix(seed: Track, title: String? = null) {
        ensureServiceStarted()
        cancelCrossfade()
        mixJob?.cancel()
        if (library.prefs.value.offlineMode) {
            val localPool = offline.entries.value.map { it.track }.filter { it.id != seed.id }
            val ranked = (listOf(seed) + localPool).take(30)
            _state.update {
                it.copy(
                    queue = ranked,
                    source = PlaySource(title ?: "Hors-ligne · ${seed.title}", app.zsound.android.model.CollectionKind.DOWNLOADS, seed.id),
                    shuffle = false
                )
            }
            originalOrder = null
            playAt(0, autoplay = true)
            return
        }
        _state.update {
            it.copy(
                queue = listOf(seed),
                source = PlaySource(title ?: "Mix ${seed.title}", app.zsound.android.model.CollectionKind.RADIO, seed.id),
                shuffle = false
            )
        }
        originalOrder = null
        playAt(0, autoplay = true)
        mixJob = scope.launch {
            val lib = library.library.value
            val mix = YouTubeClient.buildMix(
                seed = seed,
                state = lib.recommendationState,
                likedTracks = lib.likes,
                playLog = lib.playLog,
                dislikedIds = lib.dislikedTrackIds.toSet(),
                limit = 30
            )
            if (_state.value.current?.id == seed.id && mix.isNotEmpty()) {
                val existing = _state.value.queue.map { it.id }.toSet()
                val added = mix.filterNot { existing.contains(it.id) }
                if (added.isNotEmpty()) {
                    _state.update { it.copy(queue = it.queue + added) }
                    triggerProactivePreload()
                }
            }
        }
    }

    fun playAt(i: Int, autoplay: Boolean = true, resumeMs: Long = 0L, direction: Int = 1) {
        val q = _state.value.queue
        if (i !in q.indices) return
        ensureServiceStarted()
        cancelCrossfade()
        loadJob?.cancel()
        fallbackJob?.cancel()
        commitListen()
        val track = q[i]
        listenedTrack = track
        listenedSeconds = 0
        lastWholeSecond = -1
        activeLoudnessDb = null
        resetRetry()
        activeFromStandby = false
        activeAuthoritativeDuration = if (track.seconds > 0) track.seconds.toDouble() else null
        runCatching {
            activePlayer.pause()
            activePlayer.clearMediaItems()
        }
        _clock.value = PlaybackClockState(
            currentTimeSec = resumeMs / 1000.0,
            durationSec = track.seconds.toDouble()
        )
        // 0 ms optimistic visual feedback
        _state.update {
            it.copy(
                index = i,
                current = track,
                manualIds = prunedManualIds(it.queue, i, it.manualIds),
                isPlaying = autoplay,
                isLoading = autoplay,
                isBuffering = autoplay,
                trackSlideDirection = direction,
                streamMeta = null
            )
        }
        if (!autoplay) {
            saveSession()
            return
        }
        library.recordTrackPlay(track)
        saveSession()
        loadJob = scope.launch {
            loadAndPlay(track, resumeMs)
        }
    }

    private suspend fun loadAndPlay(track: Track, resumeMs: Long, forceNormalQuality: Boolean = false) {
        runCatching {
            val prefs = library.prefs.value
            val localFile = offline.getLocalAudioFile(track.id)?.takeIf { it.exists() && it.length() > 1024L }
            if (localFile != null) {
                val entry = offline.getEntry(track.id)
                val q = entry?.quality ?: prefs.downloadQuality
                val authDur = resolveDuration(track.seconds, null, null)
                if (authDur > 0) {
                    activeAuthoritativeDuration = authDur
                    _clock.update { it.copy(durationSec = authDur) }
                }
                activeLoudnessDb = null
                val localUri = Uri.fromFile(localFile).toString()
                val coverUri = offline.getLocalCoverFile(track.id)?.let(Uri::fromFile)
                activePlayer.setMediaSource(buildLocalSource(track, localUri, coverUri))
                if (resumeMs > 1000L) activePlayer.seekTo(resumeMs)
                activePlayer.playbackParameters = PlaybackParameters(prefs.playbackSpeed.toFloat())
                activePlayer.prepare()
                activePlayer.playWhenReady = true
                _state.update {
                    it.copy(
                        streamMeta = StreamMeta(
                            requestedQuality = q,
                            effectiveQuality = q,
                            codec = entry?.codec ?: "AAC",
                            kbps = entry?.kbps ?: 256,
                            sampleRate = entry?.sampleRate ?: 44100,
                            networkLabel = "Hors-ligne",
                            bitDepth = entry?.bitDepth
                        )
                    )
                }
                applyVolume(null)
                syncEqualizer()
                return
            }

            val isCell = isCellular()
            val requested = if (forceNormalQuality) AudioQuality.NORMAL else if (isCell) prefs.cellularQuality else prefs.wifiQuality
            val cached = usableCached(track.id, requested, isCell)
            if (prefs.offlineMode && cached == null) {
                _state.update { it.copy(isLoading = false, isBuffering = false, isPlaying = false) }
                showToast("Mode hors-ligne actif · Titre non téléchargé")
                return
            }

            val resolved = if (cached == null) resolveCached(track) else null
            if (_state.value.current?.id != track.id) return
            val (fmt, effective) = cached?.let { it.toAudioFormat() to it.quality }
                ?: resolved?.let { YouTubeClient.pickFormat(it, requested, isCell) }
                ?: throw IllegalStateException("Aucun flux audio disponible")
            val loudnessDb = if (cached != null) cached.loudnessDb else resolved?.loudnessDb
            val isDiskCached = cached != null || AudioDiskCache.hasPrefix(track.id, fmt)
            if (cached == null) AudioDiskCache.rememberFormat(track.id, fmt, effective, loudnessDb)

            val trackSecs = if (upgradedStudioIds.contains(track.id)) 0 else track.seconds
            val authDur = resolveDuration(trackSecs, fmt.durationSeconds ?: resolved?.durationSeconds, null)
            if (authDur > 0) {
                activeAuthoritativeDuration = authDur
                _clock.update { it.copy(durationSec = authDur) }
            }
            activeLoudnessDb = loudnessDb
            activePlayer.setMediaSource(buildStreamSource(track, fmt))
            if (resumeMs > 1000L) activePlayer.seekTo(resumeMs)
            activePlayer.playbackParameters = PlaybackParameters(prefs.playbackSpeed.toFloat())
            activePlayer.prepare()
            activePlayer.playWhenReady = true
            _state.update {
                it.copy(
                    streamMeta = StreamMeta(
                        requestedQuality = requested,
                        effectiveQuality = effective,
                        codec = fmt.codec,
                        kbps = fmt.kbps,
                        sampleRate = fmt.sampleRate,
                        networkLabel = if (isDiskCached) StreamMeta.CACHE_LABEL else if (isCell) "Cellulaire" else "Wi-Fi",
                        bitDepth = fmt.bitDepth
                    )
                )
            }
            applyVolume(loudnessDb)
            syncEqualizer()

            // Weak-network fast fallback (> 850 ms stall on uncached high-bitrate stream)
            fallbackJob?.cancel()
            if (!forceNormalQuality && resolved != null && !isDiskCached && fmt.kbps > 150) {
                val fallbackFmt = ZsoundAudioExtractor.pickFastFallbackFormat(resolved, fmt.itag)
                if (fallbackFmt != null) {
                    fallbackJob = scope.launch {
                        delay(850)
                        if (_state.value.current?.id == track.id &&
                            activePlayer.playbackState != Player.STATE_READY &&
                            _state.value.isPlaying
                        ) {
                            val posMs = runCatching { activePlayer.currentPosition.coerceAtLeast(0L) }.getOrDefault(resumeMs)
                            AudioDiskCache.rememberFormat(track.id, fallbackFmt, AudioQuality.NORMAL, loudnessDb)
                            activePlayer.setMediaSource(buildStreamSource(track, fallbackFmt))
                            if (posMs > 1000L) activePlayer.seekTo(posMs)
                            activePlayer.prepare()
                            activePlayer.playWhenReady = true
                            _state.update {
                                it.copy(
                                    streamMeta = StreamMeta(
                                        requestedQuality = requested,
                                        effectiveQuality = AudioQuality.NORMAL,
                                        codec = fallbackFmt.codec,
                                        kbps = fallbackFmt.kbps,
                                        sampleRate = fallbackFmt.sampleRate,
                                        networkLabel = (if (isCell) "Cellulaire" else "Wi-Fi") + " · Rapide",
                                        bitDepth = fallbackFmt.bitDepth
                                    )
                                )
                            }
                            // Let the lighter stream start before the full-quality download competes for bandwidth.
                            delay(8_000)
                            if (!isCell) AudioDiskCache.precache(track.id, fmt, effective, loudnessDb, wholeFile = true)
                        }
                    }
                }
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            if (_state.value.current?.id == track.id) {
                if (err is java.io.IOException || !isOnline()) {
                    scheduleRetry(track)
                    return
                }
                _state.update { it.copy(isLoading = false, isBuffering = false, isPlaying = false) }
                showToast(err.message ?: "Flux audio indisponible")
            }
        }
    }

    /** Best cached file for this quality, or whatever is cached when the network is not available. */
    private fun usableCached(trackId: String, requested: AudioQuality, isCell: Boolean): CachedFormat? {
        val hit = AudioDiskCache.fullyCached(trackId) ?: return null
        val wanted = if (requested == AudioQuality.AUTO) {
            if (isCell) AudioQuality.NORMAL else AudioQuality.ZS
        } else requested
        return hit.takeIf { it.quality >= wanted || library.prefs.value.offlineMode || !isOnline() }
    }

    private fun buildLocalSource(track: Track, uri: String, artworkUri: Uri?): MediaSource =
        DefaultMediaSourceFactory(DefaultDataSource.Factory(context))
            .createMediaSource(buildMediaItem(track, uri, track.id, artworkUri))

    private fun buildStreamSource(track: Track, format: AudioFormat, writeToCache: Boolean = true): MediaSource =
        DefaultMediaSourceFactory(AudioDiskCache.buildDataSourceFactory(format.userAgent, writeToCache))
            .createMediaSource(buildMediaItem(track, format.url, AudioDiskCache.cacheKey(track.id, format)))

    private fun buildMediaItem(track: Track, url: String, cacheKey: String, artworkUriOverride: Uri? = null): MediaItem {
        val artUri = artworkUriOverride ?: track.thumbnail.takeIf { it.isNotEmpty() }?.let(Uri::parse)
        val meta = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artistLine)
            .setAlbumTitle(track.album.ifEmpty { _state.value.source?.title ?: "Zsound" })
            .setArtworkUri(artUri)
            .build()
        return MediaItem.Builder()
            .setMediaId(track.id)
            .setCustomCacheKey(cacheKey)
            .setUri(url)
            .setMediaMetadata(meta)
            .build()
    }

    fun togglePlayPause() {
        val cur = _state.value.current ?: return
        val play = !_state.value.isPlaying
        if (play && (activePlayer.mediaItemCount == 0 || activePlayer.playbackState == Player.STATE_IDLE)) {
            playAt(_state.value.index, autoplay = true, resumeMs = (_clock.value.currentTimeSec * 1000).toLong())
            return
        }
        _state.update { it.copy(isPlaying = play, isLoading = play && it.isLoading, isBuffering = play && it.isBuffering) }
        activePlayer.playWhenReady = play
        if (!play) {
            loadJob?.cancel()
            fallbackJob?.cancel()
            resetRetry()
            cancelCrossfade()
            commitListen()
        }
        saveSession()
    }

    fun next(manual: Boolean = true) {
        if (isCrossfading) {
            finishCrossfade()
        }
        val s = _state.value
        val cur = s.current
        if (manual && cur != null && (s.isPlaying || listenedSeconds > 0) && _clock.value.currentTimeSec < 30.0) {
            library.recordEarlySkip(cur)
        }
        val targetIdx = when {
            s.queue.indices.contains(s.index + 1) -> s.index + 1
            s.repeatMode == RepeatMode.ALL && s.queue.isNotEmpty() -> 0
            else -> null
        }
        when {
            targetIdx != null -> {
                if (standbyReady && standbyIndex == targetIdx && standbyTrack?.id == s.queue[targetIdx].id) {
                    promoteStandbyInstant()
                } else {
                    playAt(targetIdx, direction = 1)
                }
            }
            library.prefs.value.autoplay && !library.prefs.value.offlineMode && s.repeatMode == RepeatMode.OFF && cur != null -> {
                scope.launch {
                    val lib = library.library.value
                    val added = YouTubeClient.buildMix(cur, lib.recommendationState, lib.likes, lib.playLog, lib.dislikedTrackIds.toSet(), 25)
                    val existing = _state.value.queue.map { it.id }.toSet()
                    val fresh = added.filterNot { existing.contains(it.id) }
                    if (fresh.isNotEmpty()) {
                        val nextIdx = _state.value.queue.size
                        _state.update { it.copy(queue = it.queue + fresh) }
                        playAt(nextIdx, direction = 1)
                    } else {
                        _state.update { it.copy(isPlaying = false, isBuffering = false) }
                        activePlayer.playWhenReady = false
                    }
                }
            }
            else -> {
                _state.update { it.copy(isPlaying = false, isBuffering = false) }
                activePlayer.playWhenReady = false
                seekTo(0.0)
            }
        }
    }

    fun previous() {
        val s = _state.value
        if (_clock.value.currentTimeSec > 3.0 || s.index <= 0) seekTo(0.0) else playAt(s.index - 1, direction = -1)
    }

    fun seekTo(seconds: Double) {
        cancelCrossfade()
        val ms = max(0L, (seconds * 1000.0).toLong())
        activePlayer.seekTo(ms)
        _clock.update { it.copy(currentTimeSec = max(0.0, seconds)) }
    }

    fun toggleShuffle() {
        val cur = _state.value.current
        val next = !_state.value.shuffle
        library.updatePrefs { it.copy(shuffle = next) }
        if (cur == null) {
            _state.update { it.copy(shuffle = next) }
            return
        }
        val q = _state.value.queue
        val idx = _state.value.index
        if (next) {
            originalOrder = q
            // Tracks added by hand stay first; only the rest is shuffled.
            val (manual, rest) = _state.value.upcomingSplit()
            _state.update { it.copy(shuffle = true, queue = q.take(idx + 1) + manual + rest.shuffled()) }
        } else {
            val orig = originalOrder ?: q
            originalOrder = null
            val newIdx = orig.indexOfFirst { it.id == cur.id }.coerceAtLeast(0)
            _state.update { it.copy(shuffle = false, queue = orig, index = newIdx) }
        }
        showToast(if (next) "Lecture aléatoire activée" else "Lecture aléatoire désactivée")
    }

    fun cycleRepeat() {
        val next = _state.value.repeatMode.next
        library.updatePrefs { it.copy(repeatMode = next) }
        _state.update { it.copy(repeatMode = next) }
        showToast(next.toastFR)
    }

    fun playNext(track: Track) {
        val s = _state.value
        if (s.current == null) {
            playList(listOf(track), source = PlaySource(track.title, app.zsound.android.model.CollectionKind.SHELF))
            return
        }
        val mutable = s.queue.toMutableList()
        mutable.add((s.index + 1).coerceAtMost(mutable.size), track)
        _state.update { it.copy(queue = mutable, manualIds = it.manualIds + track.id) }
        if (!isCrossfading) cancelCrossfade()
        triggerProactivePreload()
        showToast("Sera lu ensuite")
    }

    fun addToQueue(track: Track) {
        val s = _state.value
        if (s.current == null) {
            playList(listOf(track), source = PlaySource(track.title, app.zsound.android.model.CollectionKind.SHELF))
            return
        }
        // After the other tracks added by hand, before the rest of the playlist.
        val insertAt = (s.index + 1 + s.upcomingSplit().first.size).coerceAtMost(s.queue.size)
        val mutable = s.queue.toMutableList()
        mutable.add(insertAt, track)
        _state.update { it.copy(queue = mutable, manualIds = it.manualIds + track.id) }
        if (insertAt == s.index + 1) {
            if (!isCrossfading) cancelCrossfade()
            triggerProactivePreload()
        }
        showToast("Ajouté à la file d'attente")
    }

    /** Drag & drop inside one section of the queue sheet (added by hand, or "À suivre"). */
    fun moveUpcoming(manual: Boolean, from: Int, to: Int) {
        if (from == to) return
        val s = _state.value
        val (m, n) = s.upcomingSplit()
        val newM = if (manual) m.movedTo(from, to) else m
        val newN = if (manual) n else n.movedTo(from, to)
        _state.update { it.copy(queue = s.queue.take(s.index + 1) + newM + newN) }
        if (!isCrossfading) cancelCrossfade()
        triggerProactivePreload()
    }

    /** Removes one row of the queue sheet, by its position in its section; the current track keeps playing. */
    fun removeUpcoming(manual: Boolean, offset: Int) {
        val s = _state.value
        val (m, n) = s.upcomingSplit()
        val removed = (if (manual) m else n).getOrNull(offset) ?: return
        val newM = if (manual) m.filterIndexed { i, _ -> i != offset } else m
        val newN = if (manual) n else n.filterIndexed { i, _ -> i != offset }
        _state.update {
            it.copy(
                queue = s.queue.take(s.index + 1) + newM + newN,
                manualIds = if (manual) it.manualIds - removed.id else it.manualIds
            )
        }
        if (offset == 0 && (manual || m.isEmpty()) && !isCrossfading) cancelCrossfade()
        triggerProactivePreload()
    }

    /** "Tout effacer": empties everything after the current track, which keeps playing. */
    fun clearUpcoming() {
        val s = _state.value
        if (s.index + 1 >= s.queue.size) return
        if (!isCrossfading) cancelCrossfade()
        _state.update { it.copy(queue = s.queue.take(s.index + 1), manualIds = emptySet()) }
        showToast("File d'attente vidée")
    }

    fun setCrossfadeSeconds(sec: Double) {
        library.updatePrefs { it.copy(crossfadeSeconds = sec) }
        if (sec > 0.0 && _state.value.isPlaying) {
            triggerProactivePreload()
        }
    }

    fun prewarmTracks(tracks: List<Track>, limit: Int = 3) {
        if (library.prefs.value.offlineMode) return
        val picks = tracks.filter { prewarmedIds.add(it.id) && !streamCache.containsKey(it.id) }.take(limit)
        if (prewarmedIds.size > 140) prewarmedIds.clear()
        if (picks.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            val imageLoader = Coil.imageLoader(context)
            for (t in picks) {
                if (offline.getLocalAudioFile(t.id) != null) continue
                runCatching { resolveCached(t) }
                val thumb = sizedThumb(t.thumbnail, 544)
                if (thumb.isNotEmpty()) {
                    imageLoader.enqueue(ImageRequest.Builder(context).data(thumb).build())
                }
            }
        }
    }

    fun prewarmTouchDown(track: Track) {
        if (library.prefs.value.offlineMode) return
        if (offline.getLocalAudioFile(track.id) != null) return
        if (!prewarmedIds.add(track.id) && streamCache.containsKey(track.id)) return
        scope.launch(Dispatchers.IO) {
            runCatching { resolveCached(track) }
            val thumb = sizedThumb(track.thumbnail, 800)
            if (thumb.isNotEmpty()) {
                Coil.imageLoader(context).enqueue(ImageRequest.Builder(context).data(thumb).build())
            }
        }
    }

    fun trimMemory() {
        AudioDiskCache.cancelBackgroundPrefetches()
        prewarmedIds.clear()
        streamCache.clear()
    }

    fun clearStreamCache() {
        streamCache.clear()
        prewarmedIds.clear()
        ZsoundAudioExtractor.clearCache()
        AudioDiskCache.clearAll()
    }

    fun setNormalizeVolume(on: Boolean) {
        library.updatePrefs { it.copy(normalizeVolume = on) }
        applyVolume(activeLoudnessDb)
        applyBoost(standbyPlayer, if (isCrossfading) outgoingLoudnessDb else standbyLoudnessDb)
    }

    /** [minutes] null turns the timer off. */
    fun setSleepTimer(minutes: Int?) {
        sleepJob?.cancel()
        _state.update {
            it.copy(sleepTimerEndMs = minutes?.let { m -> System.currentTimeMillis() + m * 60_000L }, sleepAtEndOfTrack = false)
        }
        if (minutes == null) return
        sleepJob = scope.launch {
            delay(minutes * 60_000L)
            _state.update { it.copy(sleepTimerEndMs = null) }
            if (_state.value.isPlaying) togglePlayPause()
        }
    }

    fun sleepAtEndOfTrack() {
        sleepJob?.cancel()
        _state.update { it.copy(sleepTimerEndMs = null, sleepAtEndOfTrack = true) }
    }

    fun setPlaybackSpeed(speed: Double) {
        library.updatePrefs { it.copy(playbackSpeed = speed) }
        activePlayer.playbackParameters = PlaybackParameters(speed.toFloat())
    }

    fun showToast(msg: String) {
        toastJob?.cancel()
        _state.update { it.copy(toastMessage = msg) }
        toastJob = scope.launch {
            delay(2400)
            _state.update { it.copy(toastMessage = null) }
        }
    }

    private fun handleTrackEnded() {
        if (isCrossfading) {
            finishCrossfade()
        }
        if (_state.value.sleepAtEndOfTrack) {
            commitListen()
            activePlayer.playWhenReady = false
            seekTo(0.0)
            _state.update { it.copy(isPlaying = false, isLoading = false, isBuffering = false, sleepAtEndOfTrack = false) }
            return
        }
        if (_state.value.repeatMode == RepeatMode.ONE) {
            commitListen()
            listenedTrack = _state.value.current
            listenedSeconds = 0
            activePlayer.seekTo(0)
            activePlayer.playWhenReady = true
            return
        }
        next(manual = false)
    }

    private fun checkCrossfadeWindow(posSec: Double, durSec: Double) {
        val cf = effectiveCrossfadeSeconds()
        val s = _state.value
        if (cf <= 0 || !s.isPlaying || s.sleepAtEndOfTrack || s.repeatMode == RepeatMode.ONE || durSec <= cf + 3.0) return
        val remaining = max(0.0, durSec - posSec)
        val nextIdx = when {
            s.queue.indices.contains(s.index + 1) -> s.index + 1
            s.repeatMode == RepeatMode.ALL && s.queue.isNotEmpty() && s.index != 0 -> 0
            else -> null
        } ?: return

        if (!isCrossfading && remaining <= cf + 14.0 && standbyIndex != nextIdx) {
            prepareStandby(nextIdx)
        }
        if (!isCrossfading && remaining <= cf && remaining > 0.25 && standbyIndex == nextIdx && standbyReady) {
            beginCrossfade(min(cf, remaining))
        }
    }

    private fun prepareStandby(nextIdx: Int) {
        val q = _state.value.queue
        if (nextIdx !in q.indices) return
        standbyJob?.cancel()
        standbyIndex = nextIdx
        standbyTrack = q[nextIdx]
        standbyReady = false
        val nextTrack = q[nextIdx]
        standbyJob = scope.launch {
            runCatching {
                val prefs = library.prefs.value
                val localFile = offline.getLocalAudioFile(nextTrack.id)?.takeIf { it.exists() && it.length() > 1024L }
                if (localFile != null) {
                    val entry = offline.getEntry(nextTrack.id)
                    val q = entry?.quality ?: prefs.downloadQuality
                    standbyLoudnessDb = null
                    standbyAuthoritativeDuration = resolveDuration(nextTrack.seconds, null, null).takeIf { it > 0 }
                    standbyStreamMeta = StreamMeta(q, q, entry?.codec ?: "AAC", entry?.kbps ?: 256, entry?.sampleRate ?: 44100, "Hors-ligne", entry?.bitDepth)
                    standbyPlayer.volume = 0f
                    applyBoost(standbyPlayer, null)
                    val coverUri = offline.getLocalCoverFile(nextTrack.id)?.let(Uri::fromFile)
                    standbyPlayer.setMediaSource(buildLocalSource(nextTrack, Uri.fromFile(localFile).toString(), coverUri))
                    standbyPlayer.prepare()
                    return@launch
                }
                val isCell = isCellular()
                val req = if (isCell) prefs.cellularQuality else prefs.wifiQuality
                val cached = usableCached(nextTrack.id, req, isCell)
                if (prefs.offlineMode && cached == null) {
                    standbyIndex = null
                    standbyTrack = null
                    return@launch
                }

                val resolved = if (cached == null) resolveCached(nextTrack) else null
                if (standbyIndex != nextIdx || standbyTrack?.id != nextTrack.id) return@launch
                val (fmt, eff) = cached?.let { it.toAudioFormat() to it.quality }
                    ?: resolved?.let { YouTubeClient.pickFormat(it, req, isCell) }
                    ?: return@launch
                val label = if (cached != null) StreamMeta.CACHE_LABEL else if (isCell) "Cellulaire" else "Wi-Fi"
                standbyLoudnessDb = if (cached != null) cached.loudnessDb else resolved?.loudnessDb
                standbyAuthoritativeDuration = resolveDuration(nextTrack.seconds, fmt.durationSeconds ?: resolved?.durationSeconds, null).takeIf { it > 0 }
                standbyStreamMeta = StreamMeta(req, eff, fmt.codec, fmt.kbps, fmt.sampleRate, label, fmt.bitDepth)
                standbyPlayer.volume = 0f
                applyBoost(standbyPlayer, standbyLoudnessDb)
                standbyPlayer.setMediaSource(buildStreamSource(nextTrack, fmt, writeToCache = false))
                standbyPlayer.prepare()
            }
        }
    }

    /** From 25 % of the current track: stores the next tracks entirely (two on Wi-Fi, one on cellular). */
    private fun prefetchUpcoming() {
        val s = _state.value
        val prefs = library.prefs.value
        if (s.current == null || prefetchedForTrackId == s.current.id || prefs.offlineMode || !isOnline()) return
        prefetchedForTrackId = s.current.id
        val isCell = isCellular()
        val requested = if (isCell) prefs.cellularQuality else prefs.wifiQuality
        // A track promoted from the standby player was read without being written to the cache.
        val first = if (activeFromStandby) s.index else s.index + 1
        for (track in s.queue.subList(first.coerceAtMost(s.queue.size), (s.index + if (isCell) 2 else 3).coerceAtMost(s.queue.size))) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    if (offline.getLocalAudioFile(track.id) != null || usableCached(track.id, requested, isCell) != null) return@launch
                    val resolved = resolveCached(track)
                    val (fmt, quality) = YouTubeClient.pickFormat(resolved, requested, isCell) ?: return@launch
                    AudioDiskCache.precache(track.id, fmt, quality, resolved.loudnessDb, wholeFile = true)
                }
            }
        }
    }

    private fun triggerProactivePreload() {
        if (isCrossfading) return
        val s = _state.value
        val q = s.queue
        val nextIdx = when {
            q.indices.contains(s.index + 1) -> s.index + 1
            s.repeatMode == RepeatMode.ALL && q.isNotEmpty() && s.index != 0 -> 0
            else -> null
        }
        if (nextIdx != null && standbyIndex != nextIdx) {
            prepareStandby(nextIdx)
        }
        if (library.prefs.value.offlineMode) return
        val imageLoader = Coil.imageLoader(context)
        if (s.index > 0 && q.indices.contains(s.index - 1)) {
            val prevTrack = q[s.index - 1]
            val prevThumb = sizedThumb(prevTrack.thumbnail, 800)
            if (prevThumb.isNotEmpty()) {
                imageLoader.enqueue(ImageRequest.Builder(context).data(prevThumb).build())
            }
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val res = resolveCached(prevTrack)
                    val (fmt, eff) = YouTubeClient.pickFormat(res, library.prefs.value.wifiQuality, isCellular()) ?: return@launch
                    if (!isCellular()) {
                        AudioDiskCache.precache(prevTrack.id, fmt, eff, res.loudnessDb, wholeFile = false)
                    }
                }
            }
        }
        for (offset in 1..3) {
            val idx = s.index + offset
            if (idx !in q.indices) break
            val t = q[idx]
            val thumb = sizedThumb(t.thumbnail, 800)
            if (thumb.isNotEmpty()) {
                imageLoader.enqueue(ImageRequest.Builder(context).data(thumb).build())
            }
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val res = resolveCached(t)
                    if (offset <= 2 && !isCellular()) {
                        val (fmt, eff) = YouTubeClient.pickFormat(res, library.prefs.value.wifiQuality, isCellular()) ?: return@launch
                        AudioDiskCache.precache(t.id, fmt, eff, res.loudnessDb, wholeFile = false)
                    }
                }
            }
        }
    }

    private fun beginCrossfade(durSec: Double) {
        val nextIdx = standbyIndex
        val nextTrack = standbyTrack
        if (isCrossfading || nextIdx == null || nextTrack == null || nextIdx !in _state.value.queue.indices) return

        // Switch UI, scrubber & MediaSession immediately to the incoming track (Spotify-style UX)
        isCrossfading = true
        fallbackJob?.cancel()
        resetRetry()
        activeFromStandby = true
        outgoingStartVolume = activePlayer.volume.coerceAtLeast(0.05f)
        commitListen()
        activePlayer.removeListener(activeListener)
        standbyPlayer.removeListener(standbyListener)

        standbyPlayer.volume = 0f
        standbyPlayer.playbackParameters = PlaybackParameters(library.prefs.value.playbackSpeed.toFloat())
        standbyPlayer.playWhenReady = true

        val outgoingPlayer = activePlayer
        activePlayer = standbyPlayer
        standbyPlayer = outgoingPlayer
        activePlayer.addListener(activeListener)
        standbyPlayer.addListener(standbyListener)
        onSessionPlayerChanged?.invoke(activePlayer)
        syncEqualizer()

        outgoingLoudnessDb = activeLoudnessDb
        activeLoudnessDb = standbyLoudnessDb
        activeAuthoritativeDuration = standbyAuthoritativeDuration

        listenedTrack = nextTrack
        listenedSeconds = 0
        lastWholeSecond = -1
        _clock.value = PlaybackClockState(
            currentTimeSec = max(0.0, activePlayer.currentPosition / 1000.0),
            durationSec = activeAuthoritativeDuration ?: nextTrack.seconds.toDouble()
        )
        _state.update {
            it.copy(
                index = nextIdx,
                current = nextTrack,
                manualIds = prunedManualIds(it.queue, nextIdx, it.manualIds),
                streamMeta = standbyStreamMeta,
                isPlaying = true,
                isLoading = false,
                isBuffering = false,
                trackSlideDirection = 1
            )
        }
        standbyIndex = null
        standbyTrack = null
        standbyReady = false
        standbyLoudnessDb = null
        standbyAuthoritativeDuration = null
        standbyStreamMeta = null
        library.recordTrackPlay(nextTrack)
        saveSession()

        val startMs = System.currentTimeMillis()
        val fadeMs = max(500L, (durSec * 1000.0).toLong())
        crossfadeJob?.cancel()
        crossfadeJob = scope.launch {
            while (isCrossfading) {
                val t = ((System.currentTimeMillis() - startMs).toDouble() / fadeMs).coerceIn(0.0, 1.0)
                val angle = t * PI / 2.0
                // standbyPlayer = outgoing track (fade-out), activePlayer = incoming track (fade-in)
                standbyPlayer.volume = (cos(angle).toFloat()) * outgoingStartVolume
                activePlayer.volume = (sin(angle).toFloat()) * gainFor(activeLoudnessDb)
                if (t >= 1.0) {
                    finishCrossfade()
                    break
                }
                delay(25)
            }
        }
    }

    private fun finishCrossfade() {
        crossfadeJob?.cancel()
        isCrossfading = false
        outgoingLoudnessDb = null
        standbyPlayer.pause()
        standbyPlayer.clearMediaItems()
        activePlayer.volume = gainFor(activeLoudnessDb)
        triggerProactivePreload()
    }

    private fun promoteStandbyInstant() {
        val nextIdx = standbyIndex ?: return
        val nextTrack = standbyTrack ?: return
        if (nextIdx !in _state.value.queue.indices) return
        loadJob?.cancel()
        fallbackJob?.cancel()
        resetRetry()
        activeFromStandby = true
        commitListen()
        activePlayer.removeListener(activeListener)
        standbyPlayer.removeListener(standbyListener)
        activePlayer.pause()
        activePlayer.clearMediaItems()

        val oldActive = activePlayer
        activePlayer = standbyPlayer
        standbyPlayer = oldActive
        activePlayer.addListener(activeListener)
        standbyPlayer.addListener(standbyListener)
        onSessionPlayerChanged?.invoke(activePlayer)
        syncEqualizer()

        activeLoudnessDb = standbyLoudnessDb
        activeAuthoritativeDuration = standbyAuthoritativeDuration
        activePlayer.volume = gainFor(activeLoudnessDb)
        activePlayer.playbackParameters = PlaybackParameters(library.prefs.value.playbackSpeed.toFloat())
        activePlayer.playWhenReady = true

        listenedTrack = nextTrack
        listenedSeconds = 0
        lastWholeSecond = -1
        _clock.value = PlaybackClockState(
            currentTimeSec = 0.0,
            durationSec = activeAuthoritativeDuration ?: nextTrack.seconds.toDouble()
        )
        _state.update {
            it.copy(
                index = nextIdx,
                current = nextTrack,
                manualIds = prunedManualIds(it.queue, nextIdx, it.manualIds),
                streamMeta = standbyStreamMeta,
                isPlaying = true,
                isLoading = false,
                isBuffering = false,
                trackSlideDirection = 1
            )
        }
        standbyIndex = null
        standbyTrack = null
        standbyReady = false
        standbyLoudnessDb = null
        standbyAuthoritativeDuration = null
        standbyStreamMeta = null
        library.recordTrackPlay(nextTrack)
        saveSession()
        triggerProactivePreload()
    }

    private fun cancelCrossfade() {
        crossfadeJob?.cancel()
        standbyJob?.cancel()
        standbyPlayer.pause()
        standbyPlayer.clearMediaItems()
        standbyIndex = null
        standbyTrack = null
        standbyReady = false
        standbyLoudnessDb = null
        standbyAuthoritativeDuration = null
        standbyStreamMeta = null
        outgoingLoudnessDb = null
        isCrossfading = false
        applyVolume(activeLoudnessDb)
    }

    private fun gainFor(loudnessDb: Double?): Float {
        if (library.prefs.value.normalizeVolume && loudnessDb != null && loudnessDb > 0) {
            return min(1.0f, max(0.25f, 10.0.pow(-loudnessDb / 20.0).toFloat()))
        }
        return 1.0f
    }

    private fun applyVolume(loudnessDb: Double?) {
        if (!isCrossfading) activePlayer.volume = gainFor(loudnessDb)
        applyBoost(activePlayer, loudnessDb)
    }

    /** Quiet tracks are raised in the float processor (volume cannot exceed 1), loud ones are lowered by [gainFor]. */
    private fun applyBoost(player: ExoPlayer, loudnessDb: Double?) {
        processors[player]?.boost = if (library.prefs.value.normalizeVolume) {
            max(1.0f, ZsQualityDspMath.lufsNormalizationGain(loudnessDb))
        } else 1.0f
    }

    private suspend fun resolveCached(track: Track): ResolvedStream {
        val now = System.currentTimeMillis()
        streamCache[track.id]?.takeIf { it.expiresAtMs > now }?.let { return it }
        val (res, upgraded) = ZsoundAudioExtractor.resolve(track)
        if (upgraded) {
            upgradedStudioIds.add(track.id)
        }
        if (streamCache.size > 160) streamCache.clear()
        streamCache[track.id] = res
        return res
    }

    private suspend fun resolveCached(videoId: String): ResolvedStream {
        val now = System.currentTimeMillis()
        streamCache[videoId]?.takeIf { it.expiresAtMs > now }?.let { return it }
        val res = ZsoundAudioExtractor.resolve(videoId)
        if (streamCache.size > 160) streamCache.clear()
        streamCache[videoId] = res
        return res
    }

    private fun commitListen() {
        listenedTrack?.takeIf { listenedSeconds >= 1 }?.let { library.recordListen(it, listenedSeconds) }
        listenedTrack = _state.value.current
        listenedSeconds = 0
    }

    private fun saveSession() {
        val s = _state.value
        if (s.queue.isEmpty() || s.index !in s.queue.indices) return
        library.saveSession(SavedSession(s.queue.take(150), s.index.coerceAtMost(149), (_clock.value.currentTimeSec * 1000).toLong(), s.source))
    }

    private fun restoreSession() {
        val saved = library.loadSession() ?: return
        if (saved.index !in saved.queue.indices) return
        val cur = saved.queue[saved.index]
        _clock.value = PlaybackClockState(
            currentTimeSec = saved.timeSecondsCompat(),
            durationSec = cur.seconds.toDouble()
        )
        _state.update {
            it.copy(
                queue = saved.queue,
                index = saved.index,
                current = cur,
                source = saved.source
            )
        }
        val toWarm = buildList {
            add(cur)
            saved.queue.getOrNull(saved.index + 1)?.let(::add)
        }
        prewarmTracks(toWarm, limit = 2)
    }

    private fun SavedSession.timeSecondsCompat(): Double = positionMs / 1000.0

    private fun isOnline(): Boolean =
        connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

    private fun isCellular(): Boolean {
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }
}
