package app.zsound.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.zsound.android.data.LibraryPayload
import app.zsound.android.data.YouTubeClient
import app.zsound.android.model.ArtistDiscographyCategory
import app.zsound.android.model.ArtistPage
import app.zsound.android.model.ArtistParser
import app.zsound.android.model.CollectionItem
import app.zsound.android.model.CollectionKind
import app.zsound.android.model.CollectionPage
import app.zsound.android.model.DiscographyHelper
import app.zsound.android.model.MoodItem
import app.zsound.android.model.ReleaseBadge
import app.zsound.android.model.ReleaseRadarItem
import app.zsound.android.model.Shelf
import app.zsound.android.model.Track
import app.zsound.android.model.TrackArtist
import app.zsound.android.model.ZSEditorial
import app.zsound.android.model.ZSMix
import app.zsound.android.model.sizedThumb
import app.zsound.android.ui.components.BatchOfflineDownloadButton
import app.zsound.android.ui.components.OfflineUiSnapshot
import app.zsound.android.ui.components.ShelfSection
import app.zsound.android.ui.components.ShimmerBox
import app.zsound.android.ui.components.TrackRow
import app.zsound.android.ui.theme.CategoryTileIcon
import app.zsound.android.ui.theme.DominantColorCache
import app.zsound.android.ui.theme.ZSPalette
import app.zsound.android.ui.theme.ZsoundLogoMark
import app.zsound.android.ui.theme.colorFromHex
import coil.compose.AsyncImage

@Composable
fun CollectionDetailScreen(
    item: CollectionItem,
    isSaved: Boolean,
    likedIds: Set<String>,
    librarySaved: List<CollectionItem> = emptyList(),
    radarMatch: ReleaseRadarItem? = null,
    currentTrackId: String?,
    offlineUi: OfflineUiSnapshot,
    bottomPadding: Dp,
    palette: ZSPalette,
    onBack: () -> Unit,
    onToggleSave: (CollectionItem) -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onDownloadBatch: (List<Track>) -> Unit,
    onPlayTracks: (List<Track>, Int, String, Boolean?) -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenArtistCredit: (TrackArtist) -> Unit = {}
) {
    val context = LocalContext.current
    var page by remember(item.id) { mutableStateOf<CollectionPage?>(null) }
    var isLoading by remember(item.id) { mutableStateOf(true) }
    var errorMsg by remember(item.id) { mutableStateOf<String?>(null) }
    var retryToken by remember(item.id) { mutableStateOf(0) }
    var ambientColor by remember(item.id) { mutableStateOf<Color?>(null) }

    LaunchedEffect(item.id, retryToken) {
        isLoading = true
        errorMsg = null
        if (item.thumbnail.isNotBlank()) {
            DominantColorCache.extract(context, item.thumbnail)?.let { ambientColor = it }
        }
        val res = runCatching { YouTubeClient.collection(item) }
        res.onSuccess { fetched ->
            page = fetched
            isLoading = false
            if (fetched == null) {
                errorMsg = "Contenu indisponible."
            } else {
                val t = fetched.thumbnail.ifBlank { item.thumbnail }
                if (t.isNotBlank()) {
                    DominantColorCache.extract(context, t)?.let { ambientColor = it }
                }
            }
        }.onFailure { err ->
            isLoading = false
            errorMsg = err.message ?: "Erreur réseau"
        }
    }

    val tracks = page?.tracks.orEmpty()
    val displayTitle = item.zsDisplayTitle

    Column(modifier = Modifier.fillMaxSize()) {
        TopBackBar(title = displayTitle, palette = palette, onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "col_header") {
                val thumb = page?.thumbnail?.ifBlank { item.thumbnail } ?: item.thumbnail
                val credits = page?.resolvedArtists.orEmpty()
                val headerGlow = ambientColor ?: palette.accent
                val isToday = DiscographyHelper.isReleasedToday(
                    radarMatch?.releaseDateMs,
                    page?.subtitle ?: item.subtitle
                )
                val cleanType = DiscographyHelper.releaseTypeLabel(item, trackCount = tracks.size.takeIf { it > 0 })
                val yearText = radarMatch?.releaseYear?.toString()
                    ?: DiscographyHelper.extractYear("${page?.subtitle.orEmpty()} ${item.subtitle}")?.toString()
                val totalDuration = formatTotalDurationText(tracks)
                val tracksText = if (tracks.size == 1) "1 titre" else "${tracks.size} titres"

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0.0f to headerGlow.copy(alpha = if (palette.isAmoled) 0.56f else 0.62f),
                                0.52f to headerGlow.copy(alpha = if (palette.isAmoled) 0.20f else 0.26f),
                                1.0f to palette.bg
                            )
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(216.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.cardFillStrong)
                            ) {
                                AsyncImage(
                                    model = sizedThumb(thumb, 600),
                                    contentDescription = displayTitle,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            if (item.isEditorialZS) {
                                                scaleX = 1.07f
                                                scaleY = 1.07f
                                            }
                                        }
                                )
                                if (item.isEditorialZS) {
                                    ZsoundLogoMark(
                                        size = 30.dp,
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(10.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = displayTitle,
                            color = palette.textPrimary,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Start
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        if (credits.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val usedAvatarKeys = HashSet<String>().apply {
                                        val coverKey = ArtistParser.canonicalThumbKey(thumb)
                                        if (coverKey.isNotEmpty()) add(coverKey)
                                    }
                                    credits.take(4).forEachIndexed { idx, credit ->
                                        val candidateThumb = librarySaved.firstOrNull {
                                            it.kind == CollectionKind.ARTIST && (
                                                (!credit.browseId.isNullOrBlank() && it.id == credit.browseId) ||
                                                    ArtistParser.namesMatch(it.title, credit.name)
                                                )
                                        }?.thumbnail
                                        val savedThumb = candidateThumb?.takeIf { url ->
                                            val key = ArtistParser.canonicalThumbKey(url)
                                            key.isNotEmpty() && usedAvatarKeys.add(key)
                                        }
                                        Box(
                                            modifier = Modifier
                                                .offset(x = (-7 * idx).dp)
                                                .zIndex((10 - idx).toFloat())
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFF18181D))
                                                .border(1.6.dp, palette.bg, CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (!savedThumb.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = sizedThumb(savedThumb, 96),
                                                    contentDescription = credit.name,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize().clip(CircleShape)
                                                )
                                            } else {
                                                Text(
                                                    text = ArtistParser.initials(credit.name),
                                                    color = Color.White,
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                                val avatarOverlapShift = if (credits.size > 1) (-((credits.take(4).size - 1) * 7) + 8).dp else 8.dp
                                Spacer(modifier = Modifier.width(avatarOverlapShift.coerceAtLeast(4.dp)))
                                credits.forEachIndexed { idx, credit ->
                                    if (idx > 0) {
                                        Text(
                                            text = " • ",
                                            color = palette.textMuted,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Text(
                                        text = credit.name,
                                        color = palette.textPrimary,
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable { onOpenArtistCredit(credit) }
                                            .padding(vertical = 2.dp, horizontal = 2.dp)
                                    )
                                }
                            }
                        } else if (!page?.artist.isNullOrBlank()) {
                            Text(
                                text = page?.artist.orEmpty(),
                                color = palette.textPrimary,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Start
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isToday) {
                                Text(
                                    text = "Aujourd'hui · Dernière sortie",
                                    color = palette.accentLight,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = " · ",
                                    color = palette.textMuted,
                                    fontSize = 12.5.sp
                                )
                            }
                            val metaParts = if (isToday) {
                                listOf(cleanType, tracksText, totalDuration)
                            } else {
                                listOf(cleanType, yearText.orEmpty(), tracksText, totalDuration)
                            }.filter { it.isNotBlank() }
                            Text(
                                text = metaParts.joinToString(" · "),
                                color = palette.textMuted,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { onToggleSave(item) }) {
                                Icon(
                                    imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                                    contentDescription = "Sauvegarder",
                                    tint = if (isSaved) palette.accentLight else palette.textPrimary
                                )
                            }
                            BatchOfflineDownloadButton(
                                tracks = tracks,
                                offlineUi = offlineUi,
                                palette = palette,
                                onDownloadBatch = onDownloadBatch,
                                onCancelDownload = onCancelDownload
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            OutlinedButton(
                                onClick = {
                                    if (tracks.isNotEmpty()) onPlayTracks(tracks, 0, displayTitle, true)
                                },
                                enabled = tracks.isNotEmpty(),
                                shape = CircleShape
                            ) {
                                Icon(Icons.Filled.Shuffle, null, tint = palette.textPrimary)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Aléatoire", color = palette.textPrimary)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    if (tracks.isNotEmpty()) onPlayTracks(tracks, 0, displayTitle, false)
                                },
                                enabled = tracks.isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                                shape = CircleShape
                            ) {
                                Icon(Icons.Filled.PlayArrow, null, tint = Color.White)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Lire", color = Color.White, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            if (isLoading) {
                items(5, key = { "cs_$it" }) {
                    ShimmerBox(
                        palette = palette,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(56.dp)
                    )
                }
            } else if (!errorMsg.isNullOrBlank() && tracks.isEmpty()) {
                item(key = "col_error") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(errorMsg.orEmpty(), color = palette.textSecondary)
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = { retryToken++ },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                            shape = CircleShape
                        ) {
                            Text("Réessayer", color = Color.White)
                        }
                    }
                }
            } else {
                itemsIndexed(tracks, key = { idx, t -> "${idx}_${t.id}" }) { idx, track ->
                    TrackRow(
                        track = track,
                        indexLabel = "${idx + 1}",
                        isActive = track.id == currentTrackId,
                        isLiked = likedIds.contains(track.id),
                        palette = palette,
                        offlineUi = offlineUi,
                        onDownload = onDownloadTrack,
                        onCancelDownload = onCancelDownload,
                        onDeleteDownload = onDeleteDownload,
                        onPlay = { onPlayTracks(tracks, idx, displayTitle, null) },
                        onMore = { onTrackMore(track) },
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun ArtistDetailScreen(
    artistId: String,
    initialName: String,
    isSaved: Boolean,
    listenCount: Int,
    likedIds: Set<String>,
    libraryTracks: List<Track>,
    currentTrackId: String?,
    offlineUi: OfflineUiSnapshot,
    bottomPadding: Dp,
    palette: ZSPalette,
    onBack: () -> Unit,
    onToggleSave: (CollectionItem) -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onPlayTracks: (List<Track>, Int, String, Boolean?) -> Unit,
    onStartArtistMix: (Track, List<Track>, String) -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenCollection: (CollectionItem) -> Unit,
    onOpenArtistCredit: (TrackArtist) -> Unit
) {
    var page by remember(artistId) { mutableStateOf<ArtistPage?>(null) }
    var isLoading by remember(artistId) { mutableStateOf(true) }
    var errorMsg by remember(artistId) { mutableStateOf<String?>(null) }
    var retryToken by remember(artistId) { mutableStateOf(0) }
    var selectedCategory by remember(artistId) { mutableStateOf(ArtistDiscographyCategory.ALL) }
    var groupByYear by remember(artistId) { mutableStateOf(false) }

    LaunchedEffect(artistId, retryToken) {
        page = null
        isLoading = true
        errorMsg = null
        val res = runCatching { YouTubeClient.artist(artistId) }
        res.onSuccess { fetched ->
            page = fetched
            isLoading = false
            if (fetched == null) errorMsg = "Impossible de charger la page artiste."
        }.onFailure { err ->
            isLoading = false
            errorMsg = err.message ?: "Erreur réseau"
        }
    }

    val artistName = page?.name?.trim()?.takeIf { it.isNotEmpty() && !it.equals("Artiste", ignoreCase = true) }
        ?: initialName.trim().ifBlank { "Artiste" }
    val songs = page?.topSongs.orEmpty()
    val discog = remember(page, libraryTracks) {
        page?.let { DiscographyHelper.categorize(it, extraTracks = libraryTracks) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopBackBar(title = artistName, palette = palette, onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "artist_header") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(276.dp)
                    ) {
                        AsyncImage(
                            model = sizedThumb(page?.thumbnail.orEmpty(), 900),
                            contentDescription = artistName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .background(palette.cardFillStrong)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            palette.bg.copy(alpha = 0.65f),
                                            palette.bg
                                        )
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Text(
                                text = artistName,
                                color = Color.White,
                                fontSize = 32.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subtitle = page?.subtitle.orEmpty()
                            if (subtitle.isNotBlank() || listenCount > 0) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (subtitle.isNotBlank()) {
                                        Text(subtitle, color = palette.textSecondary, fontSize = 13.sp)
                                    }
                                    if (subtitle.isNotBlank() && listenCount > 0) {
                                        Text(" · ", color = palette.textMuted, fontSize = 13.sp)
                                    }
                                    if (listenCount > 0) {
                                        Text(
                                            text = "$listenCount titre${if (listenCount > 1) "s" else ""} écouté${if (listenCount > 1) "s" else ""} chez cet artiste",
                                            color = palette.accentLight,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        item(key = "act_play") {
                            Button(
                                onClick = { if (songs.isNotEmpty()) onPlayTracks(songs, 0, artistName, false) },
                                enabled = songs.isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                                shape = CircleShape
                            ) {
                                Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Lire", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                        item(key = "act_shuffle") {
                            IconButton(
                                onClick = { if (songs.isNotEmpty()) onPlayTracks(songs, 0, artistName, true) },
                                enabled = songs.isNotEmpty(),
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(palette.cardFillStrong)
                            ) {
                                Icon(Icons.Filled.Shuffle, contentDescription = "Aléatoire", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                            }
                        }
                        item(key = "act_follow") {
                            OutlinedButton(
                                onClick = {
                                    onToggleSave(
                                        CollectionItem(
                                            id = artistId,
                                            kind = CollectionKind.ARTIST,
                                            title = artistName,
                                            thumbnail = page?.thumbnail.orEmpty()
                                        )
                                    )
                                },
                                shape = CircleShape
                            ) {
                                Text(
                                    text = if (isSaved) "Suivi" else "Suivre",
                                    color = if (isSaved) palette.accentLight else palette.textPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        val mixSeed = songs.firstOrNull() ?: discog?.featTracks?.firstOrNull()
                        if (mixSeed != null) {
                            item(key = "act_mix") {
                                OutlinedButton(
                                    onClick = {
                                        val combined = (songs + discog?.featTracks.orEmpty()).distinctBy { it.id }
                                        onStartArtistMix(mixSeed, combined, "Mix $artistName")
                                    },
                                    shape = CircleShape
                                ) {
                                    Icon(Icons.Filled.Radio, null, tint = palette.accentLight, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text("Mix Artiste", color = palette.accentLight, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            if (isLoading) {
                items(4, key = { "as_$it" }) {
                    ShimmerBox(
                        palette = palette,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(56.dp)
                    )
                }
            } else if (!errorMsg.isNullOrBlank() && songs.isEmpty()) {
                item(key = "artist_err") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(errorMsg.orEmpty(), color = palette.textSecondary)
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = { retryToken++ },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                            shape = CircleShape
                        ) {
                            Text("Réessayer", color = Color.White)
                        }
                    }
                }
            } else {
                val latest = discog?.latestRelease
                if (latest != null) {
                    item(key = "latest_release") {
                        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                            Text(
                                text = "Dernière sortie",
                                color = palette.textPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.cardFill)
                                    .border(0.8.dp, palette.edge, RoundedCornerShape(14.dp))
                                    .clickable { onOpenCollection(latest) }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = sizedThumb(latest.thumbnail, 220),
                                    contentDescription = latest.zsDisplayTitle,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(palette.cardFillStrong)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    val badgeLabel = discog.latestBadge.label
                                    if (!badgeLabel.isNullOrBlank()) {
                                        Text(
                                            text = badgeLabel,
                                            color = Color.White,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Black,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(if (discog.latestBadge == ReleaseBadge.TODAY) palette.accent else palette.cardFillStrong)
                                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                    }
                                    Text(
                                        text = latest.zsDisplayTitle,
                                        color = palette.textPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = latest.displaySubtitle,
                                        color = palette.textMuted,
                                        fontSize = 12.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = palette.textMuted)
                            }
                        }
                    }
                }

                if (songs.isNotEmpty()) {
                    item(key = "artist_top_title") {
                        Text(
                            text = "Titres populaires",
                            color = palette.textPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                    itemsIndexed(songs, key = { idx, t -> "${idx}_${t.id}" }) { idx, track ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            TrackRow(
                                track = track,
                                indexLabel = "${idx + 1}",
                                isActive = track.id == currentTrackId,
                                isLiked = likedIds.contains(track.id),
                                palette = palette,
                                offlineUi = offlineUi,
                                onDownload = onDownloadTrack,
                                onCancelDownload = onCancelDownload,
                                onDeleteDownload = onDeleteDownload,
                                onPlay = { onPlayTracks(songs, idx, artistName, null) },
                                onMore = { onTrackMore(track) },
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            if (track.resolvedArtists.size > 1) {
                                ClickableCreditsRow(
                                    track = track,
                                    currentArtistName = artistName,
                                    palette = palette,
                                    onCreditClick = onOpenArtistCredit
                                )
                            }
                        }
                    }
                }

                val hasDiscog = discog != null && (
                    discog.albumsAndEPs.isNotEmpty() || discog.singles.isNotEmpty() ||
                        discog.appearsOnCollections.isNotEmpty() || discog.featTracks.isNotEmpty()
                    )
                if (hasDiscog && discog != null) {
                    item(key = "discog_controls") {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Discographie",
                                    color = palette.textPrimary,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = groupByYear,
                                    onClick = { groupByYear = !groupByYear },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.CalendarMonth,
                                            null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = { Text("Par année", fontSize = 12.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color.White,
                                        selectedLabelColor = Color.Black,
                                        selectedLeadingIconColor = Color.Black,
                                        containerColor = Color(0xFF141418),
                                        labelColor = palette.textMuted,
                                        iconColor = palette.textMuted
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = groupByYear,
                                        borderColor = Color.White.copy(alpha = 0.07f),
                                        selectedBorderColor = Color.Transparent
                                    ),
                                    shape = CircleShape
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(ArtistDiscographyCategory.entries, key = { it.name }) { cat ->
                                    val selected = selectedCategory == cat
                                    FilterChip(
                                        selected = selected,
                                        onClick = { selectedCategory = cat },
                                        label = {
                                            Text(
                                                cat.label,
                                                fontSize = 13.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = Color.White,
                                            selectedLabelColor = Color.Black,
                                            containerColor = Color(0xFF141418),
                                            labelColor = palette.textMuted
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = selected,
                                            borderColor = Color.White.copy(alpha = 0.07f),
                                            selectedBorderColor = Color.Transparent
                                        ),
                                        shape = CircleShape
                                    )
                                }
                            }
                        }
                    }

                    if (groupByYear) {
                        val combined = when (selectedCategory) {
                            ArtistDiscographyCategory.ALL -> discog.albumsAndEPs + discog.singles + discog.appearsOnCollections
                            ArtistDiscographyCategory.ALBUMS -> discog.albumsAndEPs
                            ArtistDiscographyCategory.SINGLES -> discog.singles
                            ArtistDiscographyCategory.FEATS -> discog.appearsOnCollections
                        }
                        val yearGroups = DiscographyHelper.byYear(combined)
                        itemsIndexed(yearGroups, key = { _, (yr, _) -> "yr_$yr" }) { _, (yr, colList) ->
                            ShelfSection(
                                shelf = Shelf(id = "yr_$yr", title = yr, collections = colList),
                                currentTrackId = currentTrackId,
                                palette = palette,
                                offlineUi = offlineUi,
                                onTrackClick = { _, _, _ -> },
                                onCollectionClick = onOpenCollection
                            )
                        }
                    } else {
                        if ((selectedCategory == ArtistDiscographyCategory.ALL || selectedCategory == ArtistDiscographyCategory.ALBUMS) && discog.albumsAndEPs.isNotEmpty()) {
                            item(key = "sec_albums") {
                                ShelfSection(
                                    shelf = Shelf(id = "artist_albums", title = "Albums & EP", collections = discog.albumsAndEPs),
                                    currentTrackId = currentTrackId,
                                    palette = palette,
                                    offlineUi = offlineUi,
                                    onTrackClick = { _, _, _ -> },
                                    onCollectionClick = onOpenCollection
                                )
                            }
                        }
                        if ((selectedCategory == ArtistDiscographyCategory.ALL || selectedCategory == ArtistDiscographyCategory.SINGLES) && discog.singles.isNotEmpty()) {
                            item(key = "sec_singles") {
                                ShelfSection(
                                    shelf = Shelf(id = "artist_singles", title = "Singles", collections = discog.singles),
                                    currentTrackId = currentTrackId,
                                    palette = palette,
                                    offlineUi = offlineUi,
                                    onTrackClick = { _, _, _ -> },
                                    onCollectionClick = onOpenCollection
                                )
                            }
                        }
                        if ((selectedCategory == ArtistDiscographyCategory.ALL || selectedCategory == ArtistDiscographyCategory.FEATS) && discog.appearsOnCollections.isNotEmpty()) {
                            item(key = "sec_appears") {
                                ShelfSection(
                                    shelf = Shelf(id = "artist_appears", title = "Apparaît sur (Feats)", collections = discog.appearsOnCollections),
                                    currentTrackId = currentTrackId,
                                    palette = palette,
                                    offlineUi = offlineUi,
                                    onTrackClick = { _, _, _ -> },
                                    onCollectionClick = onOpenCollection
                                )
                            }
                        }
                    }

                    if ((selectedCategory == ArtistDiscographyCategory.ALL || selectedCategory == ArtistDiscographyCategory.FEATS) && discog.featTracks.isNotEmpty()) {
                        item(key = "feat_tracks_title") {
                            Text(
                                text = "Titres en featuring",
                                color = palette.textPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                        itemsIndexed(discog.featTracks, key = { idx, t -> "ft_${idx}_${t.id}" }) { idx, tr ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                TrackRow(
                                    track = tr,
                                    indexLabel = "${idx + 1}",
                                    isActive = tr.id == currentTrackId,
                                    isLiked = likedIds.contains(tr.id),
                                    palette = palette,
                                    offlineUi = offlineUi,
                                    onDownload = onDownloadTrack,
                                    onCancelDownload = onCancelDownload,
                                    onDeleteDownload = onDeleteDownload,
                                    onPlay = { onPlayTracks(discog.featTracks, idx, "Feats · $artistName", null) },
                                    onMore = { onTrackMore(tr) },
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                ClickableCreditsRow(
                                    track = tr,
                                    currentArtistName = artistName,
                                    palette = palette,
                                    onCreditClick = onOpenArtistCredit
                                )
                            }
                        }
                    }
                }

                itemsIndexed(discog?.otherShelves.orEmpty(), key = { idx, it -> "ashelf_${idx}_${it.id}" }) { _, shelf ->
                    ShelfSection(
                        shelf = shelf,
                        currentTrackId = currentTrackId,
                        palette = palette,
                        offlineUi = offlineUi,
                        onTrackClick = { tr, list, title ->
                            val idx = list.indexOfFirst { it.id == tr.id }.coerceAtLeast(0)
                            onPlayTracks(list.ifEmpty { listOf(tr) }, idx, title, null)
                        },
                        onCollectionClick = onOpenCollection
                    )
                }
            }
        }
    }
}

@Composable
private fun ClickableCreditsRow(
    track: Track,
    currentArtistName: String,
    palette: ZSPalette,
    onCreditClick: (TrackArtist) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(start = 52.dp, end = 16.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(track.resolvedArtists, key = { it.stableId }) { credit ->
            val isSelf = credit.name.equals(currentArtistName, ignoreCase = true)
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (isSelf) palette.cardFill else palette.accent.copy(alpha = 0.16f))
                    .clickable(enabled = !isSelf) { onCreditClick(credit) }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Person,
                    contentDescription = null,
                    tint = if (isSelf) palette.textMuted else palette.accentLight,
                    modifier = Modifier.size(11.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = credit.name,
                    color = if (isSelf) palette.textMuted else palette.accentLight,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun LocalTracksDetailScreen(
    title: String,
    subtitle: String,
    tracks: List<Track>,
    likedIds: Set<String>,
    currentTrackId: String?,
    offlineUi: OfflineUiSnapshot,
    isDownloadsScreen: Boolean = false,
    bottomPadding: Dp,
    palette: ZSPalette,
    onBack: () -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onDownloadBatch: (List<Track>) -> Unit,
    onDeleteAllDownloads: (() -> Unit)? = null,
    onPlayTracks: (List<Track>, Int, String, Boolean?) -> Unit,
    onTrackMore: (Track) -> Unit
) {
    var askClearAll by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f)) {
                TopBackBar(title = title, palette = palette, onBack = onBack)
            }
            if (isDownloadsScreen && tracks.isNotEmpty() && onDeleteAllDownloads != null) {
                IconButton(onClick = { askClearAll = true }) {
                    Icon(
                        imageVector = Icons.Filled.DeleteSweep,
                        contentDescription = "Tout supprimer",
                        tint = Color(0xFFFF6B6B)
                    )
                }
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item(key = "local_header") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (isDownloadsScreen || title == "Titres likés") {
                        CategoryTileIcon(
                            icon = if (isDownloadsScreen) Icons.Rounded.ArrowDownward else Icons.Rounded.Favorite,
                            size = 148.dp,
                            cornerRadius = 20.dp,
                            iconSize = 48.dp,
                            palette = palette
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                    }
                    Text(title, color = palette.textPrimary, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(subtitle, color = palette.textMuted, fontSize = 13.5.sp)
                    Spacer(modifier = Modifier.height(14.dp))
                    if (tracks.isNotEmpty()) Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { onPlayTracks(tracks, 0, title, false) },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                            shape = CircleShape
                        ) {
                            Icon(Icons.Filled.PlayArrow, null, tint = Color.White)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Lire", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = { onPlayTracks(tracks, 0, title, true) },
                            shape = CircleShape
                        ) {
                            Icon(Icons.Filled.Shuffle, null, tint = palette.textPrimary)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Aléatoire", color = palette.textPrimary)
                        }
                        if (!isDownloadsScreen) {
                            BatchOfflineDownloadButton(
                                tracks = tracks,
                                offlineUi = offlineUi,
                                palette = palette,
                                onDownloadBatch = onDownloadBatch,
                                onCancelDownload = onCancelDownload
                            )
                        }
                    }
                }
            }
            if (tracks.isEmpty()) {
                item(key = "dl_empty") {
                    Text(
                        text = when {
                            isDownloadsScreen -> "Télécharge tes titres, albums ou playlists avec la flèche ↓ pour les écouter sans connexion."
                            title == "Titres likés" -> "Appuie sur le cœur d'un titre pour le retrouver ici."
                            else -> "Aucun titre pour l'instant."
                        },
                        color = palette.textMuted,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 28.dp)
                    )
                }
            } else {
                itemsIndexed(tracks, key = { idx, t -> "${idx}_${t.id}" }) { idx, track ->
                    TrackRow(
                        track = track,
                        indexLabel = "${idx + 1}",
                        isActive = track.id == currentTrackId,
                        isLiked = likedIds.contains(track.id),
                        palette = palette,
                        offlineUi = offlineUi,
                        onDownload = onDownloadTrack,
                        onCancelDownload = onCancelDownload,
                        onDeleteDownload = onDeleteDownload,
                        onPlay = { onPlayTracks(tracks, idx, title, null) },
                        onMore = { onTrackMore(track) },
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
    }

    if (askClearAll && onDeleteAllDownloads != null) {
        AlertDialog(
            onDismissRequest = { askClearAll = false },
            containerColor = palette.surface,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Tout supprimer ?", fontWeight = FontWeight.Bold) },
            text = { Text("${tracks.size} titre${if (tracks.size > 1) "s" else ""} hors-ligne seront supprimés de cet appareil.") },
            confirmButton = {
                Button(
                    onClick = {
                        askClearAll = false
                        onDeleteAllDownloads()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD9383A))
                ) {
                    Text("Tout supprimer", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { askClearAll = false }) {
                    Text("Annuler", color = palette.textMuted)
                }
            }
        )
    }
}

@Composable
fun MixDetailScreen(
    mix: ZSMix,
    library: LibraryPayload,
    likedIds: Set<String>,
    currentTrackId: String?,
    offlineUi: OfflineUiSnapshot,
    bottomPadding: Dp,
    palette: ZSPalette,
    onBack: () -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onDownloadBatch: (List<Track>) -> Unit,
    onPlayTracks: (List<Track>, Int, String, Boolean?) -> Unit,
    onTrackMore: (Track) -> Unit
) {
    var tracks by remember(mix.index) { mutableStateOf<List<Track>>(emptyList()) }
    var isLoading by remember(mix.index) { mutableStateOf(true) }

    LaunchedEffect(mix.index) {
        isLoading = true
        tracks = runCatching {
            YouTubeClient.buildMix(
                seed = mix.seed,
                state = library.recommendationState,
                likedTracks = library.likes,
                playLog = library.playLog,
                dislikedIds = library.dislikedTrackIds.toSet(),
                limit = 30
            )
        }.getOrDefault(listOf(mix.seed))
        isLoading = false
    }

    LocalTracksDetailScreen(
        title = mix.title,
        subtitle = if (isLoading) "Génération du mix intelligent..." else "${mix.subtitle} · ${tracks.size} titres",
        tracks = tracks,
        likedIds = likedIds,
        currentTrackId = currentTrackId,
        offlineUi = offlineUi,
        bottomPadding = bottomPadding,
        palette = palette,
        onBack = onBack,
        onDownloadTrack = onDownloadTrack,
        onCancelDownload = onCancelDownload,
        onDeleteDownload = onDeleteDownload,
        onDownloadBatch = onDownloadBatch,
        onPlayTracks = onPlayTracks,
        onTrackMore = onTrackMore
    )
}

@Composable
fun MoodDetailScreen(
    mood: MoodItem,
    currentTrackId: String?,
    offlineUi: OfflineUiSnapshot,
    bottomPadding: Dp,
    palette: ZSPalette,
    onBack: () -> Unit,
    onPlayTrack: (Track, List<Track>, String) -> Unit,
    onOpenCollection: (CollectionItem) -> Unit
) {
    var shelves by remember(mood.params) { mutableStateOf<List<Shelf>>(emptyList()) }
    var isLoading by remember(mood.params) { mutableStateOf(true) }

    LaunchedEffect(mood.params) {
        isLoading = true
        shelves = runCatching { YouTubeClient.mood(mood.params) }.getOrDefault(emptyList())
        isLoading = false
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopBackBar(title = mood.title, palette = palette, onBack = onBack)
        if (isLoading) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(4) {
                    ShimmerBox(palette = palette, modifier = Modifier.fillMaxWidth().height(90.dp))
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                itemsIndexed(shelves, key = { idx, it -> "ms_${idx}_${it.id}" }) { _, shelf ->
                    ShelfSection(
                        shelf = shelf,
                        currentTrackId = currentTrackId,
                        palette = palette,
                        offlineUi = offlineUi,
                        onTrackClick = onPlayTrack,
                        onCollectionClick = onOpenCollection
                    )
                }
            }
        }
    }
}

@Composable
internal fun TopBackBar(
    title: String,
    palette: ZSPalette,
    onBack: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour", tint = palette.textPrimary)
        }
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatTotalDurationText(tracks: List<Track>): String {
    val totalSec = tracks.sumOf { it.seconds.coerceAtLeast(0) }
    if (totalSec <= 0) return ""
    val mins = totalSec / 60
    if (mins < 60) return "$mins min"
    val h = mins / 60
    val m = mins % 60
    return if (m == 0) "$h h" else "$h h $m min"
}
