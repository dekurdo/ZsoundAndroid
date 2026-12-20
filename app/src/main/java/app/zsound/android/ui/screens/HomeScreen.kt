package app.zsound.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zsound.android.data.LibraryPayload
import app.zsound.android.model.CollectionItem
import app.zsound.android.model.Track
import app.zsound.android.model.ZSMix
import app.zsound.android.model.sizedThumb
import app.zsound.android.ui.components.OfflineUiSnapshot
import app.zsound.android.ui.components.ShelfSection
import app.zsound.android.ui.components.ShimmerBox
import app.zsound.android.ui.components.TrackCard
import app.zsound.android.ui.theme.ZSPalette
import app.zsound.android.ui.theme.ZsoundLogoMark
import app.zsound.android.ui.theme.colorFromHex
import app.zsound.android.ui.theme.darkLiquidGlass
import app.zsound.android.ui.viewmodel.HomeUiState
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
    accountSession: app.zsound.android.data.AccountSession? = null,
    onOpenProfile: () -> Unit = {},
    onRefresh: () -> Unit,
    onDisableOffline: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenReleaseRadar: () -> Unit,
    onPlayTrack: (Track, List<Track>, String) -> Unit,
    onOpenCollection: (CollectionItem) -> Unit,
    onOpenMix: (ZSMix) -> Unit,
    onPlayMix: (ZSMix) -> Unit
) {
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Bonjour"
            in 12..17 -> "Bon après-midi"
            in 18..22 -> "Bonsoir"
            else -> "Bonne nuit"
        }
    }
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
                    ZsoundLogoMark(size = 34.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = greeting,
                        color = palette.textPrimary,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    app.zsound.android.ui.components.ProfileAvatar(
                        session = accountSession,
                        palette = palette,
                        size = 36.dp,
                        modifier = Modifier.clickable(onClick = onOpenProfile)
                    )
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Actualiser",
                            tint = palette.textMuted
                        )
                    }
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

            if (library.likes.isNotEmpty() || library.recents.isNotEmpty()) {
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
                                ForYouGlassCard(
                                    title = "Découvertes de la semaine",
                                    subtitle = "Pépites personnalisées",
                                    palette = palette,
                                    onClick = onOpenReleaseRadar
                                )
                            }
                            item(key = "fy_mix") {
                                ForYouGlassCard(
                                    title = "Mix du moment",
                                    subtitle = "Adapté à cette heure",
                                    palette = palette,
                                    onClick = { zsMixes.firstOrNull()?.let(onOpenMix) }
                                )
                            }
                            if (library.recents.isNotEmpty()) {
                                item(key = "fy_loop") {
                                    ForYouGlassCard(
                                        title = "En boucle",
                                        subtitle = "${library.recents.size.coerceAtMost(20)} titres",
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

            if (resumeTracks.isNotEmpty()) {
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
    Row(
        modifier = modifier
            .height(54.dp)
            .darkLiquidGlass(
                cornerRadius = 10.dp,
                tint = if (isActive) palette.accent else null,
                tintAlpha = if (isActive) 0.34f else null,
                borderAlpha = if (isActive) 0.30f else 0.16f,
                palette = palette
            )
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = offlineUi.coverModel(track, 160),
            contentDescription = track.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(54.dp)
                .background(palette.cardFillStrong)
        )
        Text(
            text = track.title,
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

@Composable
private fun ForYouGlassCard(
    title: String,
    subtitle: String,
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
                .darkLiquidGlass(cornerRadius = 14.dp, palette = palette)
                .padding(12.dp)
        ) {
            ZsoundLogoMark(size = 20.dp, modifier = Modifier.align(Alignment.TopStart))
            Text(
                text = title,
                color = palette.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 18.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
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
    val accent = colorFromHex(mix.accentHex)
    Column(
        modifier = Modifier
            .width(154.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen)
    ) {
        Box(
            modifier = Modifier
                .size(154.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(accent.copy(alpha = 0.35f))
        ) {
            AsyncImage(
                model = sizedThumb(mix.seed.thumbnail, 420),
                contentDescription = mix.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.35f),
                                Color.Transparent,
                                accent.copy(alpha = 0.72f)
                            )
                        )
                    )
            )
            ZsoundLogoMark(
                size = 24.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(9.dp)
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
