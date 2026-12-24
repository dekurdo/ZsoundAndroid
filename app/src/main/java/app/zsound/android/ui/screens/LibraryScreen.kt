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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zsound.android.data.LibraryPayload
import app.zsound.android.model.CollectionItem
import app.zsound.android.model.CollectionKind
import app.zsound.android.model.LocalPlaylist
import app.zsound.android.model.Track
import app.zsound.android.model.formatStorageBytes
import app.zsound.android.model.sizedThumb
import app.zsound.android.ui.components.OfflineUiSnapshot
import app.zsound.android.ui.components.TrackRow
import app.zsound.android.ui.theme.CategoryTileIcon
import app.zsound.android.ui.theme.ZSPalette
import app.zsound.android.ui.theme.darkLiquidGlass
import app.zsound.android.ui.viewmodel.LibraryFilter
import coil.compose.AsyncImage

@Composable
fun LibraryScreen(
    library: LibraryPayload,
    filter: LibraryFilter,
    offlineTracks: List<Track>,
    offlineBytes: Long,
    offlineUi: OfflineUiSnapshot,
    likedIds: Set<String>,
    currentTrackId: String?,
    bottomPadding: Dp,
    palette: ZSPalette,
    onFilterChange: (LibraryFilter) -> Unit,
    onCreatePlaylist: () -> Unit,
    onImportPlaylist: () -> Unit,
    onOpenDownloads: () -> Unit,
    onPlayOfflineTrack: (Track, Int) -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenLiked: () -> Unit,
    onOpenPlaylist: (LocalPlaylist) -> Unit,
    onOpenCollection: (CollectionItem) -> Unit
) {
    val savedPlaylists = library.saved.filter { it.kind == CollectionKind.PLAYLIST }
    val savedAlbums = library.saved.filter { it.kind == CollectionKind.ALBUM }
    val savedArtists = library.saved.filter { it.kind == CollectionKind.ARTIST }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Bibliothèque",
                color = palette.textPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onImportPlaylist,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(palette.cardFillStrong)
            ) {
                Icon(Icons.Filled.Download, contentDescription = "Importer une playlist", tint = palette.accentLight)
            }
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = onCreatePlaylist,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(palette.cardFillStrong)
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Nouvelle playlist", tint = palette.textPrimary)
            }
        }
        Spacer(modifier = Modifier.height(10.dp))

        val chips = rememberLazyListState()
        LaunchedEffect(filter) { chips.animateScrollToItem(filter.ordinal) }
        LazyRow(
            state = chips,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(LibraryFilter.entries) { item ->
                val selected = item == filter
                Box(
                    modifier = (if (selected) {
                        Modifier
                            .clip(CircleShape)
                            .background(palette.accent)
                    } else {
                        Modifier.darkLiquidGlass(cornerRadius = 999.dp, palette = palette)
                    })
                        .clickable { onFilterChange(item) }
                        .padding(horizontal = 15.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = item.label,
                        color = if (selected) Color.White else palette.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (filter == LibraryFilter.ALL || filter == LibraryFilter.DOWNLOADS) {
                item(key = "downloads_row") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.cardFill)
                            .clickable(onClick = onOpenDownloads)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CategoryTileIcon(
                            icon = Icons.Rounded.ArrowDownward,
                            size = 54.dp,
                            cornerRadius = 10.dp,
                            iconSize = 22.dp,
                            palette = palette
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Téléchargements",
                                color = palette.textPrimary,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${offlineTracks.size} titre${if (offlineTracks.size > 1) "s" else ""} · ${formatStorageBytes(offlineBytes)}",
                                color = palette.textMuted,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }
            }

            if (filter == LibraryFilter.DOWNLOADS) {
                if (offlineTracks.isEmpty()) {
                    item(key = "dl_empty_lib") {
                        Text(
                            text = "Télécharge des titres, albums ou playlists avec ↓ pour les retrouver ici sans connexion.",
                            color = palette.textMuted,
                            fontSize = 13.5.sp,
                            modifier = Modifier.padding(vertical = 20.dp, horizontal = 8.dp)
                        )
                    }
                } else {
                    itemsIndexed(offlineTracks, key = { idx, t -> "dl_${idx}_${t.id}" }) { idx, track ->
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
                            onPlay = { onPlayOfflineTrack(track, idx) },
                            onMore = { onTrackMore(track) }
                        )
                    }
                }
            }

            if (filter == LibraryFilter.ALL || filter == LibraryFilter.PLAYLISTS) {
                item(key = "liked_tracks") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.cardFill)
                            .clickable(onClick = onOpenLiked)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CategoryTileIcon(
                            icon = Icons.Rounded.Favorite,
                            size = 54.dp,
                            cornerRadius = 10.dp,
                            iconSize = 22.dp,
                            palette = palette
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Titres likés",
                                color = palette.textPrimary,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Playlist · ${library.likes.size} titre${if (library.likes.size > 1) "s" else ""}",
                                color = palette.textMuted,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }

                itemsIndexed(library.playlists, key = { idx, it -> "lp_${idx}_${it.id}" }) { _, pl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onOpenPlaylist(pl) }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val thumb = pl.tracks.firstOrNull()?.thumbnail
                        if (!thumb.isNullOrBlank()) {
                            AsyncImage(
                                model = sizedThumb(thumb, 180),
                                contentDescription = pl.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.cardFillStrong)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.cardFillStrong),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.AutoMirrored.Filled.QueueMusic, null, tint = palette.textMuted)
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pl.title,
                                color = palette.textPrimary,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Playlist · ${pl.tracks.size} titre${if (pl.tracks.size > 1) "s" else ""}",
                                color = palette.textMuted,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }
            }

            val savedToShow = when (filter) {
                LibraryFilter.ALL -> library.saved
                LibraryFilter.DOWNLOADS -> emptyList()
                LibraryFilter.PLAYLISTS -> savedPlaylists
                LibraryFilter.ALBUMS -> savedAlbums
                LibraryFilter.ARTISTS -> savedArtists
            }
            if (savedToShow.isEmpty() && (filter == LibraryFilter.ALBUMS || filter == LibraryFilter.ARTISTS)) {
                item(key = "saved_empty") {
                    Text(
                        text = if (filter == LibraryFilter.ALBUMS) "Enregistre un album pour le retrouver ici." else "Suis un artiste depuis sa page pour le retrouver ici.",
                        color = palette.textMuted,
                        fontSize = 13.5.sp,
                        modifier = Modifier.padding(vertical = 20.dp, horizontal = 8.dp)
                    )
                }
            }
            itemsIndexed(savedToShow, key = { idx, it -> "sv_${idx}_${it.kind.name}_${it.id}" }) { _, col ->
                val isArtist = col.kind == CollectionKind.ARTIST
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onOpenCollection(col) }
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = sizedThumb(col.thumbnail, 180),
                        contentDescription = col.zsDisplayTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(if (isArtist) CircleShape else RoundedCornerShape(10.dp))
                            .background(palette.cardFillStrong)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = col.zsDisplayTitle,
                            color = palette.textPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = col.kind.labelFR,
                            color = palette.textMuted,
                            fontSize = 12.5.sp
                        )
                    }
                }
            }
        }
    }
}
