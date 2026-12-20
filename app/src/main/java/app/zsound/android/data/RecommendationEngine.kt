package app.zsound.android.data

import app.zsound.android.model.ArtistParser
import app.zsound.android.model.PlayRecord
import app.zsound.android.model.RecommendationState
import app.zsound.android.model.Track
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

object RecommendationEngine {
    const val LIKE_WEIGHT = 3.0
    const val FULL_LISTEN_WEIGHT = 2.0
    const val EARLY_SKIP_WEIGHT = -2.0
    const val HALF_LIFE_DAYS = 21.0
    private const val LN2 = 0.6931471805599453
    private const val DAY_MS = 86_400_000.0

    fun primaryArtist(track: Track): String {
        val raw = ArtistParser.splitArtistNames(track.artist).firstOrNull() ?: track.artist
        return raw.trim().lowercase()
    }

    fun primaryArtistDisplay(track: Track): String {
        return ArtistParser.splitArtistNames(track.artist).firstOrNull() ?: track.artist.trim()
    }

    fun allArtists(track: Track): List<String> {
        return ArtistParser.splitArtistNames(track.artist)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf(track.artist.trim().lowercase()).filter { it.isNotEmpty() } }
    }

    fun recencyFactor(sinceMs: Long, nowMs: Long = System.currentTimeMillis()): Double {
        val ageDays = max(0.0, (nowMs - sinceMs).toDouble() / DAY_MS)
        return max(0.15, exp(-LN2 * ageDays / HALF_LIFE_DAYS))
    }

    private fun decayedValue(raw: Double, updatedAtMs: Long?, nowMs: Long): Double {
        if (updatedAtMs == null) return raw
        return raw * recencyFactor(updatedAtMs, nowMs)
    }

    fun recordLike(
        track: Track,
        liked: Boolean,
        state: RecommendationState,
        mood: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): RecommendationState {
        val artistScores = state.artistScores.toMutableMap()
        val moodScores = state.moodScores.toMutableMap()
        val trackScores = state.trackScores.toMutableMap()
        val updated = state.lastUpdatedMs.toMutableMap()

        val primaryDelta = if (liked) LIKE_WEIGHT else -(LIKE_WEIGHT * 0.5)
        val featDelta = if (liked) 1.8 else -0.9
        val artists = allArtists(track)
        artists.firstOrNull()?.let { primary ->
            val base = decayedValue(artistScores[primary] ?: 0.0, updated[primary], nowMs)
            artistScores[primary] = min(80.0, max(-40.0, base + primaryDelta))
            updated[primary] = nowMs
        }
        for (feat in artists.drop(1)) {
            val base = decayedValue(artistScores[feat] ?: 0.0, updated[feat], nowMs)
            artistScores[feat] = min(80.0, max(-40.0, base + featDelta))
            updated[feat] = nowMs
        }
        val baseTrack = decayedValue(trackScores[track.id] ?: 0.0, updated["t:${track.id}"], nowMs)
        trackScores[track.id] = min(40.0, max(-20.0, baseTrack + primaryDelta))
        updated["t:${track.id}"] = nowMs

        if (!mood.isNullOrBlank()) {
            val mk = mood.trim().lowercase()
            val bm = decayedValue(moodScores[mk] ?: 0.0, updated["m:$mk"], nowMs)
            moodScores[mk] = min(80.0, max(-40.0, bm + if (liked) 2.0 else -1.0))
            updated["m:$mk"] = nowMs
        }

        return state.copy(
            artistScores = artistScores,
            moodScores = moodScores,
            trackScores = trackScores,
            lastUpdatedMs = updated
        )
    }

    fun recordFullListen(
        track: Track,
        state: RecommendationState,
        mood: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): RecommendationState {
        val artistScores = state.artistScores.toMutableMap()
        val moodScores = state.moodScores.toMutableMap()
        val trackScores = state.trackScores.toMutableMap()
        val updated = state.lastUpdatedMs.toMutableMap()

        val artists = allArtists(track)
        artists.firstOrNull()?.let { primary ->
            val base = decayedValue(artistScores[primary] ?: 0.0, updated[primary], nowMs)
            artistScores[primary] = min(80.0, max(-40.0, base + FULL_LISTEN_WEIGHT))
            updated[primary] = nowMs
        }
        for (feat in artists.drop(1)) {
            val base = decayedValue(artistScores[feat] ?: 0.0, updated[feat], nowMs)
            artistScores[feat] = min(80.0, max(-40.0, base + 1.2))
            updated[feat] = nowMs
        }
        val baseTrack = decayedValue(trackScores[track.id] ?: 0.0, updated["t:${track.id}"], nowMs)
        trackScores[track.id] = min(40.0, max(-20.0, baseTrack + FULL_LISTEN_WEIGHT))
        updated["t:${track.id}"] = nowMs

        if (!mood.isNullOrBlank()) {
            val mk = mood.trim().lowercase()
            val bm = decayedValue(moodScores[mk] ?: 0.0, updated["m:$mk"], nowMs)
            moodScores[mk] = min(80.0, max(-40.0, bm + 1.2))
            updated["m:$mk"] = nowMs
        }

        val recents = (listOf(track.id) + state.recentTrackIds.filter { it != track.id }).take(40)
        return state.copy(
            artistScores = artistScores,
            moodScores = moodScores,
            trackScores = trackScores,
            lastUpdatedMs = updated,
            recentTrackIds = recents
        )
    }

    fun recordEarlySkip(
        track: Track,
        state: RecommendationState,
        mood: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): RecommendationState {
        val artistScores = state.artistScores.toMutableMap()
        val moodScores = state.moodScores.toMutableMap()
        val trackScores = state.trackScores.toMutableMap()
        val updated = state.lastUpdatedMs.toMutableMap()

        val primary = primaryArtist(track)
        if (primary.isNotEmpty()) {
            val base = decayedValue(artistScores[primary] ?: 0.0, updated[primary], nowMs)
            artistScores[primary] = min(80.0, max(-40.0, base + EARLY_SKIP_WEIGHT))
            updated[primary] = nowMs
        }
        val baseTrack = decayedValue(trackScores[track.id] ?: 0.0, updated["t:${track.id}"], nowMs)
        trackScores[track.id] = min(40.0, max(-20.0, baseTrack + EARLY_SKIP_WEIGHT))
        updated["t:${track.id}"] = nowMs

        if (!mood.isNullOrBlank()) {
            val mk = mood.trim().lowercase()
            val bm = decayedValue(moodScores[mk] ?: 0.0, updated["m:$mk"], nowMs)
            moodScores[mk] = min(80.0, max(-40.0, bm - 1.0))
            updated["m:$mk"] = nowMs
        }

        return state.copy(
            artistScores = artistScores,
            moodScores = moodScores,
            trackScores = trackScores,
            lastUpdatedMs = updated
        )
    }

    fun normalizeKey(raw: String): String = raw.trim().lowercase()

    fun topRecommendedArtists(
        state: RecommendationState,
        limit: Int = 5,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        return state.artistScores.keys
            .map { it to effectiveArtistScore(it, state, nowMs) }
            .filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    fun effectiveArtistScore(
        artistKey: String,
        state: RecommendationState,
        nowMs: Long = System.currentTimeMillis()
    ): Double {
        val raw = state.artistScores[artistKey] ?: return 0.0
        return decayedValue(raw, state.lastUpdatedMs[artistKey], nowMs)
    }

    fun scoreTrack(
        track: Track,
        state: RecommendationState,
        likedIds: Set<String>,
        nowMs: Long = System.currentTimeMillis()
    ): Double {
        val artists = allArtists(track)
        val primary = artists.firstOrNull().orEmpty()
        val artistScore = effectiveArtistScore(primary, state, nowMs)
        val featBonus = artists.drop(1).sumOf { 0.35 * effectiveArtistScore(it, state, nowMs) }
        val rawTrack = state.trackScores[track.id] ?: 0.0
        val trackScore = if (rawTrack != 0.0) decayedValue(rawTrack, state.lastUpdatedMs["t:${track.id}"], nowMs) else 0.0
        val likedBoost = if (likedIds.contains(track.id)) 1.5 else 0.0
        return artistScore * 0.55 + featBonus + trackScore * 0.65 + likedBoost
    }

    fun buildSmartMix(
        candidates: List<Track>,
        seed: Track?,
        state: RecommendationState,
        likedTracks: List<Track>,
        playLog: List<PlayRecord>,
        dislikedIds: Set<String>,
        sessionPlayedIds: Set<String> = emptySet(),
        limit: Int = 30,
        nowMs: Long = System.currentTimeMillis()
    ): List<Track> {
        if (limit <= 0 || candidates.isEmpty()) return emptyList()
        val likedIds = likedTracks.map { it.id }.toSet()
        val knownArtists = buildSet {
            likedTracks.forEach { add(primaryArtist(it)) }
            playLog.forEach { add(primaryArtist(it.track)) }
            remove("")
        }
        val excluded = state.recentTrackIds.toSet() + sessionPlayedIds + dislikedIds
        val seenIds = mutableSetOf<String>()
        seed?.let { seenIds.add(it.id) }

        val filtered = mutableListOf<Track>()
        for (t in candidates) {
            if (t.id.isEmpty() || !seenIds.add(t.id)) continue
            if (dislikedIds.contains(t.id)) continue
            if (!excluded.contains(t.id)) filtered.add(t)
        }
        if (filtered.size < minOf(6, candidates.size)) {
            for (t in candidates) {
                if (!dislikedIds.contains(t.id) && seenIds.add(t.id)) filtered.add(t)
            }
        }

        val seedArtists = seed?.let { allArtists(it).toSet() } ?: emptySet()
        val familiar = mutableListOf<Track>()
        val discovery = mutableListOf<Track>()
        for (t in filtered) {
            val primary = primaryArtist(t)
            val eff = effectiveArtistScore(primary, state, nowMs)
            val isFamiliar = knownArtists.contains(primary) || eff > 0.5 || seedArtists.contains(primary)
            if (isFamiliar) familiar.add(t) else discovery.add(t)
        }

        familiar.sortByDescending { scoreTrack(it, state, likedIds, nowMs) }
        discovery.sortByDescending { scoreTrack(it, state, likedIds, nowMs) }

        val out = mutableListOf<Track>()
        val used = mutableSetOf<String>()
        var fIdx = 0
        var dIdx = 0
        var step = 0
        var lastArtist = seed?.let { primaryArtist(it) }.orEmpty()

        fun popNext(list: List<Track>, idxRef: IntArray): Track? {
            var i = idxRef[0]
            while (i < list.size && used.contains(list[i].id)) i++
            idxRef[0] = i
            if (i >= list.size) return null
            if (lastArtist.isNotEmpty() && primaryArtist(list[i]) == lastArtist) {
                for (j in i until minOf(list.size, i + 8)) {
                    val alt = list[j]
                    if (!used.contains(alt.id) && primaryArtist(alt) != lastArtist) {
                        used.add(alt.id)
                        return alt
                    }
                }
            }
            val picked = list[i]
            used.add(picked.id)
            idxRef[0] = i + 1
            return picked
        }

        val fRef = intArrayOf(fIdx)
        val dRef = intArrayOf(dIdx)
        while (out.size < limit && (fRef[0] < familiar.size || dRef[0] < discovery.size)) {
            // About 70 % familiar artists and 30 % discoveries (slots 3, 6 and 9 of every 10).
            val preferDiscovery = step % 10 == 3 || step % 10 == 6 || step % 10 == 9
            val chosen = if (preferDiscovery) {
                popNext(discovery, dRef) ?: popNext(familiar, fRef)
            } else {
                popNext(familiar, fRef) ?: popNext(discovery, dRef)
            }
            if (chosen == null) break
            val pa = primaryArtist(chosen)
            if (pa.isNotEmpty() && pa == lastArtist) {
                val backup = if (preferDiscovery) popNext(familiar, fRef) else popNext(discovery, dRef)
                if (backup != null && primaryArtist(backup) != lastArtist) {
                    out.add(backup)
                    lastArtist = primaryArtist(backup)
                }
            }
            out.add(chosen)
            lastArtist = pa
            step++
        }
        return out.take(limit)
    }
}
