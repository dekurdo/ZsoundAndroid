package app.zsound.android

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import app.zsound.android.data.AppUpdater
import app.zsound.android.data.AudioDiskCache
import app.zsound.android.data.BackupManager
import app.zsound.android.data.CachedFormat
import app.zsound.android.data.LibraryPayload
import app.zsound.android.data.OfflineRepository
import app.zsound.android.data.PlaylistExporter
import app.zsound.android.data.PlaylistLinkImporter
import app.zsound.android.data.PlaylistProvider
import app.zsound.android.data.PlaylistTransferParser
import app.zsound.android.data.RecommendationEngine
import app.zsound.android.data.YouTubeClient
import app.zsound.android.data.UserPrefs
import app.zsound.android.data.ZsOfficialAudio
import app.zsound.android.model.ArtistPage
import app.zsound.android.model.ArtistParser
import app.zsound.android.model.AudioFormat
import app.zsound.android.model.AudioQuality
import app.zsound.android.model.AudioVersionFilter
import app.zsound.android.model.CollectionItem
import app.zsound.android.model.CollectionKind
import app.zsound.android.model.DiscographyHelper
import app.zsound.android.model.LocalPlaylist
import app.zsound.android.model.LyricLine
import app.zsound.android.model.LyricsResult
import app.zsound.android.model.OfflineLibraryIndex
import app.zsound.android.model.OfflineTrackEntry
import app.zsound.android.model.OfficialTrackResolver
import app.zsound.android.model.RecommendationState
import app.zsound.android.model.ReleaseBadge
import app.zsound.android.model.ResolvedStream
import app.zsound.android.model.Shelf
import app.zsound.android.model.StreamMeta
import app.zsound.android.model.Track
import app.zsound.android.model.TrackArtist
import app.zsound.android.model.ZSEditorial
import app.zsound.android.model.ZsPseudo
import app.zsound.android.model.formatStorageBytes
import app.zsound.android.player.PlaybackClockState
import app.zsound.android.player.PlayerUiState
import app.zsound.android.player.ZsQualityAudioProcessor
import app.zsound.android.player.ZsQualityDspMath
import app.zsound.android.player.ZsQualityProfile
import app.zsound.android.player.ZsTrackDuration
import app.zsound.android.player.enqueued
import app.zsound.android.player.movedTo
import app.zsound.android.player.prunedManualIds
import app.zsound.android.player.unshuffled
import app.zsound.android.player.upcomingSplit
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class CoreLogicTest {

    @Test
    fun artistParserSplitsCommonFeatSeparators() {
        assertEquals(
            listOf("KARDO", "3robi", "X WAVE"),
            ArtistParser.splitArtistNames("KARDO, 3robi & X WAVE")
        )
        assertEquals(
            listOf("Tiakola", "SDM"),
            ArtistParser.splitArtistNames("Tiakola feat. SDM")
        )
        assertEquals(
            listOf("Gazo", "Tiakola"),
            ArtistParser.splitArtistNames("Gazo x Tiakola")
        )
    }

    @Test
    fun editorialBrandingHarmonizesTitles() {
        val vibes = CollectionItem(
            id = "RDCLAK5uy_test1",
            kind = CollectionKind.PLAYLIST,
            title = "Bonnes vibes"
        )
        val hits = CollectionItem(
            id = "RDCLAK5uy_test2",
            kind = CollectionKind.PLAYLIST,
            title = "100% hits"
        )
        assertEquals("ZS Good Vibes", vibes.zsDisplayTitle)
        assertEquals("ZS Hits", hits.zsDisplayTitle)
        assertTrue(vibes.isEditorialZS)
        assertEquals("ZS Automne", ZSEditorial.brandShelfTitle("Brise d'automne"))
    }

    @Test
    fun recommendationEngineScoringAndDecay() {
        val track = Track(id = "t1", title = "Song", artist = "Tiakola")
        val t0 = 1_700_000_000_000L
        var state = RecommendationState()
        state = RecommendationEngine.recordLike(track, liked = true, state = state, nowMs = t0)
        assertEquals(3.0, RecommendationEngine.effectiveArtistScore("tiakola", state, t0), 0.01)

        state = RecommendationEngine.recordFullListen(track, state = state, nowMs = t0)
        assertEquals(5.0, RecommendationEngine.effectiveArtistScore("tiakola", state, t0), 0.01)

        state = RecommendationEngine.recordEarlySkip(track, state = state, nowMs = t0)
        assertEquals(3.0, RecommendationEngine.effectiveArtistScore("tiakola", state, t0), 0.01)

        // Half-life decay after 21 days -> ~1.5
        val t21 = t0 + (21L * 86_400_000L)
        assertEquals(1.5, RecommendationEngine.effectiveArtistScore("tiakola", state, t21), 0.05)
    }

    @Test
    fun smartMixAvoidsRepeatsAndConsecutiveSameArtist() {
        val t0 = 1_700_000_000_000L
        val seed = Track(id = "seed", title = "Seed", artist = "Tiakola")
        val liked = listOf(Track(id = "lk1", title = "Liked", artist = "SDM"))
        var state = RecommendationState(recentTrackIds = listOf("recent_skip_me"))
        state = RecommendationEngine.recordLike(liked.first(), true, state, nowMs = t0)

        val candidates = listOf(
            Track(id = "recent_skip_me", title = "Recent", artist = "SDM"),
            Track(id = "a1", title = "A1", artist = "SDM"),
            Track(id = "a2", title = "A2", artist = "SDM"),
            Track(id = "a3", title = "A3", artist = "SDM"),
            Track(id = "b1", title = "B1", artist = "Gazo"),
            Track(id = "c1", title = "C1", artist = "Ninho"),
            Track(id = "d1", title = "D1", artist = "Werenoi"),
            Track(id = "e1", title = "E1", artist = "Hamza"),
            Track(id = "f1", title = "F1", artist = "Leto")
        )

        val mix = RecommendationEngine.buildSmartMix(
            candidates = candidates,
            seed = seed,
            state = state,
            likedTracks = liked,
            playLog = emptyList(),
            dislikedIds = emptySet(),
            limit = 8,
            nowMs = t0
        )

        assertTrue(mix.isNotEmpty())
        assertFalse(mix.any { it.id == "recent_skip_me" })
        for (i in 1 until mix.size) {
            val prevArtist = RecommendationEngine.primaryArtist(mix[i - 1])
            val curArtist = RecommendationEngine.primaryArtist(mix[i])
            assertTrue("Adjacent tracks shared artist: $prevArtist", prevArtist != curArtist)
        }
    }

    @Test
    fun parseSearchJsonHandlesNestedSongsOnlyResponse() {
        val raw = """
            {
              "contents": {
                "tabbedSearchResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicShelfRenderer": {
                              "contents": [{
                                "musicResponsiveListItemRenderer": {
                                  "playlistItemData": { "videoId": "vid123" },
                                  "flexColumns": [
                                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Mélo Décalé" }] } } },
                                    { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [
                                      { "text": "Tiakola", "navigationEndpoint": { "browseEndpoint": { "browseId": "UC123", "browseEndpointContextSupportedConfigs": { "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" } } } } },
                                      { "text": " • " },
                                      { "text": "BDLM Vol. 1", "navigationEndpoint": { "browseEndpoint": { "browseId": "MPREb_1", "browseEndpointContextSupportedConfigs": { "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ALBUM" } } } } },
                                      { "text": " • 2:36" }
                                    ] } } }
                                  ]
                                }
                              }]
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()

        val tracks = YouTubeClient.parseSearchJson(JSONObject(raw))
        assertEquals(1, tracks.size)
        assertEquals("vid123", tracks[0].id)
        assertEquals("Mélo Décalé", tracks[0].title)
        assertEquals("Tiakola", tracks[0].artist)
        assertEquals("UC123", tracks[0].artistId)
        assertEquals("BDLM Vol. 1", tracks[0].album)
        assertEquals(156, tracks[0].seconds)
    }

    @Test
    fun parseSearchAllJsonReadsCardAndItemSectionRenderers() {
        val raw = """
            {
              "contents": {
                "tabbedSearchResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [
                            {
                              "musicCardShelfRenderer": {
                                "title": { "runs": [{ "text": "Tiakola", "navigationEndpoint": { "browseEndpoint": { "browseId": "UCTIAK" } } }] },
                                "subtitle": { "runs": [{ "text": "Artiste" }] }
                              }
                            },
                            {
                              "itemSectionRenderer": {
                                "contents": [
                                  {
                                    "musicResponsiveListItemRenderer": {
                                      "navigationEndpoint": { "browseEndpoint": { "browseId": "UCTIAK", "browseEndpointContextSupportedConfigs": { "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" } } } },
                                      "flexColumns": [
                                        { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Tiakola" }] } } },
                                        { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Artiste" }] } } }
                                      ]
                                    }
                                  },
                                  {
                                    "musicResponsiveListItemRenderer": {
                                      "navigationEndpoint": { "browseEndpoint": { "browseId": "MPRE_ALB", "browseEndpointContextSupportedConfigs": { "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ALBUM" } } } },
                                      "flexColumns": [
                                        { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Mélo" }] } } },
                                        { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Album • Tiakola" }] } } }
                                      ]
                                    }
                                  }
                                ]
                              }
                            }
                          ]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()

        val res = YouTubeClient.parseSearchAllJson(JSONObject(raw))
        assertNotNull(res.top)
        assertEquals("UCTIAK", res.top?.id)
        assertEquals(CollectionKind.ARTIST, res.top?.kind)
        assertEquals(1, res.artists.size)
        assertEquals("Tiakola", res.artists[0].title)
        assertEquals(1, res.albums.size)
        assertEquals("Mélo", res.albums[0].title)
    }

    @Test
    fun parseListItemFallsBackToUnlinkedArtistName() {
        val raw = """
            {
              "playlistItemData": { "videoId": "vidUnlinked" },
              "flexColumns": [
                { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Mode" }] } } },
                { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "KARDO, 3robi • 3:05" }] } } }
              ]
            }
        """.trimIndent()
        val t = YouTubeClient.parseListItem(JSONObject(raw))
        assertNotNull(t)
        assertEquals("KARDO, 3robi", t?.artist)
        assertEquals(185, t?.seconds)
    }

    @Test
    fun pickFormatPrefersOpus48kHzForZsQuality() {
        val stream = ResolvedStream(
            formats = listOf(
                AudioFormat(139, "https://example.com/139", "AAC", 48, 22050, 0L, false),
                AudioFormat(140, "https://example.com/140", "AAC", 128, 44100, 0L, false),
                AudioFormat(249, "https://example.com/249", "Opus", 48, 48000, 0L, false),
                AudioFormat(251, "https://example.com/251", "Opus", 132, 48000, 0L, false)
            ),
            loudnessDb = -2.0,
            expiresAtMs = System.currentTimeMillis() + 3600_000L,
            durationSeconds = 180.0
        )

        val zsPicked = YouTubeClient.pickFormat(stream, AudioQuality.ZS, isCellular = false)
        assertEquals(251, zsPicked?.first?.itag)
        assertEquals(AudioQuality.ZS, zsPicked?.second)

        val lowPicked = YouTubeClient.pickFormat(stream, AudioQuality.LOW, isCellular = true)
        assertEquals(249, lowPicked?.first?.itag)
        assertEquals(AudioQuality.LOW, lowPicked?.second)
    }

    @Test
    fun appUpdaterSemverComparisonWorks() {
        assertTrue(AppUpdater.isNewerVersion("v0.0.4", "0.0.3"))
        assertTrue(AppUpdater.isNewerVersion("0.1.0", "0.0.9"))
        assertFalse(AppUpdater.isNewerVersion("0.0.3", "0.0.3"))
        assertFalse(AppUpdater.isNewerVersion("0.0.2", "0.0.3"))
    }

    @Test
    fun parseSearchJsonDeduplicatesTrackIds() {
        val raw = """
            {
              "items": [
                {
                  "musicResponsiveListItemRenderer": {
                    "playlistItemData": { "videoId": "dup123" },
                    "flexColumns": [
                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Titre A" }] } } },
                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Artiste A • 2:30" }] } } }
                    ]
                  }
                },
                {
                  "musicResponsiveListItemRenderer": {
                    "playlistItemData": { "videoId": "dup123" },
                    "flexColumns": [
                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Titre A (Doublon)" }] } } },
                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Artiste A • 2:30" }] } } }
                    ]
                  }
                },
                {
                  "musicResponsiveListItemRenderer": {
                    "playlistItemData": { "videoId": "uniq456" },
                    "flexColumns": [
                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Titre B" }] } } },
                      { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Artiste B • 3:00" }] } } }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val parsed = YouTubeClient.parseSearchJson(JSONObject(raw))
        assertEquals(2, parsed.size)
        assertEquals(listOf("dup123", "uniq456"), parsed.map { it.id })
    }

    @Test
    fun offlineModelsSerializeFormatAndFilterCorrectly() {
        assertEquals("0 Mo", formatStorageBytes(0L))
        assertTrue(formatStorageBytes(5_242_880L).startsWith("5"))
        assertTrue(formatStorageBytes(1_610_612_736L).contains("Go"))

        val track = Track(id = "off1", title = "Ciel Noir", artist = "Damso", seconds = 195)
        val entry = OfflineTrackEntry(
            track = track,
            audioFileName = "off1.m4a",
            coverFileName = "off1.cover.jpg",
            lyricsFileName = "off1.lyrics.json",
            codec = "AAC",
            kbps = 256,
            sampleRate = 44100,
            quality = AudioQuality.ZS,
            audioBytes = 3_000_000L,
            coverBytes = 40_000L,
            lyricsBytes = 800L
        )
        assertEquals(3_040_800L, entry.totalBytes)

        val jsonCodec = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val index = OfflineLibraryIndex(schemaVersion = 1, entries = listOf(entry))
        val decodedIndex = jsonCodec.decodeFromString<OfflineLibraryIndex>(jsonCodec.encodeToString(index))
        assertEquals(1, decodedIndex.entries.size)
        assertEquals("off1", decodedIndex.entries[0].track.id)

        val lyrics = LyricsResult(synced = listOf(LyricLine(0, 2.5, "Ligne")), plain = "Ligne")
        val decodedLyrics = jsonCodec.decodeFromString<LyricsResult>(jsonCodec.encodeToString(lyrics))
        assertEquals("Ligne", decodedLyrics.synced?.firstOrNull()?.text)

        val hits = OfflineRepository.filterOfflineTracks(listOf(entry), "damso")
        assertEquals(listOf("off1"), hits.map { it.id })
    }

    @Test
    fun playerStateAndClockDefaultsAreDecoupled() {
        val state = PlayerUiState()
        val clock = PlaybackClockState(currentTimeSec = 42.5, durationSec = 210.0)
        assertEquals(1, state.trackSlideDirection)
        assertFalse(state.isBuffering)
        assertEquals(42.5, clock.currentTimeSec, 0.001)
        assertEquals(210.0, clock.durationSec, 0.001)
    }

    @Test
    fun discographyHelperCategorizesAndExtractsYears() {
        assertEquals(2024, DiscographyHelper.extractYear("Album • 2024"))
        assertEquals(2026, DiscographyHelper.extractYear("Single (2026)"))
        assertEquals(null, DiscographyHelper.extractYear("Sans date"))

        val solo = Track(id = "t1", title = "Intro", artist = "Damso", artists = listOf(TrackArtist("Damso", "ar1")))
        val feat = Track(
            id = "t2",
            title = "Duo (feat. Hamza)",
            artist = "Damso, Hamza",
            artists = listOf(TrackArtist("Damso", "ar1"), TrackArtist("Hamza", "ar2"))
        )
        assertFalse(DiscographyHelper.isFeatTrack(solo))
        assertTrue(DiscographyHelper.isFeatTrack(feat))

        val album24 = CollectionItem(id = "alb1", title = "QALF", subtitle = "Album • 2024", kind = CollectionKind.ALBUM)
        val single26 = CollectionItem(id = "sgl1", title = "Nouveau", subtitle = "Single • 2026", kind = CollectionKind.ALBUM)
        val featCol = CollectionItem(id = "ft1", title = "Invité", subtitle = "EP • 2022", kind = CollectionKind.ALBUM)
        val page = ArtistPage(
            id = "ar1",
            name = "Damso",
            subtitle = "Artiste",
            thumbnail = "",
            radioVideoId = null,
            radioPlaylistId = null,
            topSongs = listOf(solo, feat),
            shelves = listOf(
                Shelf(id = "sh1", title = "Albums", collections = listOf(album24)),
                Shelf(id = "sh2", title = "Singles & EP", collections = listOf(single26)),
                Shelf(id = "sh3", title = "Apparaît sur", collections = listOf(featCol))
            )
        )
        val discog = DiscographyHelper.categorize(page)
        assertEquals(listOf("alb1"), discog.albumsAndEPs.map { it.id })
        assertEquals(listOf("sgl1"), discog.singles.map { it.id })
        assertEquals(listOf("ft1"), discog.appearsOnCollections.map { it.id })
        assertEquals("sgl1", discog.latestRelease?.id)

        val grouped = DiscographyHelper.byYear(listOf(featCol, album24, single26))
        assertEquals(listOf("2026", "2024", "2022"), grouped.map { it.first })
    }

    @Test
    fun playlistTransferParsersAndExporterRoundtrip() {
        val csv = """
            Track Name,Artist Name(s),Duration (ms)
            "Macarena","Damso",205000
            "Amour","Orelsan, Ninho",180000
        """.trimIndent()
        val csvDraft = PlaylistTransferParser.parseCSV(csv, "Exportify Test")
        assertEquals(2, csvDraft.tracks.size)
        assertEquals("Macarena", csvDraft.tracks[0].title)
        assertEquals("Damso", csvDraft.tracks[0].artist)
        assertEquals(205, csvDraft.tracks[0].durationSeconds)

        val m3u = """
            #EXTM3U
            #PLAYLIST:Mes Classiques
            #EXTINF:198,Ninho - Jef
            https://example.com/1
        """.trimIndent()
        val m3uDraft = PlaylistTransferParser.parseM3U(m3u, "Fallback")
        assertEquals("Mes Classiques", m3uDraft.name)
        assertEquals(1, m3uDraft.tracks.size)
        assertEquals("Jef", m3uDraft.tracks[0].title)
        assertEquals("Ninho", m3uDraft.tracks[0].artist)
        assertEquals(198, m3uDraft.tracks[0].durationSeconds)

        val pl = LocalPlaylist(
            id = "pl1",
            title = "Nuit Bleue",
            tracks = listOf(Track(id = "v1", title = "Vibe", artist = "SCH", seconds = 190))
        )
        val liked = listOf(Track(id = "v2", title = "Feu", artist = "PLK", seconds = 175))
        val encodedJson = PlaylistExporter.encodeJson(listOf(pl), liked)
        val decodedJsonDrafts = PlaylistTransferParser.parseJSON(encodedJson, "Export")
        assertTrue(decodedJsonDrafts.any { it.name == "Nuit Bleue" && it.tracks.firstOrNull()?.title == "Vibe" })
        assertTrue(decodedJsonDrafts.any { it.tracks.any { tr -> tr.title == "Feu" } })

        val encodedM3u = PlaylistExporter.encodeM3U(listOf(pl), liked)
        assertTrue(encodedM3u.contains("#EXTINF:190,SCH - Vibe"))
    }

    @Test
    fun playlistLinkImporterDetectsProvidersAndDurations() {
        val sp = PlaylistLinkImporter.detectProviderAndId("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc")
        assertNotNull(sp)
        assertEquals(PlaylistProvider.SPOTIFY, sp!!.first)
        assertEquals("37i9dQZF1DXcBWIGoYBM5M", sp.second)

        val dz = PlaylistLinkImporter.detectProviderAndId("https://www.deezer.com/fr/playlist/123456789")
        assertNotNull(dz)
        assertEquals(PlaylistProvider.DEEZER, dz!!.first)
        assertEquals("123456789", dz.second)

        val am = PlaylistLinkImporter.detectProviderAndId("https://music.apple.com/fr/playlist/top-100/pl.u-12345")
        assertNotNull(am)
        assertEquals(PlaylistProvider.APPLE_MUSIC, am!!.first)

        assertEquals(204, PlaylistLinkImporter.parseIsoDuration("PT3M24S"))
        assertEquals(3725, PlaylistLinkImporter.parseIsoDuration("PT1H2M5S"))
    }

    @Test
    fun featExtractionCleanSubtitleAndRadarFreshnessWork() {
        val feats = ArtistParser.extractFeaturedArtists("Hans Kazan 2.0 (avec Leto et La Mano 1.9)")
        assertEquals(listOf("Leto", "La Mano 1.9"), feats)

        val hk = Track(id = "hk1", title = "Hans Kazan 2.0 (avec Leto et La Mano 1.9)", artist = "Dopebwoy", artistId = "UCd")
        assertEquals(listOf("Dopebwoy", "Leto", "La Mano 1.9"), hk.resolvedArtists.map { it.name })

        val singleCol = CollectionItem(id = "MPREs1", kind = CollectionKind.ALBUM, title = "Hans Kazan 2.0", subtitle = "Single · 2026")
        assertEquals("Single · 2026", singleCol.displaySubtitle)
        assertEquals("Single", DiscographyHelper.releaseTypeLabel(singleCol))

        val nowMs = System.currentTimeMillis()
        assertEquals("Sorti aujourd'hui", DiscographyHelper.relativeDateLabel(nowMs, 2026, nowMs))
        val old2022Ms = nowMs - 4L * 365L * 86_400_000L
        assertFalse(DiscographyHelper.isWithinFreshnessWindow(old2022Ms, 2022, maxDays = 30, nowMs = nowMs))
        assertFalse(DiscographyHelper.isWithinFreshnessWindow(null, 2022, maxDays = 30, nowMs = nowMs))
        assertTrue(DiscographyHelper.isWithinFreshnessWindow(nowMs, 2026, maxDays = 30, nowMs = nowMs))
    }

    @Test
    fun audioVersionFilterPrefersStudioOverOfficialClipAndParsesTopSong() {
        assertTrue(AudioVersionFilter.isClipTitle("Hans Kazan 2.0 (Clip Officiel)"))
        assertTrue(AudioVersionFilter.isClipTitle("Track (Official Music Video)"))
        assertFalse(AudioVersionFilter.isClipTitle("Hans Kazan 2.0 (Official Audio)"))
        assertEquals("Hans Kazan 2.0", AudioVersionFilter.cleanTitle("Hans Kazan 2.0 (Clip Officiel)"))

        val clip = Track(
            id = "clip1",
            title = "Hans Kazan 2.0 (Clip Officiel)",
            artist = "Dopebwoy",
            thumbnail = "https://i.ytimg.com/vi/clip1/hqdefault.jpg",
            isMusicVideo = true
        )
        val studio = Track(
            id = "atv1",
            title = "Hans Kazan 2.0",
            artist = "Dopebwoy",
            album = "Hans Kazan 2.0",
            albumId = "MPREs1",
            thumbnail = "https://lh3.googleusercontent.com/art1=w544-h544",
            isMusicVideo = false
        )
        val ranked = AudioVersionFilter.filterAndRankStudio(listOf(clip, studio), "Hans Kazan 2.0")
        assertEquals(listOf("atv1"), ranked.map { it.id })

        val cardSongJson = """
            {
              "contents": {
                "tabbedSearchResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicCardShelfRenderer": {
                              "title": {
                                "runs": [{
                                  "text": "Nouveau Son",
                                  "navigationEndpoint": {
                                    "watchEndpoint": {
                                      "videoId": "newVid99",
                                      "watchEndpointMusicSupportedConfigs": {
                                        "watchEndpointMusicConfig": { "musicVideoType": "MUSIC_VIDEO_TYPE_ATV" }
                                      }
                                    }
                                  }
                                }]
                              },
                              "subtitle": { "runs": [{ "text": "Artiste Test" }] }
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()
        val parsed = YouTubeClient.parseSearchAllJson(JSONObject(cardSongJson))
        assertEquals("newVid99", parsed.songs.firstOrNull()?.id)
        assertFalse(parsed.songs.first().isMusicVideo)

        assertEquals(
            "hans kazan leto la mano",
            AudioVersionFilter.coreSearchQuery("hans kazan le remix avec leto et la mano")
        )
        val russRemix = Track(
            id = "6SvQqnP7LcI",
            title = "Hans Kazan (Remix) (avec Russ Millions et ArrDee)",
            artist = "Dopebwoy",
            album = "Hans Kazan",
            albumId = "MPREb_EIzlKYtfmU3",
            thumbnail = "https://yt3.googleusercontent.com/art=w544-h544",
            isMusicVideo = false
        )
        val reyukUgc = Track(
            id = "pSQa-HOYXMU",
            title = "Hans Kazan ft. LaMano1.9 , Leto (REMIX)",
            artist = "Reyuk",
            thumbnail = "https://i.ytimg.com/vi/pSQa-HOYXMU/hqdefault.jpg",
            isMusicVideo = true
        )
        val hans20Atv = Track(
            id = "v-cmwrv4gSE",
            title = "Hans Kazan 2.0 (avec Leto et La Mano 1.9)",
            artist = "Dopebwoy",
            album = "Hans Kazan",
            albumId = "MPREb_EIzlKYtfmU3",
            thumbnail = "https://yt3.googleusercontent.com/art2=w544-h544",
            isMusicVideo = false
        )
        val rankedHK = AudioVersionFilter.filterAndRankStudio(
            listOf(reyukUgc, russRemix, hans20Atv),
            "hans kazan le remix avec leto et la mano"
        )
        assertEquals("v-cmwrv4gSE", rankedHK.firstOrNull()?.id)
        assertFalse(rankedHK.any { it.id == "pSQa-HOYXMU" })
    }

    @Test
    fun collabDedupStrictReleaseDatesAndLosslessQualityWork() {
        val merged = ArtistParser.merge(
            listOf(TrackArtist("PLK & Hamza", null)),
            listOf(TrackArtist("Hamza", "UC_HAMZA"))
        )
        assertEquals(listOf("PLK", "Hamza"), merged.map { it.name })
        assertEquals("UC_HAMZA", merged[1].browseId)

        val nowMs = System.currentTimeMillis()
        val oneDayMs = 86_400_000L
        val yesterdayMs = nowMs - oneDayMs
        val threeDaysAgoMs = nowMs - 3L * oneDayMs

        assertTrue(DiscographyHelper.isReleasedToday(nowMs, "", nowMs))
        assertFalse(DiscographyHelper.isReleasedToday(yesterdayMs, "", nowMs))
        assertFalse(DiscographyHelper.isReleasedToday(threeDaysAgoMs, "", nowMs))
        assertFalse(DiscographyHelper.isReleasedToday(null, "Single · 2026", nowMs))
        assertEquals(
            ReleaseBadge.NONE,
            DiscographyHelper.isRecentDrop("Single · 2026", 2026, isTopItem = true, nowMs = nowMs)
        )
        assertEquals("Sorti hier", DiscographyHelper.relativeDateLabel(yesterdayMs, 2026, nowMs))
        val rel3 = DiscographyHelper.relativeDateLabel(threeDaysAgoMs, 2026, nowMs)
        assertTrue("Unexpected 3-day label: $rel3", rel3 == "Sorti vendredi" || rel3 == "Sorti il y a 3 jours")

        val losslessStream = ResolvedStream(
            formats = listOf(
                AudioFormat(140, "https://example.com/140", "AAC", 130, 44100, 2000L, false),
                AudioFormat(774, "https://example.com/774", "Opus", 256, 48000, 4000L, false),
                AudioFormat(901, "https://example.com/flac", "FLAC", 1411, 48000, 18000L, false, bitDepth = 24)
            ),
            loudnessDb = -3.0,
            expiresAtMs = nowMs + 3600_000L
        )
        val pickedLossless = YouTubeClient.pickFormat(losslessStream, AudioQuality.ZS, isCellular = false)
        assertEquals("FLAC", pickedLossless?.first?.codec)
        assertEquals(24, pickedLossless?.first?.bitDepth)

        val highBitrateStream = ResolvedStream(
            formats = listOf(
                AudioFormat(140, "https://example.com/140", "AAC", 130, 44100, 2000L, false),
                AudioFormat(774, "https://example.com/774", "Opus", 256, 48000, 4000L, false)
            ),
            loudnessDb = -3.0,
            expiresAtMs = nowMs + 3600_000L
        )
        val pickedHigh = YouTubeClient.pickFormat(highBitrateStream, AudioQuality.ZS, isCellular = false)
        assertEquals(774, pickedHigh?.first?.itag)
        assertEquals(256, pickedHigh?.first?.kbps)

        val flacMeta = StreamMeta(AudioQuality.ZS, AudioQuality.ZS, "FLAC", 1411, 48000, "Wi-Fi", bitDepth = 24)
        assertEquals("FLAC · 24-bit / 48 kHz", flacMeta.honestBadgeText)
        val opusMeta = StreamMeta(AudioQuality.ZS, AudioQuality.ZS, "Opus", 256, 48000, "Wi-Fi")
        assertEquals("Opus 256 kbps · 48 kHz", opusMeta.honestBadgeText)
    }

    @Test
    fun v0075ExtractorStrictDedupFridayKeyAndBackupWork() {
        val clip = Track("d-clip", "Vampire (Clip officiel)", "Favé", seconds = 181, thumbnail = "https://i.ytimg.com/vi/d-clip/hqdefault.jpg", isMusicVideo = true)
        val viz = Track("d-viz", "Vampire (Visualizer)", "Favé", seconds = 182, thumbnail = "https://i.ytimg.com/vi/d-viz/hqdefault.jpg")
        val lyrics = Track("d-lyr", "Vampire (Lyrics)", "Favé", seconds = 180, thumbnail = "https://i.ytimg.com/vi/d-lyr/hqdefault.jpg")
        val official = Track("d-off", "Vampire", "Favé", album = "Vampire - Single", seconds = 181, thumbnail = "https://lh3.googleusercontent.com/cover=w544-h544")
        val deduped = AudioVersionFilter.deduplicateTracks(listOf(clip, viz, lyrics, official), preserveOrder = true)
        assertEquals(1, deduped.size)
        assertEquals("d-off", deduped[0].id)
        assertEquals("Vampire", deduped[0].title)

        val altDur = Track("d-live", "Vampire", "Favé", album = "Vampire Live", seconds = 215, thumbnail = "https://lh3.googleusercontent.com/cover2=w544-h544")
        assertEquals(2, AudioVersionFilter.deduplicateTracks(listOf(official, altDur), preserveOrder = true).size)
        assertEquals("Fin Décembre", AudioVersionFilter.cleanTitle("Fin Décembre (Lyrics)"))
        assertTrue(AudioVersionFilter.isOfficialSquareThumb("https://lh3.googleusercontent.com/abc=w544-h544"))
        assertTrue(AudioVersionFilter.isVideoThumb("https://i.ytimg.com/vi/abc/hqdefault.jpg"))

        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        assertEquals("2026-12-18", DiscographyHelper.fridayWeekKey(fmt.parse("2026-12-18")!!.time))
        assertEquals("2026-12-18", DiscographyHelper.fridayWeekKey(fmt.parse("2026-12-19")!!.time))
        assertEquals("2026-12-11", DiscographyHelper.fridayWeekKey(fmt.parse("2026-12-17")!!.time))

        val stream = ResolvedStream(
            formats = listOf(
                AudioFormat(234, "https://example.com/hls", "AAC HLS", 128, 44100, 0L, true),
                AudioFormat(140, "https://example.com/140", "AAC", 128, 44100, 2000L, false),
                AudioFormat(774, "https://example.com/774", "Opus", 256, 48000, 4000L, false)
            ),
            loudnessDb = -2.0,
            expiresAtMs = System.currentTimeMillis() + 3600_000L
        )
        val picked = app.zsound.android.data.ZsoundAudioExtractor.pickFormat(stream, AudioQuality.ZS, isCellular = false)
        assertEquals(774, picked?.first?.itag)
        assertEquals("Opus", picked?.first?.codec)

        val backup = app.zsound.android.data.BackupManager.buildPortableBackup(
            library = app.zsound.android.data.LibraryPayload(likes = listOf(official)),
            prefs = app.zsound.android.data.UserPrefs(eqEnabled = true, eqPreset = app.zsound.android.player.EQPreset.HIP_HOP),
            downloadedTracks = listOf(official)
        )
        val encoded = kotlinx.serialization.json.Json.encodeToString(app.zsound.android.data.ZsoundPortableBackup.serializer(), backup)
        val decoded = app.zsound.android.data.BackupManager.decodeBackup(encoded)
        assertNotNull(decoded)
        assertEquals(1, decoded?.downloadedTrackManifest?.size)
        assertEquals("hip_hop", decoded?.preferences?.eqPreset)
    }

    @Test
    fun parseSearchAllIncludesTopArtistAndBestArtistMatchPreventsDuplicates() {
        val raw = """
            {
              "contents": {
                "tabbedSearchResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [
                            {
                              "musicCardShelfRenderer": {
                                "title": { "runs": [{ "text": "Niska", "navigationEndpoint": { "browseEndpoint": { "browseId": "UC2ISePqOr39OQ90kNN1WLjA" } } }] },
                                "subtitle": { "runs": [{ "text": "Artiste" }] },
                                "thumbnail": { "musicThumbnailRenderer": { "thumbnail": { "thumbnails": [{ "url": "https://yt3.googleusercontent.com/niska=w120-h120-p-l90-rj" }] } } }
                              }
                            },
                            {
                              "itemSectionRenderer": {
                                "contents": [
                                  {
                                    "musicResponsiveListItemRenderer": {
                                      "navigationEndpoint": { "browseEndpoint": { "browseId": "UCBNTNHPngOpC-yeC8VpAPJQ", "browseEndpointContextSupportedConfigs": { "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" } } } },
                                      "flexColumns": [
                                        { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Ninho" }] } } },
                                        { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Artiste" }] } } }
                                      ],
                                      "thumbnail": { "musicThumbnailRenderer": { "thumbnail": { "thumbnails": [{ "url": "https://yt3.googleusercontent.com/ninho=w120-h120-l90-rj" }] } } }
                                    }
                                  },
                                  {
                                    "musicResponsiveListItemRenderer": {
                                      "navigationEndpoint": { "browseEndpoint": { "browseId": "UCfUa7vrSP4lQFBC7iGGVOSA", "browseEndpointContextSupportedConfigs": { "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" } } } },
                                      "flexColumns": [
                                        { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Klas Wahl and Anders Niska" }] } } },
                                        { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Artiste" }] } } }
                                      ],
                                      "thumbnail": { "musicThumbnailRenderer": { "thumbnail": { "thumbnails": [{ "url": "https://yt3.googleusercontent.com/klas=w120-h120-l90-rj" }] } } }
                                    }
                                  }
                                ]
                              }
                            }
                          ]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()

        val res = YouTubeClient.parseSearchAllJson(JSONObject(raw))
        assertEquals("UC2ISePqOr39OQ90kNN1WLjA", res.top?.id)
        assertEquals("UC2ISePqOr39OQ90kNN1WLjA", res.artists.firstOrNull()?.id)
        assertEquals(
            "UC2ISePqOr39OQ90kNN1WLjA",
            ArtistParser.bestArtistMatch("Niska", res.top, res.artists)?.id
        )

        val ninhoOnly = CollectionItem("UCBNTNHPngOpC-yeC8VpAPJQ", CollectionKind.ARTIST, "Ninho", "Artiste", "https://yt3.googleusercontent.com/ninho=w120-h120-l90-rj")
        val klasOnly = CollectionItem("UCfUa7vrSP4lQFBC7iGGVOSA", CollectionKind.ARTIST, "Klas Wahl and Anders Niska", "Artiste", "https://yt3.googleusercontent.com/klas=w120-h120-l90-rj")
        assertNull(ArtistParser.bestArtistMatch("Niska", null, listOf(ninhoOnly, klasOnly)))

        assertEquals(
            ArtistParser.canonicalThumbKey("https://yt3.googleusercontent.com/abc=w120-h120-p-l90-rj"),
            ArtistParser.canonicalThumbKey("https://yt3.googleusercontent.com/abc=w1080-h1080-l90-rj")
        )
        assertTrue(ArtistParser.namesMatch("La Mano 1.9", "La Mano 19"))
        assertTrue(ArtistParser.namesMatch("Niska - Topic", "Niska"))

        val maman = Track(
            id = "maman-vid",
            title = "Maman ne le sait pas (avec Niska)",
            artist = "Ninho",
            artistId = "UCBNTNHPngOpC-yeC8VpAPJQ",
            artists = listOf(TrackArtist("Ninho", "UCBNTNHPngOpC-yeC8VpAPJQ"))
        )
        val resolved = maman.resolvedArtists
        assertEquals(2, resolved.size)
        assertEquals("Ninho", resolved[0].name)
        assertEquals("UCBNTNHPngOpC-yeC8VpAPJQ", resolved[0].browseId)
        assertEquals("Niska", resolved[1].name)
        assertNull(resolved[1].browseId)
    }

    @Test
    fun zeroLoadingAudioCacheLruAndFastFallbackWorkCorrectly() {
        val entries = listOf(
            app.zsound.android.data.LruCacheEntry("old", 400L, 100L),
            app.zsound.android.data.LruCacheEntry("mid", 350L, 200L),
            app.zsound.android.data.LruCacheEntry("new", 300L, 300L)
        )
        val (kept, evicted) = app.zsound.android.data.AudioDiskCache.computeLruEvictions(entries, 700L)
        assertEquals(listOf("new", "mid"), kept.map { it.id })
        assertEquals(listOf("old"), evicted.map { it.id })

        val stream = ResolvedStream(
            formats = listOf(
                AudioFormat(141, "https://example.com/141", "AAC", 256, 48000, 8000L, false),
                AudioFormat(140, "https://example.com/140", "AAC", 128, 44100, 4000L, false),
                AudioFormat(249, "https://example.com/249", "Opus", 50, 48000, 1500L, false)
            ),
            loudnessDb = -1.0,
            expiresAtMs = System.currentTimeMillis() + 3600_000L
        )
        val fallback = app.zsound.android.data.ZsoundAudioExtractor.pickFastFallbackFormat(stream, excludingItag = 141)
        assertEquals(140, fallback?.itag)
        assertEquals(600_000L, app.zsound.android.data.ZsoundAudioExtractor.REFRESH_MARGIN_MS)
    }

    @Test
    fun audioCacheCapsAndKeysAreSafe() {
        assertEquals(listOf(1024, 2048, 5120), listOf(1024, 2048, 5120).map(AudioDiskCache::normalizeCapMb))
        assertEquals(1024, AudioDiskCache.normalizeCapMb(500))
        assertEquals(AudioDiskCache.DEFAULT_MAX_MB, AudioDiskCache.normalizeCapMb(-1))

        val aac = AudioFormat(141, "https://example.com/141", "AAC", 256, 48000, 8000L, false)
        assertFalse(AudioDiskCache.cacheKey("id", aac) == AudioDiskCache.cacheKey("id", aac.copy(itag = 140)))

        val cached = CachedFormat(141, "AAC", 256, 48000, null, 180.0, AudioQuality.ZS, -3.0)
        val restored = Json.decodeFromString<CachedFormat>(Json.encodeToString(cached))
        assertEquals(cached, restored)
        assertEquals(AudioDiskCache.cacheKey("id", aac), AudioDiskCache.cacheKey("id", restored.toAudioFormat()))

        val meta = StreamMeta(AudioQuality.AUTO, AudioQuality.ZS, "AAC", 256, 48000, StreamMeta.CACHE_LABEL)
        assertTrue(meta.isCached && meta.isZsQuality)
    }

    @Test
    fun lufsGainIsClamped() {
        assertEquals(1f, ZsQualityDspMath.lufsNormalizationGain(null), 0.0001f)
        assertEquals(1.995f, ZsQualityDspMath.lufsNormalizationGain(-20.0), 0.01f)
        assertEquals(0.251f, ZsQualityDspMath.lufsNormalizationGain(30.0), 0.01f)
    }

    @Test
    fun zsProcessorOutputsLimitedFloat() {
        fun run(enhance: Boolean, gain: Float): List<Float> {
            val processor = ZsQualityAudioProcessor().apply {
                enhancementEnabled = enhance
                boost = gain
            }
            val out = processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
            assertEquals(C.ENCODING_PCM_FLOAT, out.encoding)
            processor.flush()
            val input = ByteBuffer.allocateDirect(4_800 * 2).order(ByteOrder.nativeOrder())
            repeat(4_800) { input.putShort(if ((it / 48) % 2 == 0) 32_000 else -32_000) }
            input.flip()
            processor.queueInput(input)
            val floats = processor.output.asFloatBuffer()
            return List(floats.remaining()) { floats.get() }
        }

        val limited = run(enhance = true, gain = 2f)
        assertEquals(4_800, limited.size)
        assertTrue(limited.all { abs(it) <= ZsQualityDspMath.LIMITER_CEILING + 0.001f })
        // Switched off: the samples go through untouched.
        assertTrue(run(enhance = false, gain = 1f).all { abs(abs(it) - 32_000 / 32_768f) < 0.0001f })
    }

    @Test
    fun zsProfilesAndFadeIn() {
        assertEquals(ZsQualityProfile.DEEP_BASS, ZsQualityProfile.fromKey("deep_bass"))
        assertEquals(ZsQualityProfile.SIGNATURE, ZsQualityProfile.fromKey(null))
        val processor = ZsQualityAudioProcessor().apply {
            enhancementEnabled = true
            profile = ZsQualityProfile.NATURAL
        }
        processor.configure(AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_FLOAT))
        processor.flush()
        val input = ByteBuffer.allocateDirect(4 * 2_000).order(ByteOrder.nativeOrder())
        repeat(2_000) { input.putFloat(0.5f) }
        input.flip()
        processor.queueInput(input)
        val out = processor.output.asFloatBuffer()
        // 12 ms fade-in starts near silence, then the Natural profile leaves the level untouched.
        assertTrue(out.get(0) < 0.01f)
        assertEquals(0.5f, out.get(1_999), 0.001f)
        assertEquals(0.0, processor.trailingSilenceSec, 0.0)

        // 3 s of digital silence is reported; one audible sample resets it.
        val silent = ByteBuffer.allocateDirect(4 * 144_000).order(ByteOrder.nativeOrder())
        repeat(144_000) { silent.putFloat(0.0002f) }
        silent.flip()
        processor.queueInput(silent)
        assertEquals(3.0, processor.trailingSilenceSec, 0.001)
        val loud = ByteBuffer.allocateDirect(4 * 10).order(ByteOrder.nativeOrder())
        repeat(10) { loud.putFloat(0.3f) }
        loud.flip()
        processor.queueInput(loud)
        assertEquals(0.0, processor.trailingSilenceSec, 0.0)
    }

    @Test
    fun gaplessBoundaryKeepsTheLevelAndTakesTheNextBoost() {
        val processor = ZsQualityAudioProcessor().apply { profile = ZsQualityProfile.NATURAL }
        fun play(level: Float): Float {
            val input = ByteBuffer.allocateDirect(4 * 100).order(ByteOrder.nativeOrder())
            repeat(100) { input.putFloat(level) }
            input.flip()
            processor.queueInput(input)
            return processor.output.asFloatBuffer().get(0)
        }
        processor.configure(AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_FLOAT))
        processor.flush()
        play(0.2f)
        processor.nextBoost = 2f
        // Next track of the playlist: no fade-in, and its own boost from the first sample.
        processor.queueEndOfStream()
        processor.flush()
        assertEquals(0.4f, play(0.2f), 0.001f)
        // A seek fades in again.
        processor.flush()
        assertTrue(play(0.2f) < 0.01f)
    }

    @Test
    fun silentEndAndLocalFileLength() {
        assertTrue(ZsTrackDuration.endsOnSilence(165.0, 237.0, 164, 1.3))
        assertFalse(ZsTrackDuration.endsOnSilence(100.0, 237.0, 164, 9.0))
        assertFalse(ZsTrackDuration.endsOnSilence(260.0, 300.0, 300, 2.0))
        assertTrue(ZsTrackDuration.endsOnSilence(260.0, 300.0, 300, 2.5))
        // Local files: the official song, an older clip download, a doubled M4A length.
        assertEquals(164.2, ZsTrackDuration.resolve(237, null, 164.2, 164.0), 0.0)
        assertEquals(236.8, ZsTrackDuration.resolve(237, null, 236.8, 164.0), 0.0)
        assertEquals(164.0, ZsTrackDuration.resolve(164, null, 328.4), 0.0)
    }

    @Test
    fun blankTailStopsAtTheOfficialEnd() {
        assertEquals(164.0, ZsTrackDuration.trueEnd(237.0, 164)!!, 0.0)
        assertEquals(166.4, ZsTrackDuration.trueEnd(166.4, 164)!!, 0.0)
        assertEquals(237.0, ZsTrackDuration.trueEnd(237.0, 0)!!, 0.0) // no official length: nothing is cut
        assertNull(ZsTrackDuration.trueEnd(null, 164))
        assertEquals(164.2, ZsTrackDuration.resolve(237, null, 164.2), 0.0) // shorter local file is right
    }

    @Test
    fun officialMetadataReplacesTheClipOnes() {
        val clip = Track(
            "clip-meta", "Politie (Clip officiel)", "Chaine", seconds = 237,
            thumbnail = "https://i.ytimg.com/vi/x/hqdefault.jpg", isMusicVideo = true
        )
        val song = Track("song-meta", "Politie", "Artiste", album = "Album", seconds = 164, thumbnail = "https://lh3.googleusercontent.com/a=w544-h544")
        ZsOfficialAudio.remember(clip.id, song.id, 164.2, song)
        val shown = ZsOfficialAudio.display(clip)
        assertEquals(listOf("clip-meta", "Politie", "Artiste", song.thumbnail), listOf(shown.id, shown.title, shown.artist, shown.thumbnail))
        assertEquals(164, shown.seconds) // the length of what plays, not the clip's
        assertEquals(shown, ZsOfficialAudio.display(shown))
        assertEquals(song, ZsOfficialAudio.display(song))
        ZsOfficialAudio.clear()
    }

    @Test
    fun alteredVersionsAreLeftOut() {
        assertEquals(setOf("spedup", "reverb"), AudioVersionFilter.versionTags("Politie (Sped Up + Reverb)"))
        assertTrue(AudioVersionFilter.versionTags("Alive, Discover Olive").isEmpty())
        assertTrue(AudioVersionFilter.isUnwantedVersion("Politie (slowed)", "politie"))
        assertFalse(AudioVersionFilter.isUnwantedVersion("Politie (slowed)", "politie slowed"))
        assertEquals("Politie", AudioVersionFilter.cleanTitle("Politie [Audio]"))
        assertEquals("Politie", AudioVersionFilter.cleanTitle("Politie (HD)"))
    }

    @Test
    fun officialSongIsRememberedPerTrack() {
        val saved = ZsOfficialAudio.Ref("song1", 164.2, Track("song1", "Politie", "Artiste", seconds = 164))
        assertEquals(saved, ZsOfficialAudio.decode(ZsOfficialAudio.encode(saved)))
        assertNull(ZsOfficialAudio.decode("song1|164.2")) // 0.0.10.2 entry without metadata: looked up again
        assertNull(ZsOfficialAudio.decode(""))
        assertNull(ZsOfficialAudio.decode(null))
        ZsOfficialAudio.remember("clip-check", "song1", 164.2)
        assertEquals("song1", ZsOfficialAudio.idFor("clip-check"))
        assertEquals(164.2, ZsOfficialAudio.replacedSeconds("clip-check"), 0.0)
        assertEquals("other", ZsOfficialAudio.idFor("other"))
        ZsOfficialAudio.clear()
    }

    @Test
    fun manualQueueGoesFirstAndMoves() {
        fun t(id: String) = Track(id = id, title = id, artist = "A")
        val state = PlayerUiState(queue = listOf(t("cur"), t("p1"), t("m1"), t("p2"), t("m2")), index = 0, manualIds = setOf("m1", "m2"))
        val (manual, next) = state.upcomingSplit()
        assertEquals(listOf("m1", "m2"), manual.map { it.id })
        assertEquals(listOf("p1", "p2"), next.map { it.id })
        assertEquals(setOf("m2"), prunedManualIds(state.queue, 2, state.manualIds))
        assertEquals(listOf("b", "c", "a"), listOf("a", "b", "c").movedTo(0, 2))
        assertEquals(listOf("c", "a", "b"), listOf("a", "b", "c").movedTo(2, 0))
    }

    @Test
    fun addingToTheQueueNeverDoublesNorReplaces() {
        fun t(id: String, title: String = id) = Track(id = id, title = title, artist = "A", seconds = 200)
        val state = PlayerUiState(
            queue = listOf(t("cur"), t("m1"), t("p1"), t("p2")), index = 0, current = t("cur"), manualIds = setOf("m1")
        )
        fun ids(track: Track, first: Boolean) = state.enqueued(track, first).map { it.id }
        assertEquals(listOf("cur", "m1", "new", "p1", "p2"), ids(t("new"), false))
        assertEquals(listOf("cur", "new", "m1", "p1", "p2"), ids(t("new"), true))
        assertEquals(listOf("cur", "m1", "p2", "p1"), ids(t("p2"), false)) // moved, not doubled
        assertEquals(listOf("cur", "m1", "x", "p2"), ids(t("x", "p1 (Clip officiel)"), false)) // same song, other id
        assertEquals(listOf("cur", "m1", "cur", "p1", "p2"), ids(t("cur"), false)) // heard again later
    }

    @Test
    fun shuffleOffKeepsTheTracksAddedByHand() {
        fun t(id: String) = Track(id = id, title = id, artist = "A")
        val original = listOf(t("a"), t("b"), t("c"), t("d"))
        val shuffled = PlayerUiState(
            queue = listOf(t("c"), t("b"), t("m"), t("d"), t("a"), t("radio")), index = 1, current = t("b"), manualIds = setOf("m")
        )
        val (queue, index) = shuffled.unshuffled(original)
        assertEquals(listOf("a", "b", "m", "c", "d", "radio"), queue.map { it.id })
        assertEquals("b", queue[index].id)
        // The current track itself was added by hand: it is not in the original order.
        val (queue2, index2) = shuffled.copy(index = 2, current = t("m"), manualIds = emptySet()).unshuffled(original)
        assertEquals("m", queue2[index2].id)
        assertEquals(listOf("c", "b", "m", "a", "d", "radio"), queue2.map { it.id })
    }

    @Test
    fun clipsFindTheirStudioVersionInTheCatalog() {
        val art = "https://lh3.googleusercontent.com/a"
        fun song(id: String, title: String, artist: String, sec: Int) = Track(id, title, artist, album = "Album", seconds = sec, thumbnail = art)
        fun clip(title: String, artist: String) = Track("clip", title, artist, seconds = 226, isMusicVideo = true)
        assertTrue(AudioVersionFilter.isStudioVersionOf(song("s", "DES PIGES", "Ninho", 136), clip("DES PIGES", "Ninho")))
        assertTrue(AudioVersionFilter.isStudioVersionOf(song("s", "GROKUWA", "Gazo", 190), clip("GAZO - GROKUWA", "Gazo")))
        assertTrue(
            AudioVersionFilter.isStudioVersionOf(
                song("s", "Mobali (avec Benash et Damso)", "Siboy", 209), clip("Mobali (Clip Officiel) (feat. Benash & Damso)", "Siboy")
            )
        )
        assertFalse(AudioVersionFilter.isStudioVersionOf(song("s", "DIE", "Gazo", 241), clip("DIEGO", "Gazo")))
        assertFalse(AudioVersionFilter.isStudioVersionOf(song("s", "Politie (Remix)", "A", 200), clip("Politie", "A")))
        assertFalse(AudioVersionFilter.isStudioVersionOf(song("s", "Politie", "B", 200), clip("Politie", "A")))
    }

    @Test
    fun sameSongIsListedOnce() {
        fun t(id: String, title: String, sec: Int, artist: String = "A") = Track(id, title, artist, seconds = sec)
        val list = listOf(t("1", "Titre", 180), t("2", "Titre (Clip officiel)", 182), t("3", "Titre", 240), t("1", "Titre", 180), t("4", "\u611b", 180), t("5", "\u5922", 180))
        assertEquals(listOf("1", "3", "4", "5"), AudioVersionFilter.newSongs(list).map { it.id })
        assertEquals(listOf("3"), AudioVersionFilter.newSongs(list.take(3), existing = listOf(t("9", "Titre", 181))).map { it.id })
    }

    @Test
    fun audioRequestsAlwaysAskForARange() {
        assertTrue(YouTubeClient.needsRangeHeader("rr3---sn-4g5e6nz7.googlevideo.com", null))
        assertFalse(YouTubeClient.needsRangeHeader("rr3---sn-4g5e6nz7.googlevideo.com", "bytes=100-"))
        assertFalse(YouTubeClient.needsRangeHeader("music.youtube.com", null))
    }

    @Test
    fun clipResolvesToItsOfficialSong() {
        fun row(id: String, type: String) =
            """{"videoId":"$id","navigationEndpoint":{"watchEndpoint":{"watchEndpointMusicSupportedConfigs":{"watchEndpointMusicConfig":{"musicVideoType":"$type"}}}}}"""
        fun next(items: String) = JSONObject(
            """{"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{"watchNextTabbedResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"musicQueueRenderer":{"content":{"playlistPanelRenderer":{"contents":[$items]}}}}}}]}}}}}"""
        )
        // YouTube Music pairs the clip with its official song (Titre / Vidéo switch).
        val paired = next(
            """{"playlistPanelVideoWrapperRenderer":{"primaryRenderer":{"playlistPanelVideoRenderer":${row("clip1", "MUSIC_VIDEO_TYPE_OMV")}},"counterpart":[{"counterpartRenderer":{"playlistPanelVideoRenderer":${row("song1", "MUSIC_VIDEO_TYPE_ATV")}}}]}}"""
        )
        assertEquals("song1", YouTubeClient.officialSongId(paired, "clip1"))
        assertEquals("song1", YouTubeClient.officialSongId(paired, "song1"))
        val lone = next("""{"playlistPanelVideoRenderer":${row("ugc1", "MUSIC_VIDEO_TYPE_UGC")}}""")
        assertNull(YouTubeClient.officialSongId(lone, "ugc1"))
    }

    @Test
    fun realLengthIsKeptAndLongStreamsAskForOfficialAudio() {
        // The real length is never shortened.
        assertEquals(237.0, ZsTrackDuration.resolve(164, 237.0, null), 0.0)
        assertEquals(165.4, ZsTrackDuration.resolve(164, 165.2, 165.4), 0.0)
        // POLITIE-like case: a 237 s stream for a 164 s song is not the official audio.
        assertTrue(ZsTrackDuration.needsOfficialAudio(164, 237.0))
        assertFalse(ZsTrackDuration.needsOfficialAudio(164, 166.0))
        assertFalse(ZsTrackDuration.needsOfficialAudio(0, 237.0))
    }

    @Test
    fun pseudoIsCleanedShownAndSavedInTheBackup() {
        assertEquals("Alex D", ZsPseudo.clean("  Alex \n  D "))
        assertEquals(ZsPseudo.MAX_LENGTH, ZsPseudo.clean("a".repeat(60)).length)
        assertEquals("a".repeat(23), ZsPseudo.clean("a".repeat(23) + "\uD83C\uDFB5"))
        assertEquals("É", ZsPseudo.initial("· éric"))
        assertNull(ZsPseudo.initial(""))
        assertEquals("Bonsoir, Alex", ZsPseudo.greeting(21, "Alex"))
        assertEquals("Bonjour", ZsPseudo.greeting(9, ""))
        val backup = BackupManager.buildPortableBackup(LibraryPayload(), UserPrefs(pseudo = "Alex"), emptyList())
        assertEquals("Alex", backup.preferences?.pseudo)
        assertNull(BackupManager.decodeBackup("""{"preferences":{"autoplay":true}}""")?.preferences?.pseudo)
    }

    @Test
    fun cleanTrackTitleAndOfficialTrackResolverWork() {
        assertEquals("Hans Kazan 2.0", AudioVersionFilter.cleanTrackTitle("Hans Kazan 2.0 (avec Leto et La Mano 1.9)"))
        assertEquals("Titre", AudioVersionFilter.cleanTrackTitle("Titre [avec Niska] (Official Video)"))
        assertEquals("Song", AudioVersionFilter.cleanTrackTitle("Song (feat. Artist B)"))
        assertEquals("Song", AudioVersionFilter.cleanTrackTitle("Song (ft. Artist C) - Topic"))
        assertEquals("Song", AudioVersionFilter.cleanTrackTitle("Song (with Artist D) [Official Audio]"))
        assertEquals("Song", AudioVersionFilter.cleanTrackTitle("Song feat. Artist E (Clip officiel)"))
        assertEquals("Danse avec moi", AudioVersionFilter.cleanTrackTitle("Danse avec moi"))

        val maman = Track(id = "fd1", title = "Maman ne le sait pas (avec Niska)", artist = "Ninho", seconds = 190)
        assertEquals("Maman ne le sait pas", maman.displayTitle)
        assertEquals("Ninho, Niska", maman.artistLine)

        assertTrue(AudioVersionFilter.isUnwantedVersion("Song (Remix)", "song"))
        assertFalse(AudioVersionFilter.isUnwantedVersion("Song (Remix)", "song remix"))
        assertTrue(AudioVersionFilter.isUnwantedVersion("Song (Live)", "song"))
        assertTrue(AudioVersionFilter.isUnwantedVersion("Song (Mashup)", "song"))
        assertTrue(AudioVersionFilter.isUnwantedVersion("Song (Paroles)", "song"))
        assertTrue(AudioVersionFilter.isUnwantedVersion("Song (Instrumental)", "song"))

        assertTrue(OfficialTrackResolver.matchesOfficialDuration(185, 180))
        assertFalse(OfficialTrackResolver.matchesOfficialDuration(190, 180))
        assertTrue(OfficialTrackResolver.isSuspiciousCandidate(Track("v1", "Song", "A", seconds = 180, thumbnail = "https://i.ytimg.com/vi/x/hqdefault.jpg"), "song"))
        assertTrue(OfficialTrackResolver.isCacheEntryStale(Track("v2", "Song (Clip officiel)", "A", seconds = 220, isMusicVideo = true), 220.0))
    }
}
