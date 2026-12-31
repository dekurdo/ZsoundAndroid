package app.zsound.android.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zsound.android.data.LibraryPayload
import app.zsound.android.model.CollectionItem
import app.zsound.android.model.Track
import app.zsound.android.model.ZSMix
import app.zsound.android.model.ZsPseudo
import app.zsound.android.model.sizedThumb
import app.zsound.android.ui.components.OfflineUiSnapshot
import app.zsound.android.ui.components.ProfileAvatar
import app.zsound.android.ui.components.ShelfSection
import app.zsound.android.ui.components.ShimmerBox
import app.zsound.android.ui.components.TrackCard
import app.zsound.android.ui.components.swipeToQueue
import app.zsound.android.ui.theme.ZSPalette
import app.zsound.android.ui.theme.ZsoundLogoMark
import app.zsound.android.ui.viewmodel.HomeUiState
import app.zsound.android.ui.viewmodel.LibraryFilter
import app.zsound.android.ui.viewmodel.ReleaseRadarUiState
import coil.compose.AsyncImage
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    homeState: HomeUiState,
    releaseRadarState: ReleaseRadarUiState,
    library: LibraryPayload,
    zsMixes: List<ZSMix>,
    currentTrackId: String?,
    offlineMode: Boolean,
    offlineTracks: List<Track>,
    offlineUi: OfflineUiSnapshot,
    bottomPadding: androidx.compose.ui.unit.Dp,
    palette: ZSPalette,
    pseudo: String,
    onOpenProfile: () -> Unit,
    onOpenLiked: () -> Unit,
    onOpenRecents: () -> Unit,
    onOpenLibrary: (LibraryFilter) -> Unit,
    onRefresh: () -> Unit,
    onDisableOffline: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenReleaseRadar: () -> Unit,
    onPlayTrack: (Track, List<Track>, String) -> Unit,
    onOpenCollection: (CollectionItem) -> Unit,
    onOpenMix: (ZSMix) -> Unit,
    onPlayMix: (ZSMix) -> Unit
) {
    val greeting = remember(pseudo) { ZsPseudo.greeting(Calendar.getInstance().get(Calendar.HOUR_OF_DAY), pseudo) }
    var homeFilter by remember { mutableStateOf(0) } // 0 = Tout, 1 = Musique, 2 = Mix
    val quickGridTracks = remember(library.recents, library.likes) {
        (library.recents.take(6) + library.likes).distinctBy { it.id }.take(6)
    }
    val resumeTracks = remember(library.recents, library.likes) {
        val seen = HashSet<String>()
        buildList {
            for (t in library.recents + library.likes) {
                if (seen.add(t.id)) add(t)
                if (size >= 12) break
            }
        }
    }

    PullToRefreshBox(
        isRefreshing = homeState.isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 12.dp, bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ZsoundLogoMark(size = 30.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = greeting,
                        color = palette.textPrimary,
                        fontSize = 23.sp,
                        lineHeight = 27.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    IconButton(onClick = onOpenProfile, modifier = Modifier.size(48.dp)) {
                        ProfileAvatar(palette = palette, pseudo = pseudo, size = 36.dp)
                    }
                }
            }

            item(key = "filter_pills") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Tout", "Musique", "Mix").forEachIndexed { idx, label ->
                        val selected = homeFilter == idx
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(CircleShape)
                                .background(if (selected) palette.accent else palette.cardFillStrong)
                                .border(
                                    0.7.dp,
                                    if (selected) palette.accentLight.copy(alpha = 0.35f) else palette.edge,
                                    CircleShape
                                )
                                .clickable { homeFilter = idx }
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (selected) Color.White else palette.textSecondary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            item(key = "quick_access") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickAccess(Icons.Filled.Favorite, "Titres likés", palette, onOpenLiked)
                    QuickAccess(Icons.Filled.History, "Récents", palette, onOpenRecents)
                    QuickAccess(Icons.AutoMirrored.Filled.QueueMusic, "Playlists", palette) { onOpenLibrary(LibraryFilter.PLAYLISTS) }
                    QuickAccess(Icons.Filled.Person, "Artistes", palette) { onOpenLibrary(LibraryFilter.ARTISTS) }
                }
            }

            if (offlineMode) {
                if (offlineTracks.isEmpty()) {
                    item(key = "offline_empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CloudOff,
                                contentDescription = null,
                                tint = palette.accentLight,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Aucun titre téléchargé",
                                color = palette.textPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Télécharge tes morceaux avec ↓ ou désactive le mode hors-ligne.",
                                color = palette.textMuted,
                                fontSize = 13.5.sp
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Button(
                                onClick = onDisableOffline,
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                                shape = CircleShape
                            ) {
                                Text("Désactiver le mode hors-ligne", color = Color.White, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                } else {
                    item(key = "offline_available") {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Disponibles hors-ligne",
                                    color = palette.textPrimary,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "Tout voir",
                                    color = palette.accentLight,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable(onClick = onOpenDownloads).padding(4.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                itemsIndexed(offlineTracks.take(20), key = { idx, it -> "off_${idx}_${it.id}" }) { _, t ->
                                    TrackCard(
                                        track = t,
                                        isActive = t.id == currentTrackId,
                                        palette = palette,
                                        offlineUi = offlineUi,
                                        onClick = { onPlayTrack(t, offlineTracks, "Téléchargements") }
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
            if (quickGridTracks.isNotEmpty()) {
                item(key = "quick_grid") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickGridTracks.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { t ->
                                    QuickGridCard(
                                        track = t,
                                        isActive = t.id == currentTrackId,
                                        palette = palette,
                                        offlineUi = offlineUi,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onPlayTrack(t, quickGridTracks, "Écoutés récemment") }
                                    )
                                }
                                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            if (homeFilter != 1 && (library.likes.isNotEmpty() || library.recents.isNotEmpty())) {
                item(key = "for_you_glass") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Conçu pour toi",
                            color = palette.textPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            item(key = "fy_discover") {
                                ForYouCard(
                                    title = "Découvertes de la semaine",
                                    subtitle = "Nouveautés pour toi",
                                    cover = releaseRadarState.items.firstOrNull()?.collection?.thumbnail,
                                    palette = palette,
                                    onClick = onOpenReleaseRadar
                                )
                            }
                            item(key = "fy_mix") {
                                ForYouCard(
                                    title = "Mix du moment",
                                    subtitle = "Adapté à cette heure",
                                    cover = zsMixes.firstOrNull()?.seed?.thumbnail,
                                    palette = palette,
                                    onClick = { zsMixes.firstOrNull()?.let(onOpenMix) }
                                )
                            }
                            if (library.recents.isNotEmpty()) {
                                item(key = "fy_loop") {
                                    ForYouCard(
                                        title = "En boucle",
                                        subtitle = "${library.recents.size.coerceAtMost(20)} titres",
                                        cover = library.recents.first().thumbnail,
                                        palette = palette,
                                        onClick = {
                                            val first = library.recents.first()
                                            onPlayTrack(first, library.recents.take(20), "En boucle")
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (homeFilter != 2 && resumeTracks.isNotEmpty()) {
                item(key = "reprendre") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Reprendre",
                            color = palette.textPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(resumeTracks, key = { idx, it -> "resume_${idx}_${it.id}" }) { _, t ->
                                TrackCard(
                                    track = t,
                                    isActive = t.id == currentTrackId,
                                    palette = palette,
                                    offlineUi = offlineUi,
                                    onClick = { onPlayTrack(t, resumeTracks, "Reprendre") }
                                )
                            }
                        }
                    }
                }
            }

            if (zsMixes.isNotEmpty()) {
                item(key = "zs_mixes") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Mix artistes",
                            color = palette.textPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(zsMixes, key = { idx, it -> "mix_${idx}_${it.index}" }) { _, mix ->
                                ZSMixCard(
                                    mix = mix,
                                    palette = palette,
                                    onOpen = { onOpenMix(mix) },
                                    onPlay = { onPlayMix(mix) }
                                )
                            }
                        }
                    }
                }
            }

            if (releaseRadarState.items.isNotEmpty() || releaseRadarState.isLoading) {
                item(key = "release_radar_home") {
                    ReleaseRadarSection(
                        radarState = releaseRadarState,
                        palette = palette,
                        onOpenAll = onOpenReleaseRadar,
                        onOpenDrop = onOpenCollection
                    )
                }
            }

            if (homeState.artistRecsTracks.isNotEmpty() && !homeState.artistRecsTitle.isNullOrBlank()) {
                item(key = "based_on_listens") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = homeState.artistRecsTitle,
                            color = palette.textPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(homeState.artistRecsTracks, key = { idx, it -> "rec_${idx}_${it.id}" }) { _, t ->
                                TrackCard(
                                    track = t,
                                    isActive = t.id == currentTrackId,
                                    palette = palette,
                                    offlineUi = offlineUi,
                                    onClick = {
                                        onPlayTrack(
                                            t,
                                            homeState.artistRecsTracks,
                                            homeState.artistRecsTitle
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (homeState.isLoading && homeState.shelves.isEmpty()) {
                items(3, key = { "skel_$it" }) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        ShimmerBox(palette = palette, cornerRadius = 8.dp, modifier = Modifier.width(160.dp).height(20.dp))
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            repeat(3) {
                                ShimmerBox(palette = palette, cornerRadius = 14.dp, modifier = Modifier.size(148.dp))
                            }
                        }
                    }
                }
            } else if (!homeState.errorMessage.isNullOrBlank() && homeState.shelves.isEmpty()) {
                item(key = "home_error") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = homeState.errorMessage,
                            color = palette.textSecondary,
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = onRefresh,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                            shape = CircleShape
                        ) {
                            Text("Réessayer", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            } else {
                itemsIndexed(homeState.shelves, key = { idx, it -> "shelf_${idx}_${it.id}" }) { _, shelf ->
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
            } // end !offlineMode
        }
    }
}

@Composable
private fun QuickGridCard(
    track: Track,
    isActive: Boolean,
    palette: ZSPalette,
    offlineUi: OfflineUiSnapshot,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val lastSwipeMs = remember { LongArray(1) }
    Row(
        modifier = modifier
            .swipeToQueue(track, palette) { lastSwipeMs[0] = SystemClock.uptimeMillis() }
            .height(54.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isActive) palette.accent.copy(alpha = 0.24f) else palette.cardFillStrong)
            .clickable { if (SystemClock.uptimeMillis() - lastSwipeMs[0] >= 300) onClick() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = offlineUi.coverModel(track, 160),
            contentDescription = track.displayTitle,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(54.dp)
                .background(palette.cardFillStrong)
        )
        Text(
            text = track.displayTitle,
            color = if (isActive) palette.accentLight else palette.textPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 15.sp,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
        )
    }
}

/** One-tap shortcut under the greeting; the four share the width equally. */
@Composable
private fun RowScope.QuickAccess(icon: ImageVector, label: String, palette: ZSPalette, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .weight(1f)
            .height(62.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(palette.cardFillStrong)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = palette.textPrimary, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.height(5.dp))
        Text(text = label, color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun ForYouCard(
    title: String,
    subtitle: String,
    cover: String?,
    palette: ZSPalette,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(148.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(148.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(palette.cardFillStrong),
            contentAlignment = Alignment.Center
        ) {
            if (cover.isNullOrBlank()) {
                Icon(Icons.AutoMirrored.Filled.QueueMusic, null, tint = palette.textMuted, modifier = Modifier.size(40.dp))
            } else {
                AsyncImage(
                    model = sizedThumb(cover, 420),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            color = palette.textMuted,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ZSMixCard(
    mix: ZSMix,
    palette: ZSPalette,
    onOpen: () -> Unit,
    onPlay: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(154.dp)
            .clickable(onClick = onOpen)
    ) {
        Box(
            modifier = Modifier
                .size(154.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(palette.cardFillStrong)
        ) {
            AsyncImage(
                model = sizedThumb(mix.seed.thumbnail, 420),
                contentDescription = mix.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            IconButton(
                onClick = onPlay,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(palette.accent)
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Lire ${mix.title}",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = mix.title,
            color = palette.textPrimary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = mix.subtitle,
            color = palette.textMuted,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
