package app.zsound.android.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zsound.android.model.CollectionItem
import app.zsound.android.model.CollectionKind
import app.zsound.android.model.DiscographyHelper
import app.zsound.android.model.MoodItem
import app.zsound.android.model.RecentSearchItem
import app.zsound.android.model.Track
import app.zsound.android.model.sizedThumb
import app.zsound.android.ui.components.CollectionCard
import app.zsound.android.ui.components.OfflineUiSnapshot
import app.zsound.android.ui.components.ShimmerBox
import app.zsound.android.ui.components.TrackRow
import app.zsound.android.ui.theme.GlassSurface
import app.zsound.android.ui.theme.ZSPalette
import app.zsound.android.ui.theme.colorFromHex
import app.zsound.android.ui.viewmodel.SearchFilter
import app.zsound.android.ui.viewmodel.SearchPhase
import app.zsound.android.ui.viewmodel.SearchUiState
import coil.compose.AsyncImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    searchState: SearchUiState,
    recentHistory: List<app.zsound.android.model.RecentSearchItem>,
    likedIds: Set<String>,
    currentTrackId: String?,
    offlineMode: Boolean,
    offlineUi: OfflineUiSnapshot,
    bottomPadding: Dp,
    palette: ZSPalette,
    onQueryChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onSubmit: (String?) -> Unit,
    onCancel: () -> Unit,
    onFilterChange: (SearchFilter) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearRecent: () -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onPlayTrack: (Track, List<Track>, String, Boolean) -> Unit,
    onPlayTopHit: (CollectionItem, List<Track>) -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenCollection: (CollectionItem, Boolean) -> Unit,
    onOpenMood: (MoodItem) -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    LaunchedEffect(searchState.focusPulse) {
        if (searchState.focusPulse > 0) {
            runCatching {
                focusRequester.requestFocus()
                keyboard?.show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 12.dp)
    ) {
        Text(
            text = "Recherche",
            color = palette.textPrimary,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassSurface(
                palette = palette,
                cornerRadius = 18.dp,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = "Rechercher",
                        tint = if (searchState.query.isNotBlank()) palette.accentLight else palette.textMuted,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable(enabled = searchState.query.isNotBlank()) {
                                focusManager.clearFocus()
                                keyboard?.hide()
                                onSubmit(null)
                            }
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchState.query.isEmpty()) {
                            Text(
                                text = "Titres, artistes, albums...",
                                color = palette.textMuted,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = searchState.query,
                            onValueChange = onQueryChange,
                            singleLine = true,
                            cursorBrush = SolidColor(palette.accentLight),
                            textStyle = TextStyle(
                                color = palette.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Normal
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    focusManager.clearFocus()
                                    keyboard?.hide()
                                    onSubmit(null)
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .onFocusChanged { onFocusChange(it.isFocused) }
                        )
                    }
                    if (searchState.query.isNotEmpty()) {
                        IconButton(
                            onClick = { onQueryChange("") },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Effacer",
                                tint = palette.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (searchState.phase != SearchPhase.Idle) {
                Spacer(modifier = Modifier.width(8.dp))
                TextButton(
                    onClick = {
                        focusManager.clearFocus()
                        keyboard?.hide()
                        onCancel()
                    }
                ) {
                    Text("Annuler", color = palette.accentLight, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        AnimatedContent(
            targetState = searchState.phase,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "searchPhase"
        ) { phase ->
            when (phase) {
                SearchPhase.Idle -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        if (offlineMode) {
                            item {
                                Text(
                                    text = "Recherche hors-ligne",
                                    color = palette.accentLight,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Tape le nom d'un morceau ou d'un artiste téléchargé.",
                                    color = palette.textMuted,
                                    fontSize = 14.sp
                                )
                            }
                        } else if (searchState.moodGroups.isEmpty()) {
                            item {
                                Text(
                                    text = "Parcourir par ambiance",
                                    color = palette.textPrimary,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ShimmerBox(palette = palette, modifier = Modifier.weight(1f).height(86.dp))
                                    ShimmerBox(palette = palette, modifier = Modifier.weight(1f).height(86.dp))
                                }
                            }
                        } else {
                            searchState.moodGroups.forEach { group ->
                                item(key = "mg_${group.title}") {
                                    Column {
                                        Text(
                                            text = group.title,
                                            color = palette.textPrimary,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            group.items.chunked(2).forEach { pair ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    pair.forEach { mood ->
                                                        MoodTile(
                                                            mood = mood,
                                                            modifier = Modifier.weight(1f),
                                                            onClick = { onOpenMood(mood) }
                                                        )
                                                    }
                                                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                SearchPhase.FocusedEmpty -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomPadding)
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Recherches récentes",
                                    color = palette.textPrimary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                if (recentHistory.isNotEmpty()) {
                                    TextButton(onClick = onClearRecent) {
                                        Text("Effacer", color = palette.textMuted, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                        if (recentHistory.isEmpty()) {
                            item {
                                Text(
                                    text = "Tes derniers titres écoutés et recherches apparaîtront ici.",
                                    color = palette.textMuted,
                                    fontSize = 14.sp,
                                    modifier = Modifier.padding(vertical = 20.dp)
                                )
                            }
                        } else {
                            itemsIndexed(recentHistory, key = { _, it -> it.id }) { _, item ->
                                val dismissState = rememberSwipeToDismissBoxState(
                                    confirmValueChange = { valDismiss ->
                                        if (valDismiss == SwipeToDismissBoxValue.EndToStart) {
                                            onRemoveRecent(item.id)
                                            true
                                        } else false
                                    }
                                )
                                SwipeToDismissBox(
                                    state = dismissState,
                                    enableDismissFromStartToEnd = false,
                                    backgroundContent = {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color(0xFFD9383A))
                                                .padding(horizontal = 16.dp),
                                            contentAlignment = Alignment.CenterEnd
                                        ) {
                                            Icon(Icons.Filled.Delete, contentDescription = "Supprimer", tint = Color.White)
                                        }
                                    }
                                ) {
                                    Box(modifier = Modifier.background(palette.bg)) {
                                        RecentHistoryRow(
                                            item = item,
                                            palette = palette,
                                            onClick = {
                                                focusManager.clearFocus()
                                                keyboard?.hide()
                                                when (item.kind) {
                                                    RecentSearchItem.Kind.TRACK -> item.track?.let { t ->
                                                        onPlayTrack(t, listOf(t), "Recherche récente", false)
                                                    }
                                                    RecentSearchItem.Kind.COLLECTION -> item.collection?.let { c ->
                                                        onOpenCollection(c, false)
                                                    }
                                                    RecentSearchItem.Kind.QUERY -> {
                                                        val q = item.query.orEmpty()
                                                        if (q.isNotBlank()) onSubmit(q)
                                                    }
                                                }
                                            },
                                            onRemove = { onRemoveRecent(item.id) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                is SearchPhase.Suggesting -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        item(key = "direct_query") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        focusManager.clearFocus()
                                        keyboard?.hide()
                                        onSubmit(phase.query)
                                    }
                                    .padding(vertical = 12.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Search, null, tint = palette.accentLight, modifier = Modifier.size(19.dp))
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "Rechercher « ${phase.query} »",
                                    color = palette.accentLight,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        itemsIndexed(searchState.suggestions, key = { idx, it -> "sug_${idx}_${it}" }) { _, sug ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        focusManager.clearFocus()
                                        keyboard?.hide()
                                        onSubmit(sug)
                                    }
                                    .padding(vertical = 12.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Search, null, tint = palette.textMuted, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = sug,
                                    color = palette.textPrimary,
                                    fontSize = 15.sp,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                is SearchPhase.Results -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(SearchFilter.entries) { filter ->
                                val selected = filter == searchState.filter
                                FilterChip(
                                    selected = selected,
                                    onClick = { onFilterChange(filter) },
                                    label = {
                                        Text(
                                            filter.label,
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
                        Spacer(modifier = Modifier.height(8.dp))

                        when {
                            searchState.isLoading -> {
                                Column(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    repeat(6) {
                                        ShimmerBox(palette = palette, modifier = Modifier.fillMaxWidth().height(58.dp))
                                    }
                                }
                            }
                            !searchState.errorMessage.isNullOrBlank() -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(searchState.errorMessage, color = palette.textSecondary, fontSize = 14.sp)
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Button(
                                        onClick = { onSubmit(phase.query) },
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                                        shape = CircleShape
                                    ) {
                                        Text("Réessayer", color = Color.White)
                                    }
                                }
                            }
                            else -> {
                                val res = searchState.results
                                val featSongs = remember(res.songs) { res.songs.filter { DiscographyHelper.isFeatTrack(it) } }
                                val topItem = res.top ?: res.artists.firstOrNull()
                                val hasAny = topItem != null || res.songs.isNotEmpty() ||
                                    res.artists.isNotEmpty() || res.albums.isNotEmpty() || res.playlists.isNotEmpty()
                                if (!hasAny) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(32.dp),
                                        contentAlignment = Alignment.TopCenter
                                    ) {
                                        Text(
                                            text = "Aucun résultat pour « ${phase.query} »",
                                            color = palette.textMuted,
                                            fontSize = 15.sp
                                        )
                                    }
                                } else LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(bottom = bottomPadding),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (searchState.filter == SearchFilter.ALL && topItem != null) {
                                        val isTopArtist = topItem.kind == CollectionKind.ARTIST
                                        item(key = "top_result") {
                                            Text(
                                                text = "Meilleur résultat",
                                                color = palette.textPrimary,
                                                fontSize = 18.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 16.dp)
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp)
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .background(palette.cardFill)
                                                    .clickable { onOpenCollection(topItem, true) }
                                                    .padding(12.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                AsyncImage(
                                                    model = sizedThumb(topItem.thumbnail, 240),
                                                    contentDescription = topItem.zsDisplayTitle,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .size(58.dp)
                                                        .clip(if (isTopArtist) CircleShape else RoundedCornerShape(10.dp))
                                                        .background(palette.cardFillStrong)
                                                )
                                                Spacer(modifier = Modifier.width(12.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = topItem.zsDisplayTitle,
                                                        color = palette.textPrimary,
                                                        fontSize = 16.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = topItem.displaySubtitle,
                                                        color = palette.accentLight,
                                                        fontSize = 12.5.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
                                                        focusManager.clearFocus()
                                                        keyboard?.hide()
                                                        onPlayTopHit(topItem, res.songs)
                                                    },
                                                    modifier = Modifier
                                                        .size(44.dp)
                                                        .clip(CircleShape)
                                                        .background(palette.accent)
                                                ) {
                                                    Icon(Icons.Filled.PlayArrow, contentDescription = "Lire", tint = Color.White, modifier = Modifier.size(22.dp))
                                                }
                                            }
                                        }
                                    }

                                    val shownSongs = when (searchState.filter) {
                                        SearchFilter.ALL -> res.songs
                                        SearchFilter.SONGS -> res.songs
                                        SearchFilter.FEATS -> featSongs
                                        else -> emptyList()
                                    }
                                    if (shownSongs.isNotEmpty()) {
                                        item(key = "songs_header") {
                                            Text(
                                                text = if (searchState.filter == SearchFilter.FEATS) "Feats" else "Titres",
                                                color = palette.textPrimary,
                                                fontSize = 18.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                                            )
                                        }
                                        itemsIndexed(shownSongs, key = { idx, it -> "sr_${idx}_${it.id}" }) { _, track ->
                                            TrackRow(
                                                track = track,
                                                isActive = track.id == currentTrackId,
                                                isLiked = likedIds.contains(track.id),
                                                palette = palette,
                                                offlineUi = offlineUi,
                                                onDownload = onDownloadTrack,
                                                onCancelDownload = onCancelDownload,
                                                onDeleteDownload = onDeleteDownload,
                                                onPlay = {
                                                    focusManager.clearFocus()
                                                    keyboard?.hide()
                                                    onPlayTrack(track, shownSongs, "Recherche « ${phase.query} »", true)
                                                },
                                                onMore = { onTrackMore(track) },
                                                modifier = Modifier.padding(horizontal = 4.dp)
                                            )
                                        }
                                    }

                                    if ((searchState.filter == SearchFilter.ALL || searchState.filter == SearchFilter.ARTISTS) && res.artists.isNotEmpty()) {
                                        item(key = "artists_row") {
                                            CollectionShelf("Artistes", res.artists, palette) {
                                                onOpenCollection(it, true)
                                            }
                                        }
                                    }

                                    if ((searchState.filter == SearchFilter.ALL || searchState.filter == SearchFilter.ALBUMS) && res.albums.isNotEmpty()) {
                                        item(key = "albums_row") {
                                            CollectionShelf("Albums", res.albums, palette) {
                                                onOpenCollection(it, true)
                                            }
                                        }
                                    }

                                    if ((searchState.filter == SearchFilter.ALL || searchState.filter == SearchFilter.PLAYLISTS) && res.playlists.isNotEmpty()) {
                                        item(key = "playlists_row") {
                                            CollectionShelf("Playlists", res.playlists, palette) {
                                                onOpenCollection(it, true)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollectionShelf(
    title: String,
    itemsList: List<CollectionItem>,
    palette: ZSPalette,
    onOpen: (CollectionItem) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(itemsList, key = { idx, it -> "${title}_${idx}_${it.id}" }) { _, c ->
                CollectionCard(item = c, palette = palette, onClick = { onOpen(c) })
            }
        }
    }
}

@Composable
private fun RecentHistoryRow(
    item: RecentSearchItem,
    palette: ZSPalette,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    val isArtist = item.collection?.kind == CollectionKind.ARTIST
    val rowTitle = item.track?.displayTitle ?: item.collection?.zsDisplayTitle ?: item.query.orEmpty()
    val rowSub = item.track?.artist ?: item.collection?.displaySubtitle ?: "Recherche"
    val rowThumb = item.track?.thumbnail ?: item.collection?.thumbnail
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!rowThumb.isNullOrBlank()) {
            AsyncImage(
                model = sizedThumb(rowThumb, 160),
                contentDescription = rowTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(46.dp)
                    .clip(if (isArtist) CircleShape else RoundedCornerShape(8.dp))
                    .background(palette.cardFillStrong)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(palette.cardFill),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.History, null, tint = palette.textMuted, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = rowTitle,
                color = palette.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (rowSub.isNotBlank()) {
                Text(
                    text = rowSub,
                    color = palette.textMuted,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Filled.Close, contentDescription = "Supprimer", tint = palette.textMuted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun MoodTile(
    mood: MoodItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    // Darkened, so the white title stays readable on YouTube's pale colours.
    val bg = lerp(colorFromHex(mood.colorHex), Color(0xFF15151C), 0.55f)
    Box(
        modifier = modifier
            .height(82.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(14.dp),
        contentAlignment = Alignment.BottomStart
    ) {
        Text(
            text = mood.title,
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
