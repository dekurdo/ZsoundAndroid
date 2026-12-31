package app.zsound.android.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Serializable
enum class CollectionKind {
    ALBUM,
    PLAYLIST,
    ARTIST,
    MOOD,
    LOCAL,
    LIKED,
    RECENT,
    MIX,
    SEARCH,
    RADIO,
    SHELF,
    DOWNLOADS;

    val labelFR: String
        get() = when (this) {
            ALBUM -> "Album"
            PLAYLIST -> "Playlist"
            ARTIST -> "Artiste"
            MOOD -> "Genre"
            LOCAL -> "Ta playlist"
            LIKED -> "Titres likés"
            RECENT -> "Récents"
            MIX -> "ZS Mix"
            SEARCH -> "Recherche"
            RADIO -> "Radio"
            SHELF -> "Sélection"
            DOWNLOADS -> "Téléchargements"
        }
}

@Immutable
@Serializable
data class TrackArtist(
    val name: String,
    val browseId: String? = null
) {
    val stableId: String
        get() = if (!browseId.isNullOrEmpty()) browseId else "name:${name.lowercase()}"
}

object ArtistParser {
    private val ciSeparators = listOf(
        " featuring ", " feat. ", " feat ", " ft. ", " ft ",
        " avec ", " with ", " & ", " et "
    )

    private val featClauseRegex = Regex(
        "(?:\\(|\\[)?\\b(?:avec|with|featuring|feat\\.?|ft\\.?)\\s+([^\\)\\]]+)(?:\\)|\\])?",
        RegexOption.IGNORE_CASE
    )

    fun splitArtistNames(raw: String): List<String> {
        val trimmedInput = raw.trim()
        if (trimmedInput.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        val seen = mutableSetOf<String>()

        for (commaPart in trimmedInput.split(",")) {
            var seg = commaPart.trim()
            if (seg.isEmpty()) continue
            for (sep in ciSeparators) {
                seg = replaceCaseInsensitive(seg, sep, ",")
            }
            seg = seg.replace(" × ", ",")
                .replace(" x ", ",")
                .replace(" • ", ",")
                .replace(" · ", ",")
                .replace(" / ", ",")
            for (piece in seg.split(",")) {
                val clean = piece.trim()
                if (clean.isEmpty()) continue
                if (seen.add(clean.lowercase())) {
                    out.add(clean)
                }
            }
        }
        return out
    }

    fun extractFeaturedArtists(title: String): List<String> {
        val out = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        for (m in featClauseRegex.findAll(title)) {
            val clause = m.groupValues.getOrNull(1)?.trim().orEmpty()
            for (name in splitArtistNames(clause)) {
                if (seen.add(name.lowercase())) {
                    out.add(name)
                }
            }
        }
        return out
    }

    fun initials(name: String): String {
        val parts = name.trim().split(Regex("[\\s.-]+")).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return "?"
        if (parts.size == 1) return parts[0].take(2).uppercase(Locale.ROOT)
        return "${parts[0].take(1)}${parts[1].take(1)}".uppercase(Locale.ROOT)
    }

    private fun normalizedKey(name: String): String =
        java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .lowercase(Locale.ROOT)
            .trim()

    fun merge(vararg lists: List<TrackArtist>): List<TrackArtist> {
        val result = mutableListOf<TrackArtist>()
        val indexByKey = HashMap<String, Int>()

        fun insertOne(rawName: String, browseId: String?) {
            val cleanName = rawName.trim()
            if (cleanName.isEmpty()) return
            val key = normalizedKey(cleanName)
            if (key.isEmpty()) return
            val existingIdx = indexByKey[key]
            if (existingIdx != null) {
                if (result[existingIdx].browseId.isNullOrEmpty() && !browseId.isNullOrEmpty()) {
                    result[existingIdx] = result[existingIdx].copy(browseId = browseId)
                }
            } else {
                indexByKey[key] = result.size
                result.add(TrackArtist(name = cleanName, browseId = browseId))
            }
        }

        for (list in lists) {
            for (item in list) {
                val cleanName = item.name.trim()
                if (cleanName.isEmpty()) continue
                val split = splitArtistNames(cleanName)
                if (split.size > 1) {
                    for (part in split) {
                        insertOne(part, null)
                    }
                } else {
                    insertOne(cleanName, item.browseId)
                }
            }
        }
        return result
    }

    fun canonicalName(name: String): String {
        val stripped = stripArtistSuffixes(name)
        val folded = java.text.Normalizer.normalize(stripped, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .lowercase(Locale.ROOT)
        return folded.replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    fun compactName(name: String): String = canonicalName(name).replace(" ", "")

    private fun stripArtistSuffixes(name: String): String {
        var out = name.trim()
        val suffixes = listOf(" - topic", " topic", " official")
        var changed = true
        while (changed) {
            changed = false
            val low = out.lowercase(Locale.ROOT)
            for (suffix in suffixes) {
                if (low.endsWith(suffix)) {
                    out = out.substring(0, out.length - suffix.length).trim()
                    changed = true
                    break
                }
            }
        }
        return out
    }

    fun namesMatch(a: String, b: String): Boolean {
        val ca = canonicalName(a)
        val cb = canonicalName(b)
        if (ca.isEmpty() || cb.isEmpty()) return false
        if (ca == cb) return true
        val compA = compactName(a)
        val compB = compactName(b)
        return compA.isNotEmpty() && compA == compB
    }

    fun bestArtistMatch(
        target: String,
        top: CollectionItem?,
        artists: List<CollectionItem>
    ): CollectionItem? {
        val targetCanonical = canonicalName(target)
        if (targetCanonical.isEmpty()) return null

        val candidates = mutableListOf<CollectionItem>()
        val seenIds = HashSet<String>()
        if (top != null && top.kind == CollectionKind.ARTIST && seenIds.add(top.id)) {
            candidates.add(top)
        }
        for (col in artists) {
            if (col.kind == CollectionKind.ARTIST && seenIds.add(col.id)) {
                candidates.add(col)
            }
        }

        candidates.firstOrNull { canonicalName(it.title) == targetCanonical }?.let { return it }
        return candidates.firstOrNull { namesMatch(it.title, target) }
    }

    fun canonicalThumbKey(url: String): String {
        var trimmed = url.trim().lowercase(Locale.ROOT)
        if (trimmed.isEmpty()) return ""
        val qIdx = trimmed.indexOf('?')
        if (qIdx >= 0) trimmed = trimmed.substring(0, qIdx)
        val match = Regex("=[ws]\\d+").find(trimmed)
        if (match != null) trimmed = trimmed.substring(0, match.range.first)
        return trimmed
    }

    private fun replaceCaseInsensitive(source: String, target: String, replacement: String): String {
        val regex = Regex(Regex.escape(target), RegexOption.IGNORE_CASE)
        return regex.replace(source, replacement)
    }
}

@Immutable
@Serializable
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val artists: List<TrackArtist>? = null,
    val album: String = "",
    val albumId: String? = null,
    val seconds: Int = 0,
    val thumbnail: String = "",
    val isMusicVideo: Boolean = false
) {
    val resolvedArtists: List<TrackArtist>
        get() {
            val primary = if (!artists.isNullOrEmpty()) {
                artists
            } else {
                val names = ArtistParser.splitArtistNames(artist)
                if (names.isEmpty()) {
                    val clean = artist.trim()
                    if (clean.isEmpty()) emptyList() else listOf(TrackArtist(clean, artistId))
                } else {
                    names.mapIndexed { idx, name ->
                        TrackArtist(name = name, browseId = if (idx == 0) artistId else null)
                    }
                }
            }
            val titleFeats = ArtistParser.extractFeaturedArtists(title).map { TrackArtist(name = it, browseId = null) }
            return ArtistParser.merge(primary, titleFeats)
        }

    /** Every credited artist, featurings included, as Spotify shows them. */
    val artistLine: String
        get() = resolvedArtists.map { it.name }.ifEmpty { listOf(artist) }.joinToString(", ")

    /**
     * Clean display title without `(avec ...)`, `(feat. ...)`, `(Official Audio/Video)`, `- Topic`, etc.
     * Keeps raw [title] intact internally for audio resolution and featuring extraction.
     */
    val displayTitle: String
        get() = AudioVersionFilter.cleanTrackTitle(title)
}

object AudioVersionFilter {
    private val clipPatterns = listOf(
        "clip officiel", "official music video", "official video", "vidéo officielle", "video officiel",
        "videoclip", "music video", "(clip)", "[clip]", "| clip", " - clip", "(mv)", "[mv]", " m/v",
        "lyric video", "lyrics video", "visualizer", "visualiser", "colors show", "live at", "en concert",
        "live session", "concert complet"
    )

    private val stripRegex = Regex(
        "(?:\\(|\\[|\\||-)\\s*(?:clip(?:\\s+officiel)?|official\\s+(?:music\\s+)?video|official\\s+audio|audio\\s+officiel|vid[eé]o\\s+officielle?|videoclip|music\\s+video|m/?v|lyric(?:s)?(?:\\s+video)?|paroles|visualizer|visualiser)(?:\\s*(?:\\)|\\]))?",
        RegexOption.IGNORE_CASE
    )

    private val bracketTagRegex =
        Regex("\\s*[(\\[]\\s*(?:audio|clip\\s+vid[eé]o|vid[eé]o(?:\\s+clip)?|hd|hq|4k)\\s*[)\\]]", RegexOption.IGNORE_CASE)

    private val versionRegex = Regex(
        "\\b(?:slowed|reverb|sped\\s?up|speed\\s?up|nightcore|8d|bass\\s?boosted|karaoke|live|concert|remix|acoustic|acoustique|instrumental|cover|mashup|lyrics?|paroles)\\b"
    )
    private val alteredTags = setOf(
        "slowed", "reverb", "spedup", "speedup", "nightcore", "8d", "bassboosted", "karaoke",
        "live", "concert", "remix", "instrumental", "cover", "mashup", "lyric", "lyrics", "paroles"
    )

    /** Markers of another version of a song (slowed, live, remix...): two tracks are the same recording only with the same ones. */
    fun versionTags(title: String): Set<String> =
        versionRegex.findAll(foldAscii(title)).map { it.value.filterNot(Char::isWhitespace) }.toSet()

    /** Slowed, sped up, nightcore, karaoke... that the search did not ask for. */
    fun isUnwantedVersion(title: String, query: String): Boolean =
        ((versionTags(title) intersect alteredTags) - versionTags(query)).isNotEmpty()

    fun isOfficialSquareThumb(url: String): Boolean {
        val low = url.lowercase(Locale.ROOT)
        return low.contains("lh3.googleusercontent.com") ||
            low.contains("yt3.googleusercontent.com") ||
            low.contains("yt3.ggpht.com")
    }

    fun isVideoThumb(url: String): Boolean = url.lowercase(Locale.ROOT).contains("i.ytimg.com")

    fun queryWantsVideo(query: String?): Boolean {
        val q = query?.lowercase(Locale.ROOT)?.trim() ?: return false
        return q.contains("clip") || q.contains("video") || q.contains("vidéo") ||
            q.contains("live") || q.contains("concert")
    }

    private fun foldAscii(raw: String): String =
        java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .lowercase(Locale.ROOT)

    fun isClipTitle(title: String): Boolean {
        val low = foldAscii(title)
        val hasAudioTag = low.contains("official audio") || low.contains("audio officiel")
        for (pat in clipPatterns) {
            if (low.contains(foldAscii(pat))) return true
        }
        if (!hasAudioTag && (low.endsWith(" clip") || low.endsWith(" (video)") || low.endsWith(" [video]") || low.endsWith(" (visualizer)"))) {
            return true
        }
        return false
    }

    fun cleanTitle(title: String): String =
        bracketTagRegex.replace(stripRegex.replace(title, ""), "")
            .replace("  ", " ")
            .trim { it.isWhitespace() || it == '-' || it == '|' }

    private val bracketFeatRegex = Regex(
        "\\s*[(\\[]\\s*(?:avec|with|featuring|feat\\.?|ft\\.?)\\s+[^)\\]]*[)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val trailingFeatRegex = Regex(
        "\\s+(?:featuring|feat\\.?|ft\\.?)\\s+.*$",
        RegexOption.IGNORE_CASE
    )
    private val topicSuffixRegex = Regex("\\s*[-–—]\\s*topic\\s*$", RegexOption.IGNORE_CASE)
    private val emptyBracketsRegex = Regex("\\s*(?:\\(\\s*\\)|\\[\\s*\\])")
    private val multiSpaceRegex = Regex("\\s{2,}")

    /**
     * Centralized display cleaner for all UI surfaces & Lock Screen.
     * Removes featuring clauses (`(avec ...)`, `[avec ...]`, `(feat. ...)`, `(ft. ...)`, `(with ...)`, trailing `feat./ft.`),
     * video/audio tags, and `- Topic` while leaving titles like `"Danse avec moi"` untouched.
     */
    fun cleanTrackTitle(title: String): String {
        var out = cleanTitle(title)
        out = bracketFeatRegex.replace(out, "")
        out = trailingFeatRegex.replace(out, "")
        out = topicSuffixRegex.replace(out, "")
        out = emptyBracketsRegex.replace(out, "")
        out = multiSpaceRegex.replace(out, " ")
        val cleaned = out.trim { it.isWhitespace() || it == '-' || it == '–' || it == '—' || it == '|' || it == '•' }
        return cleaned.ifEmpty { title.trim() }
    }

    private val featRegex =
        Regex("\\s*[(\\[]\\s*(?:feat|ft|featuring|avec|with)\\b[^)\\]]*[)\\]]|\\s+(?:feat|ft|featuring)\\b.*$", RegexOption.IGNORE_CASE)
    private val dashRegex = Regex("\\s[-\u2013\u2014|]\\s")
    private val nonWordRegex = Regex("[^\\p{L}\\p{N}]+")

    private fun words(raw: String): String = foldAscii(raw).replace(nonWordRegex, " ").trim()

    /** "Artiste - Titre (Clip officiel) (feat. X)" and "Titre" give the same key. */
    private fun titleKey(title: String, artists: List<String>): String {
        val key = words(featRegex.replace(cleanTitle(title), ""))
        if (dashRegex.containsMatchIn(title)) {
            artists.map(::words).firstOrNull { it.isNotEmpty() && key.startsWith("$it ") }?.let { return key.removePrefix("$it ") }
        }
        return key.ifEmpty { title.trim() }
    }

    fun normalizedBaseKey(title: String, artist: String): String {
        val firstArtist = ArtistParser.splitArtistNames(artist).firstOrNull() ?: artist
        return "${titleKey(title, listOf(firstArtist))}|${words(firstArtist)}"
    }

    /** [candidate] is the studio version of [track]: same title, same version (live, remix...) and an artist in common. */
    fun isStudioVersionOf(candidate: Track, track: Track): Boolean {
        if (candidate.id == track.id || isExplicitClip(candidate) || versionTags(candidate.title) != versionTags(track.title)) return false
        val artists = ArtistParser.splitArtistNames(track.artist)
        val candidateArtists = ArtistParser.splitArtistNames(candidate.artist)
        if (artists.map(::words).intersect(candidateArtists.map(::words).toSet()).none { it.isNotEmpty() }) return false
        return titleKey(candidate.title, candidateArtists) == titleKey(track.title, artists)
    }

    private fun closeLengths(a: Int, b: Int): Boolean = a == 0 || b == 0 || abs(a - b) <= 3

    /** Same id, or same title, first artist and length (3 s of tolerance). */
    fun isSameSong(a: Track, b: Track): Boolean = a.id == b.id ||
        (closeLengths(a.seconds, b.seconds) && normalizedBaseKey(a.title, a.artist) == normalizedBaseKey(b.title, b.artist))

    /** Tracks of [candidates] found neither in [existing] nor earlier in the list, in the same order. */
    fun newSongs(candidates: List<Track>, existing: List<Track> = emptyList()): List<Track> {
        val ids = HashSet<String>()
        val lengths = HashMap<String, MutableList<Int>>()
        fun isNew(t: Track): Boolean {
            val known = lengths.getOrPut(normalizedBaseKey(t.title, t.artist)) { mutableListOf() }
            val fresh = t.id !in ids && known.none { closeLengths(it, t.seconds) }
            ids.add(t.id)
            known.add(t.seconds)
            return fresh
        }
        existing.forEach { isNew(it) }
        return candidates.filter { isNew(it) }
    }

    fun isExplicitClip(track: Track): Boolean =
        track.isMusicVideo || isClipTitle(track.title) ||
            (isVideoThumb(track.thumbnail) && !isOfficialSquareThumb(track.thumbnail) && track.album.isEmpty())

    private fun cleanedTrack(track: Track): Track {
        val cleaned = cleanTitle(track.title)
        return if (cleaned.isNotEmpty() && cleaned != track.title) track.copy(title = cleaned) else track
    }

    fun studioScore(track: Track, query: String? = null): Int {
        var score = if (isExplicitClip(track)) -220 else 140
        if (!track.albumId.isNullOrEmpty() || track.album.isNotEmpty()) score += 40
        if (isOfficialSquareThumb(track.thumbnail)) {
            score += 35
        } else if (isVideoThumb(track.thumbnail)) {
            score -= 40
        }
        if (!query.isNullOrBlank()) {
            val qNorm = foldAscii(query).trim()
            val tNorm = foldAscii(cleanTitle(track.title))
            val aNorm = foldAscii(track.artist)
            if (tNorm == qNorm) score += 60 else if (tNorm.contains(qNorm) || qNorm.contains(tNorm)) score += 35
            for (tok in qNorm.split(" ").filter { it.length >= 2 }) {
                if (tNorm.contains(tok)) score += 12
                if (aNorm.contains(tok)) score += 14
            }
        }
        return score
    }

    fun coreSearchQuery(query: String): String? {
        val stopWords = setOf(
            "remix", "version", "avec", "feat", "feat.", "ft", "ft.", "featuring",
            "son", "audio", "officiel", "officielle", "official", "clip", "video",
            "vidéo", "le", "les", "du", "des", "et", "un", "une"
        )
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return null
        val kept = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() && !stopWords.contains(it.lowercase(Locale.ROOT)) }
        val joined = kept.joinToString(" ")
        if (kept.size < 2 || joined.equals(trimmed, ignoreCase = true)) return null
        return joined
    }

    /**
     * Strict deduplication by `(cleanTitle, primaryArtist, duration ± 3s)` keeping only official studio audio & HD square cover.
     */
    fun deduplicateTracks(tracks: List<Track>, query: String? = null, preserveOrder: Boolean = false): List<Track> {
        data class Entry(val track: Track, val score: Int, val order: Int)
        val seenIds = HashSet<String>()
        val buckets = LinkedHashMap<String, MutableList<Entry>>()

        tracks.forEachIndexed { idx, tr ->
            if (!seenIds.add(tr.id)) return@forEachIndexed
            val tags = versionTags(tr.title).sorted().joinToString(",")
            val baseKey = "${normalizedBaseKey(tr.title, tr.artist)}|$tags"
            val score = studioScore(tr, query)
            val clean = cleanedTrack(tr)
            val list = buckets.getOrPut(baseKey) { mutableListOf() }
            val matchIdx = list.indexOfFirst { existing ->
                existing.track.seconds == 0 || clean.seconds == 0 || abs(existing.track.seconds - clean.seconds) <= 12
            }
            if (matchIdx >= 0) {
                if (score > list[matchIdx].score) {
                    list[matchIdx] = Entry(clean, score, list[matchIdx].order)
                }
            } else {
                list.add(Entry(clean, score, idx))
            }
        }

        val entries = buckets.values.flatten().sortedWith { a, b ->
            if (preserveOrder) {
                a.order.compareTo(b.order)
            } else {
                val aClip = isExplicitClip(a.track)
                val bClip = isExplicitClip(b.track)
                when {
                    aClip != bClip -> if (!aClip) -1 else 1
                    abs(a.score - b.score) >= 20 -> b.score.compareTo(a.score)
                    else -> a.order.compareTo(b.order)
                }
            }
        }

        val all = entries.map { it.track }
        val deduped = query?.let { q -> all.filterNot { isUnwantedVersion(it.title, q) } }?.ifEmpty { all } ?: all
        if (queryWantsVideo(query)) return deduped
        val cleanStudio = deduped.filter { !isExplicitClip(it) }
        return if (cleanStudio.isNotEmpty()) cleanStudio else deduped
    }

    fun filterAndRankStudio(tracks: List<Track>, query: String? = null): List<Track> =
        deduplicateTracks(tracks, query = query, preserveOrder = false)
}

object OfficialTrackResolver {
    const val MAX_DURATION_DELTA_SECONDS = 6
    const val STALE_DURATION_DELTA_SECONDS = 8.0

    fun isSuspiciousCandidate(track: Track, query: String? = null): Boolean {
        if (AudioVersionFilter.isExplicitClip(track)) return true
        if (AudioVersionFilter.isVideoThumb(track.thumbnail) && !AudioVersionFilter.isOfficialSquareThumb(track.thumbnail)) {
            return true
        }
        return AudioVersionFilter.isUnwantedVersion(track.title, query ?: "")
    }

    fun matchesOfficialDuration(candidateSeconds: Int, officialSeconds: Int): Boolean {
        if (candidateSeconds <= 0 || officialSeconds <= 0) return true
        return abs(candidateSeconds - officialSeconds) <= MAX_DURATION_DELTA_SECONDS
    }

    fun isCacheEntryStale(song: Track?, refSeconds: Double): Boolean {
        if (song == null) return false
        if (AudioVersionFilter.isExplicitClip(song)) return true
        if (AudioVersionFilter.isVideoThumb(song.thumbnail) && !AudioVersionFilter.isOfficialSquareThumb(song.thumbnail)) {
            return true
        }
        if (refSeconds > 30.0 && song.seconds > 30 && abs(refSeconds - song.seconds.toDouble()) > STALE_DURATION_DELTA_SECONDS) {
            return true
        }
        return false
    }
}

@Immutable
@Serializable
data class CollectionItem(
    val id: String,
    val kind: CollectionKind,
    val title: String,
    val subtitle: String = "",
    val thumbnail: String = "",
    val params: String? = null,
    val colorHex: String? = null
) {
    val displaySubtitle: String
        get() {
            val cleaned = ZSEditorial.cleanSubtitle(subtitle)
            val label = kind.labelFR
            if (cleaned.isEmpty()) return label
            val firstPart = cleaned.lowercase(Locale.ROOT).substringBefore("·").trim()
            val hasTypePrefix = listOf("single", "ep", "album", "playlist", "compilation").any {
                firstPart == it || firstPart.startsWith("$it ")
            }
            return when {
                hasTypePrefix || cleaned.startsWith(label) -> cleaned
                kind == CollectionKind.ARTIST -> label
                else -> "$label · $cleaned"
            }
        }

    val zsDisplayTitle: String
        get() = ZSEditorial.brandTitle(this)

    val isEditorialZS: Boolean
        get() = ZSEditorial.isEditorialPlaylist(this)

    val zsAccentHex: String
        get() = ZSEditorial.accentHex(id)
}

object ZSEditorial {
    private val titleMap = listOf(
        "bonnes vibes" to "ZS Good Vibes",
        "100% hits" to "ZS Hits",
        "100 % hits" to "ZS Hits",
        "brise d'automne" to "ZS Automne",
        "brise d’automne" to "ZS Automne",
        "détente" to "ZS Chill",
        "detente" to "ZS Chill",
        "hits du moment" to "ZS Hits",
        "nouveautés" to "ZS Nouveautés",
        "nouveautes" to "ZS Nouveautés",
        "concentration" to "ZS Focus",
        "focus" to "ZS Focus",
        "soirée" to "ZS Soirée",
        "soiree" to "ZS Soirée",
        "énergie" to "ZS Énergie",
        "energie" to "ZS Énergie",
        "sport" to "ZS Énergie",
        "nuit" to "ZS Nuit"
    )

    private val shelfTitleMap = listOf(
        "bonnes vibes" to "ZS Good Vibes",
        "100% hits" to "ZS Hits",
        "100 % hits" to "ZS Hits",
        "hits du moment" to "ZS Hits",
        "les hits" to "ZS Hits",
        "brise d'automne" to "ZS Automne",
        "brise d’automne" to "ZS Automne",
        "détente" to "ZS Chill",
        "chill" to "ZS Chill",
        "nouveautés" to "ZS Nouveautés",
        "nouveautes" to "ZS Nouveautés",
        "nouvelles sorties" to "ZS Nouveautés",
        "sélection rapide" to "Sélection rapide ZS",
        "sélections rapides" to "Sélection rapide ZS",
        "selection rapide" to "Sélection rapide ZS",
        "recommandé pour vous" to "Recommandé par ZS",
        "recommande pour vous" to "Recommandé par ZS",
        "mix recommandés" to "Recommandé par ZS",
        "découvertes" to "Découvertes ZS",
        "à découvrir" to "Découvertes ZS",
        "ambiances" to "Ambiances ZS",
        "pour chaque moment" to "Ambiances ZS",
        "classements" to "Tendances ZS",
        "tendances" to "Tendances ZS"
    )

    private val paletteHexes = listOf("2A5BF0", "1E40AF", "4F46E5", "3B5BFF", "1D6FD8", "5B4BFF")

    fun isEditorialPlaylist(item: CollectionItem): Boolean {
        if (item.kind != CollectionKind.PLAYLIST) return false
        val up = item.id.uppercase()
        if (up.startsWith("RDCLAK") || up.startsWith("VLRDCLAK") ||
            up.startsWith("RDAMPL") || up.startsWith("VLRDAMPL") || up.startsWith("PL")
        ) {
            return true
        }
        val low = item.subtitle.lowercase()
        return item.subtitle.isEmpty() || low.contains("youtube") || low.contains("playlist") || low.contains("mix")
    }

    fun cleanSubtitle(subtitle: String): String {
        var out = subtitle
        for (p in listOf("Auto-generated by YouTube", "YouTube Music", "YouTube")) {
            out = Regex(Regex.escape(p), RegexOption.IGNORE_CASE).replace(out, "Sélection ZS")
        }
        val parts = out.split("·").map { it.trim() }.filter { it.isNotEmpty() }
        val deduped = mutableListOf<String>()
        for (part in parts) {
            if (deduped.none { it.equals(part, ignoreCase = true) }) {
                deduped.add(part)
            }
        }
        return deduped.joinToString(" · ")
    }

    fun brandTitle(item: CollectionItem): String {
        if (!isEditorialPlaylist(item)) return item.title
        val trimmed = item.title.trim()
        if (trimmed.isEmpty()) return "Sélection ZS"
        val lower = trimmed.lowercase()
        if (lower.startsWith("zs ") || lower.startsWith("zs·") || lower.startsWith("zs ·")) {
            return trimmed
        }
        for ((needle, replacement) in titleMap) {
            if (lower.contains(needle)) return replacement
        }
        return "ZS · $trimmed"
    }

    fun brandShelfTitle(title: String): String {
        var out = title.trim()
        for (p in listOf("YouTube Music", "YouTube")) {
            out = Regex(Regex.escape(p), RegexOption.IGNORE_CASE).replace(out, "ZS")
        }
        val lower = out.lowercase()
        if (lower.startsWith("zs ") || lower.startsWith("ton mix zs") ||
            lower.startsWith("écoutés récemment") || lower.startsWith("parce que tu")
        ) {
            return out
        }
        for ((needle, replacement) in shelfTitleMap) {
            if (lower.contains(needle)) return replacement
        }
        return out
    }

    fun accentHex(id: String): String {
        var sum = 0
        for (b in id.toByteArray(Charsets.UTF_8)) {
            sum += b.toInt() and 0xFF
        }
        return paletteHexes[abs(sum) % paletteHexes.size]
    }
}

@Immutable
@Serializable
data class Shelf(
    val id: String,
    val title: String,
    val tracks: List<Track> = emptyList(),
    val collections: List<CollectionItem> = emptyList()
)

data class CollectionPage(
    val id: String,
    val kind: CollectionKind,
    val title: String,
    val artist: String,
    val artistId: String?,
    val subtitle: String,
    val thumbnail: String,
    val tracks: List<Track>
) {
    val resolvedArtists: List<TrackArtist>
        get() {
            val headerList = ArtistParser.splitArtistNames(artist).mapIndexed { idx, name ->
                TrackArtist(name = name, browseId = if (idx == 0) artistId else null)
            }
            val titleFeats = ArtistParser.extractFeaturedArtists(title).map {
                TrackArtist(name = it, browseId = null)
            }
            val trackCredits = tracks.take(8).flatMap { it.resolvedArtists }
            return ArtistParser.merge(headerList, titleFeats, trackCredits).take(8)
        }
}

@Immutable
@Serializable
data class ArtistPage(
    val id: String,
    val name: String,
    val subtitle: String,
    val thumbnail: String,
    val radioVideoId: String?,
    val radioPlaylistId: String?,
    val topSongs: List<Track>,
    val shelves: List<Shelf>
)

@Immutable
enum class ArtistDiscographyCategory(val label: String) {
    ALL("Tout"),
    ALBUMS("Albums"),
    SINGLES("Singles"),
    FEATS("Feats")
}

@Immutable
@Serializable
enum class ReleaseBadge(val label: String?) {
    TODAY("SORTI AUJOURD'HUI"),
    NEW("NOUVEAU"),
    NONE(null)
}

@Immutable
@Serializable
data class ReleaseRadarItem(
    val id: String,
    val collection: CollectionItem,
    val artistName: String,
    val artistId: String,
    val releaseYear: Int?,
    val releaseDateMs: Long? = null,
    val releaseType: String = "",
    val badge: ReleaseBadge = ReleaseBadge.NONE,
    val sortScore: Int = 0
) {
    val resolvedReleaseType: String
        get() = releaseType.ifBlank { DiscographyHelper.releaseTypeLabel(collection) }
}

@Immutable
data class ArtistDiscography(
    val latestRelease: CollectionItem?,
    val latestBadge: ReleaseBadge,
    val albumsAndEPs: List<CollectionItem>,
    val singles: List<CollectionItem>,
    val appearsOnCollections: List<CollectionItem>,
    val featTracks: List<Track>,
    val otherShelves: List<Shelf>
)

object DiscographyHelper {
    private val yearRegex = Regex("\\b(19[5-9]\\d|20[0-3]\\d)\\b")
    private val isoDateRegex = Regex("\\b(20[1-3]\\d)-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])\\b")
    private val daysAgoRegex = Regex("il\\s+y\\s+a\\s+(\\d{1,2})\\s*(?:j|jour|jours)\\b", RegexOption.IGNORE_CASE)

    fun extractYear(text: String): Int? =
        yearRegex.findAll(text).lastOrNull()?.groupValues?.getOrNull(1)?.toIntOrNull()

    fun parseExplicitDateMs(text: String, nowMs: Long = System.currentTimeMillis()): Long? {
        isoDateRegex.find(text)?.let { m ->
            val yr = m.groupValues[1].toIntOrNull()
            val mo = m.groupValues[2].toIntOrNull()
            val day = m.groupValues[3].toIntOrNull()
            if (yr != null && mo != null && day != null) {
                return Calendar.getInstance().apply {
                    set(yr, mo - 1, day, 12, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
            }
        }
        val low = text.lowercase(Locale.ROOT)
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (low.contains("aujourd'hui") || low.contains("today")) {
            return cal.timeInMillis
        }
        if (low.contains("hier") || low.contains("yesterday")) {
            cal.add(Calendar.DAY_OF_YEAR, -1)
            return cal.timeInMillis
        }
        daysAgoRegex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { days ->
            cal.add(Calendar.DAY_OF_YEAR, -days)
            return cal.timeInMillis
        }
        return null
    }

    fun releaseTypeLabel(item: CollectionItem, trackCount: Int? = null): String {
        val low = "${item.subtitle} ${item.title}".lowercase(Locale.ROOT)
        if (low.contains("single")) return "Single"
        if (low.contains("ep")) return "EP"
        if (item.kind == CollectionKind.PLAYLIST) return "Playlist"
        if (low.contains("album")) return "Album"
        if (trackCount != null && trackCount > 0) {
            if (trackCount <= 2) return "Single"
            if (trackCount <= 6) return "EP"
        }
        return if (item.kind == CollectionKind.ALBUM) "Album" else item.kind.labelFR
    }

    fun localDayKey(timeMs: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = timeMs }
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    /** Returns local `YYYY-MM-DD` for the most recent Friday `<= timeMs` (used to invalidate Friday Release Radar). */
    fun fridayWeekKey(timeMs: Long): String {
        val cal = Calendar.getInstance().apply {
            timeInMillis = timeMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val weekday = cal.get(Calendar.DAY_OF_WEEK) // 1=Sun ... 6=Fri ... 7=Sat
        val daysSinceFriday = (weekday + 1) % 7
        cal.add(Calendar.DAY_OF_YEAR, -daysSinceFriday)
        return localDayKey(cal.timeInMillis)
    }

    fun isReleasedToday(dateMs: Long?, subtitle: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (dateMs != null) {
            return localDayKey(dateMs) == localDayKey(nowMs)
        }
        val parsed = parseExplicitDateMs(subtitle, nowMs = nowMs)
        return parsed != null && localDayKey(parsed) == localDayKey(nowMs)
    }

    fun relativeDateLabel(dateMs: Long?, year: Int?, nowMs: Long = System.currentTimeMillis()): String {
        if (dateMs != null) {
            if (localDayKey(dateMs) == localDayKey(nowMs)) return "Sorti aujourd'hui"
            val dateCal = Calendar.getInstance().apply { timeInMillis = dateMs }
            val startDate = Calendar.getInstance().apply {
                timeInMillis = dateMs
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val startNow = Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val days = ((startNow - startDate) / 86_400_000L).toInt()
            return when {
                days == 1 -> "Sorti hier"
                days in 2..6 -> if (dateCal.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY) "Sorti vendredi" else "Sorti il y a $days jours"
                else -> java.text.SimpleDateFormat("d MMM yyyy", Locale.FRENCH).format(java.util.Date(dateMs))
            }
        }
        return year?.toString() ?: ""
    }

    fun isWithinFreshnessWindow(dateMs: Long?, year: Int?, maxDays: Int = 30, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (dateMs != null) {
            val startDate = Calendar.getInstance().apply {
                timeInMillis = dateMs
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val startNow = Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val days = ((startNow - startDate) / 86_400_000L).toInt()
            return days in -2..maxDays
        }
        if (year == null) return false
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val curYear = cal.get(Calendar.YEAR)
        val curMonth = cal.get(Calendar.MONTH) + 1
        return year >= curYear || (curMonth == 1 && year == curYear - 1)
    }

    fun isRecentDrop(
        subtitle: String,
        year: Int?,
        isTopItem: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): ReleaseBadge {
        val explicit = parseExplicitDateMs(subtitle, nowMs = nowMs) ?: return ReleaseBadge.NONE
        if (localDayKey(explicit) == localDayKey(nowMs)) return ReleaseBadge.TODAY
        val days = ((nowMs - explicit) / 86_400_000L).toInt()
        return if (days in 1..6) ReleaseBadge.NEW else ReleaseBadge.NONE
    }

    fun isFeatTrack(track: Track): Boolean {
        if (track.resolvedArtists.size > 1) return true
        val low = track.title.lowercase(Locale.ROOT)
        return low.contains("feat.") || low.contains("ft.") || low.contains("featuring") ||
            low.contains(" x ") || low.contains(" × ")
    }

    fun categorize(
        artist: ArtistPage,
        extraTracks: List<Track> = emptyList(),
        nowMs: Long = System.currentTimeMillis()
    ): ArtistDiscography {
        val albums = mutableListOf<CollectionItem>()
        val singles = mutableListOf<CollectionItem>()
        val appearsOn = mutableListOf<CollectionItem>()
        val others = mutableListOf<Shelf>()

        for (shelf in artist.shelves) {
            val t = shelf.title.lowercase(Locale.ROOT)
            if (shelf.collections.isNotEmpty()) {
                when {
                    t.contains("single") || (t.contains("ep") && !t.contains("album")) -> singles.addAll(shelf.collections)
                    t.contains("album") -> albums.addAll(shelf.collections)
                    t.contains("appara") || t.contains("appears") || t.contains("feat") ||
                        t.contains("compil") || t.contains("présent") -> appearsOn.addAll(shelf.collections)
                    else -> others.add(shelf)
                }
            } else if (shelf.tracks.isNotEmpty()) {
                others.add(shelf)
            }
        }

        val dedupAlbums = albums.distinctBy { it.id }
        val dedupSingles = singles.distinctBy { it.id }
        val dedupAppears = appearsOn.distinctBy { it.id }

        val topSingle = dedupSingles.firstOrNull()
        val topAlbum = dedupAlbums.firstOrNull()
        val singleYear = topSingle?.let { extractYear("${it.title} ${it.subtitle}") } ?: 0
        val albumYear = topAlbum?.let { extractYear("${it.title} ${it.subtitle}") } ?: 0
        val latest = when {
            topSingle != null && topAlbum != null -> if (singleYear >= albumYear) topSingle else topAlbum
            else -> topSingle ?: topAlbum
        }
        val latestYear = latest?.let { extractYear("${it.title} ${it.subtitle}") }
        val badge = latest?.let { isRecentDrop(it.subtitle, latestYear, isTopItem = true, nowMs = nowMs) } ?: ReleaseBadge.NONE

        val normName = artist.name.lowercase(Locale.ROOT).trim()
        val seenTracks = HashSet<String>()
        val feats = mutableListOf<Track>()
        for (tr in artist.topSongs + others.flatMap { it.tracks } + extraTracks) {
            if (!seenTracks.add(tr.id)) continue
            val list = tr.resolvedArtists
            val matchId = artist.id.isNotEmpty() && (tr.artistId == artist.id || list.any { it.browseId == artist.id })
            val matchName = normName.isNotEmpty() && list.any { it.name.lowercase(Locale.ROOT).contains(normName) }
            if (isFeatTrack(tr) && (matchId || matchName)) {
                feats.add(tr)
            }
        }

        return ArtistDiscography(
            latestRelease = latest,
            latestBadge = badge,
            albumsAndEPs = dedupAlbums,
            singles = dedupSingles,
            appearsOnCollections = dedupAppears,
            featTracks = feats,
            otherShelves = others
        )
    }

    fun byYear(items: List<CollectionItem>): List<Pair<String, List<CollectionItem>>> {
        val grouped = sortedMapOf<Int, MutableList<CollectionItem>>(compareByDescending { it })
        val unknown = mutableListOf<CollectionItem>()
        for (item in items) {
            val y = extractYear("${item.title} ${item.subtitle}")
            if (y != null) {
                grouped.getOrPut(y) { mutableListOf() }.add(item)
            } else {
                unknown.add(item)
            }
        }
        val out = grouped.entries.map { (y, list) -> "$y" to list.toList() }.toMutableList()
        if (unknown.isNotEmpty()) {
            out.add("Autres sorties" to unknown)
        }
        return out
    }
}

@Immutable
@Serializable
data class MoodItem(
    val title: String,
    val params: String,
    val colorHex: String
) {
    val id: String get() = params.ifEmpty { title }
}

@Immutable
data class MoodGroup(
    val title: String,
    val items: List<MoodItem>
) {
    val id: String get() = title
}

@Immutable
@Serializable
data class SearchResults(
    val top: CollectionItem?,
    val songs: List<Track>,
    val artists: List<CollectionItem>,
    val albums: List<CollectionItem>,
    val playlists: List<CollectionItem>
)

@Immutable
@Serializable
data class LyricLine(val id: Int, val timeSeconds: Double, val text: String)

@Immutable
@Serializable
data class LyricsResult(val synced: List<LyricLine>?, val plain: String?)

@Serializable
enum class AudioQuality(val title: String, val shortLabel: String, val spec: String) {
    AUTO("Automatique", "Auto", "~22–70 Mo/h · S'adapte au réseau (Wi-Fi / 4G-5G)"),
    LOW("Économie", "Éco", "~22 Mo/h · Opus/AAC ~48 kbps (données réduites)"),
    NORMAL("Normale", "Normale", "~58 Mo/h · AAC 128 kbps (équilibré)"),
    ZS("ZS Quality", "ZS Quality", "~65–350 Mo/h · Meilleur flux natif (bestaudio, sans ré-encodage)")
}

data class AudioFormat(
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
) {
    val isLossless: Boolean
        get() {
            val u = codec.uppercase(Locale.ROOT)
            return u.contains("FLAC") || u.contains("ALAC")
        }
}

data class ResolvedStream(
    val formats: List<AudioFormat>,
    val loudnessDb: Double?,
    val expiresAtMs: Long,
    val durationSeconds: Double? = null,
    /** Video id these bytes come from: a clip and its official song never share a cache file. */
    val videoId: String = ""
)

@Immutable
data class StreamMeta(
    val requestedQuality: AudioQuality,
    val effectiveQuality: AudioQuality,
    val codec: String,
    val kbps: Int,
    val sampleRate: Int,
    val networkLabel: String,
    val bitDepth: Int? = null
) {
    val isLossless: Boolean
        get() {
            val u = codec.uppercase(Locale.ROOT)
            return u.contains("FLAC") || u.contains("ALAC")
        }

    val isZsQuality: Boolean
        get() = effectiveQuality == AudioQuality.ZS || isLossless

    val isCached: Boolean
        get() = networkLabel == CACHE_LABEL

    val honestBadgeText: String
        get() = buildString {
            val khzText = if (sampleRate > 0) {
                val khz = (sampleRate / 100.0).roundToInt() / 10.0
                "${khz.toString().removeSuffix(".0")} kHz"
            } else null
            if (isLossless) {
                val depth = bitDepth ?: if (sampleRate > 48000) 24 else 16
                append("$codec · $depth-bit")
                if (khzText != null) append(" / $khzText")
            } else {
                append(codec)
                if (kbps > 0) append(" $kbps kbps")
                if (khzText != null) append(" · $khzText")
            }
        }

    val summaryLine: String
        get() = buildString {
            append(effectiveQuality.title)
            if (requestedQuality == AudioQuality.AUTO) append(" (Auto)")
            append(" · $honestBadgeText")
        }

    companion object {
        const val CACHE_LABEL = "Cache local"
    }
}

@Immutable
@Serializable
data class PlaySource(
    val title: String,
    val kind: CollectionKind = CollectionKind.SHELF,
    val id: String? = null
)

@Immutable
@Serializable
data class LocalPlaylist(
    val id: String,
    val title: String,
    val tracks: List<Track> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class PlayRecord(
    val track: Track,
    val atMs: Long = System.currentTimeMillis(),
    val secs: Int = 0
) {
    val countsAsPlay: Boolean
        get() = secs >= 30 || (track.seconds > 0 && secs.toDouble() >= track.seconds * 0.5)
}

@Serializable
data class RecentSearchItem(
    val id: String,
    val kind: Kind = Kind.QUERY,
    val track: Track? = null,
    val collection: CollectionItem? = null,
    val query: String? = null,
    val atMs: Long = System.currentTimeMillis()
) {
    @Serializable
    enum class Kind { TRACK, COLLECTION, QUERY }

    companion object {
        fun forTrack(track: Track) = RecentSearchItem(
            id = "trk:${track.id}",
            kind = Kind.TRACK,
            track = track
        )

        fun forCollection(col: CollectionItem) = RecentSearchItem(
            id = "col:${col.id}",
            kind = Kind.COLLECTION,
            collection = col
        )

        fun forQuery(q: String): RecentSearchItem {
            val clean = q.trim()
            return RecentSearchItem(
                id = "qry:${clean.lowercase()}",
                kind = Kind.QUERY,
                query = clean
            )
        }
    }
}

@Serializable
data class RecommendationState(
    val artistScores: Map<String, Double> = emptyMap(),
    val moodScores: Map<String, Double> = emptyMap(),
    val trackScores: Map<String, Double> = emptyMap(),
    val lastUpdatedMs: Map<String, Long> = emptyMap(),
    val recentTrackIds: List<String> = emptyList()
)

@Serializable
enum class RepeatMode {
    OFF, ALL, ONE;

    val next: RepeatMode
        get() = when (this) {
            OFF -> ALL
            ALL -> ONE
            ONE -> OFF
        }

    val toastFR: String
        get() = when (this) {
            OFF -> "Répétition désactivée"
            ALL -> "Répéter la file"
            ONE -> "Répéter ce titre"
        }
}

@Serializable
enum class AppThemeMode(val title: String, val subtitle: String) {
    AMOLED("Noir pur AMOLED", "Noir total #000000"),
    ZSOUND("Zsound Bleu", "Bleu nuit")
}

@Immutable
data class ZSMix(
    val id: String,
    val index: Int,
    val title: String,
    val subtitle: String,
    val thumbnail: String,
    val seed: Track,
    val accentHex: String
)

@Immutable
@Serializable
data class OfflineTrackEntry(
    val track: Track,
    val audioFileName: String,
    val coverFileName: String? = null,
    val lyricsFileName: String? = null,
    val codec: String = "AAC",
    val kbps: Int = 128,
    val sampleRate: Int = 44100,
    val quality: AudioQuality = AudioQuality.ZS,
    val audioBytes: Long = 0L,
    val coverBytes: Long = 0L,
    val lyricsBytes: Long = 0L,
    val downloadedAtMs: Long = System.currentTimeMillis(),
    val bitDepth: Int? = null
) {
    val totalBytes: Long
        get() = audioBytes.coerceAtLeast(0L) + coverBytes.coerceAtLeast(0L) + lyricsBytes.coerceAtLeast(0L)
}

@Serializable
data class OfflineLibraryIndex(
    val schemaVersion: Int = 1,
    val entries: List<OfflineTrackEntry> = emptyList()
)

fun formatStorageBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 Mo"
    val gb = 1_073_741_824.0
    val mb = 1_048_576.0
    val d = bytes.toDouble()
    return if (d >= gb) {
        String.format(java.util.Locale.FRANCE, "%.2f Go", d / gb)
    } else {
        String.format(java.util.Locale.FRANCE, "%.1f Mo", kotlin.math.max(0.1, d / mb))
    }
}

/** The listener's nickname: kept on this device, shown in the greeting and in the profile menu. */
object ZsPseudo {
    const val MAX_LENGTH = 24

    fun clean(raw: String): String {
        val cut = raw.trim().split(Regex("\\s+")).joinToString(" ").take(MAX_LENGTH)
        return (if (cut.lastOrNull()?.isHighSurrogate() == true) cut.dropLast(1) else cut).trim()
    }

    fun initial(pseudo: String): String? = pseudo.firstOrNull { it.isLetterOrDigit() }?.uppercase()

    fun greeting(hour: Int, pseudo: String): String {
        val hello = when {
            hour < 5 -> "Bonne nuit"
            hour < 12 -> "Bonjour"
            hour < 18 -> "Bon après-midi"
            else -> "Bonsoir"
        }
        return if (pseudo.isBlank()) hello else "$hello, $pseudo"
    }
}

fun formatTime(seconds: Double): String {
    if (!seconds.isFinite() || seconds < 0) return "0:00"
    val total = seconds.toInt()
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun sizedThumb(url: String, px: Int): String {
    if (url.isEmpty()) return ""
    return Regex("=w\\d+-h\\d+").replace(url, "=w$px-h$px")
}
