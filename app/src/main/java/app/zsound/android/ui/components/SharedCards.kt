package app.zsound.android.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zsound.android.model.CollectionItem
import app.zsound.android.model.CollectionKind
import app.zsound.android.model.Shelf
import app.zsound.android.model.Track
import app.zsound.android.model.ZSEditorial
import app.zsound.android.model.formatTime
import app.zsound.android.model.sizedThumb
import app.zsound.android.ui.theme.ZSPalette
import app.zsound.android.ui.theme.ZsoundLogoMark
import coil.compose.AsyncImage
import java.io.File
import kotlin.math.roundToInt

@Immutable
data class OfflineUiSnapshot(
    val downloadedIds: Set<String> = emptySet(),
    val progressMap: Map<String, Float> = emptyMap(),
    val coverFiles: Map<String, File> = emptyMap()
) {
    fun coverModel(track: Track, px: Int): Any = coverFiles[track.id] ?: sizedThumb(track.thumbnail, px)
}

@Composable
fun OfflineDownloadButton(
    track: Track,
    offlineUi: OfflineUiSnapshot,
    palette: ZSPalette,
    onDownload: (Track) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    buttonSize: Dp = 36.dp,
    iconSize: Dp = 20.dp,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val isDownloaded = offlineUi.downloadedIds.contains(track.id)
    val progress = offlineUi.progressMap[track.id]
    var askDelete by remember { mutableStateOf(false) }

    IconButton(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            when {
                isDownloaded -> askDelete = true
                progress != null -> onCancelDownload(track.id)
                else -> onDownload(track)
            }
        },
        modifier = modifier.size(buttonSize)
    ) {
        when {
            progress != null -> {
                Box(contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { progress.coerceIn(0.05f, 1f) },
                        modifier = Modifier.size(iconSize + 2.dp),
                        color = palette.accentLight,
                        trackColor = Color.White.copy(alpha = 0.16f),
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = "${(progress * 100f).roundToInt()}",
                        color = palette.accentLight,
                        fontSize = 7.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            isDownloaded -> {
                Box(
                    modifier = Modifier
                        .size(iconSize + 2.dp)
                        .clip(CircleShape)
                        .border(1.2.dp, palette.accentLight.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Téléchargé hors-ligne",
                        tint = palette.accentLight,
                        modifier = Modifier.size(iconSize * 0.68f)
                    )
                }
            }
            else -> {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = "Télécharger hors-ligne",
                    tint = palette.textMuted,
                    modifier = Modifier.size(iconSize * 0.85f)
                )
            }
        }
    }

    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            containerColor = palette.surface,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Supprimer du mode hors-ligne ?", fontWeight = FontWeight.Bold) },
            text = { Text("« ${track.displayTitle} » sera supprimé de cet appareil.") },
            confirmButton = {
                Button(
                    onClick = {
                        askDelete = false
                        onDeleteDownload(track.id)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD9383A))
                ) {
                    Text("Supprimer", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { askDelete = false }) {
                    Text("Annuler", color = palette.textMuted)
                }
            }
        )
    }
}

@Composable
fun BatchOfflineDownloadButton(
    tracks: List<Track>,
    offlineUi: OfflineUiSnapshot,
    palette: ZSPalette,
    onDownloadBatch: (List<Track>) -> Unit,
    onCancelDownload: (String) -> Unit
) {
    val total = tracks.size
    val done = tracks.count { offlineUi.downloadedIds.contains(it.id) }
    val active = tracks.count { offlineUi.progressMap.containsKey(it.id) }
    val isDownloading = active > 0
    val allDone = total > 0 && done >= total
    val avgProgress = if (total == 0) 0f else {
        tracks.sumOf { t ->
            when {
                offlineUi.downloadedIds.contains(t.id) -> 1.0
                offlineUi.progressMap[t.id] != null -> offlineUi.progressMap[t.id]!!.toDouble().coerceIn(0.02, 0.99)
                else -> 0.0
            }
        }.toFloat() / total.toFloat()
    }

    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(if (allDone) palette.accent.copy(alpha = 0.22f) else palette.cardFill)
            .border(1.dp, if (allDone) palette.accentLight.copy(alpha = 0.55f) else palette.edge, CircleShape)
            .clickable(enabled = tracks.isNotEmpty()) {
                when {
                    isDownloading -> tracks.forEach { onCancelDownload(it.id) }
                    !allDone -> onDownloadBatch(tracks)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (isDownloading) {
            CircularProgressIndicator(
                progress = { avgProgress.coerceIn(0.05f, 1f) },
                modifier = Modifier.size(30.dp),
                color = palette.accentLight,
                trackColor = Color.White.copy(alpha = 0.14f),
                strokeWidth = 2.5.dp
            )
            Text(
                text = "${(avgProgress * 100f).roundToInt()}%",
                color = palette.accentLight,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold
            )
        } else {
            Icon(
                imageVector = if (allDone) Icons.Rounded.Check else Icons.Rounded.ArrowDownward,
                contentDescription = if (allDone) "Disponible hors-ligne" else "Tout télécharger hors-ligne",
                tint = if (allDone) palette.accentLight else palette.textPrimary,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

/**
 * Editorial cards keep ONLY the top-left blue Z badge (with subtle 1.07x crop zoom)
 * and render the harmonized title strictly beneath the artwork (no duplicate overlay text).
 */
@Composable
fun CollectionCard(
    item: CollectionItem,
    palette: ZSPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isArtist = item.kind == CollectionKind.ARTIST
    val isEditorial = item.isEditorialZS
    Column(
        modifier = modifier
            .width(148.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = if (isArtist) Alignment.CenterHorizontally else Alignment.Start
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(if (isArtist) CircleShape else RoundedCornerShape(12.dp))
                .background(palette.cardFillStrong)
        ) {
            AsyncImage(
                model = sizedThumb(item.thumbnail, 420),
                contentDescription = item.zsDisplayTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (isEditorial) {
                            scaleX = 1.07f
                            scaleY = 1.07f
                        }
                    }
            )
            if (isEditorial) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Black.copy(alpha = 0.42f), Color.Transparent)
                            )
                        )
                )
                ZsoundLogoMark(
                    size = 24.dp,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(9.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = item.zsDisplayTitle,
            color = palette.textPrimary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (isArtist) TextAlign.Center else TextAlign.Start,
            modifier = Modifier.fillMaxWidth()
        )
        if (item.displaySubtitle.isNotBlank()) {
            Text(
                text = item.displaySubtitle,
                color = palette.textMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (isArtist) TextAlign.Center else TextAlign.Start,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun TrackCard(
    track: Track,
    isActive: Boolean,
    palette: ZSPalette,
    offlineUi: OfflineUiSnapshot = OfflineUiSnapshot(),
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isOffline = offlineUi.downloadedIds.contains(track.id)
    Column(
        modifier = modifier
            .width(152.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(palette.cardFillStrong)
        ) {
            AsyncImage(
                model = offlineUi.coverModel(track, 420),
                contentDescription = track.displayTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (isActive) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(palette.accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            } else if (isOffline) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = "Hors-ligne",
                        tint = palette.accentLight,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = track.displayTitle,
            color = if (isActive) palette.accentLight else palette.textPrimary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = track.artistLine,
            color = palette.textMuted,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Adds a track to the queue when its row is swiped to the right; provided once at the app root. */
val LocalSwipeToQueue = staticCompositionLocalOf<((Track) -> Unit)?> { null }

/**
 * Swipe-right-to-queue: the row follows the finger over a Zsound blue strip with the queue icon; released past
 * the threshold, the track joins the queue with a light haptic (the player shows the toast). Only horizontal drags
 * are taken, so vertical scrolling of the list stays free. [onSwiping] is called during the drag and at its end: the
 * row ignores taps for a short while, so a swipe can never start the track.
 */
@Composable
internal fun Modifier.swipeToQueue(track: Track, palette: ZSPalette, onSwiping: () -> Unit): Modifier {
    val onQueue = LocalSwipeToQueue.current ?: return this
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val threshold = with(LocalDensity.current) { 76.dp.toPx() }
    val iconPainter = rememberVectorPainter(Icons.AutoMirrored.Filled.QueueMusic)
    val currentTrack by rememberUpdatedState(track)
    return this
        .drawBehind {
            val x = offset.value
            if (x > 0f) {
                drawRect(palette.accent, size = Size(x, size.height))
                val icon = 22.dp.toPx()
                translate(left = 20.dp.toPx(), top = (size.height - icon) / 2f) {
                    with(iconPainter) {
                        draw(Size(icon, icon), alpha = (x / threshold).coerceIn(0f, 1f), colorFilter = ColorFilter.tint(Color.White))
                    }
                }
            }
        }
        .offset { IntOffset(offset.value.roundToInt(), 0) }
        .pointerInput(Unit) {
            var raw = 0f
            detectHorizontalDragGestures(
                onDragStart = {
                    raw = 0f
                    onSwiping()
                },
                onDragEnd = {
                    onSwiping()
                    val fire = offset.value >= threshold
                    scope.launch { offset.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium)) }
                    if (fire) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onQueue(currentTrack)
                    }
                },
                onDragCancel = {
                    onSwiping()
                    scope.launch { offset.animateTo(0f) }
                },
                onHorizontalDrag = { change, amount ->
                    onSwiping()
                    raw = (raw + amount).coerceAtLeast(0f)
                    if (raw > 0f) change.consume()
                    // Rubber band past the threshold.
                    val shown = if (raw > threshold) threshold + (raw - threshold) * 0.25f else raw
                    scope.launch { offset.snapTo(shown) }
                }
            )
        }
}

@Composable
fun TrackRow(
    track: Track,
    indexLabel: String? = null,
    isActive: Boolean,
    isLiked: Boolean,
    palette: ZSPalette,
    offlineUi: OfflineUiSnapshot = OfflineUiSnapshot(),
    onDownload: ((Track) -> Unit)? = null,
    onCancelDownload: ((String) -> Unit)? = null,
    onDeleteDownload: ((String) -> Unit)? = null,
    onPlay: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val isOffline = offlineUi.downloadedIds.contains(track.id)
    val lastSwipeMs = remember { LongArray(1) }
    Row(
        modifier = modifier
            .swipeToQueue(track, palette) { lastSwipeMs[0] = SystemClock.uptimeMillis() }
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isActive) palette.accent.copy(alpha = 0.14f) else Color.Transparent)
            .clickable {
                if (SystemClock.uptimeMillis() - lastSwipeMs[0] < 300) return@clickable
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onPlay()
            }
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (indexLabel != null) {
            Text(
                text = indexLabel,
                color = if (isActive) palette.accentLight else palette.textMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.width(24.dp),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        AsyncImage(
            model = offlineUi.coverModel(track, 180),
            contentDescription = track.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(palette.cardFillStrong)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.displayTitle,
                color = if (isActive) palette.accentLight else palette.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isOffline) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = null,
                        tint = palette.accentLight,
                        modifier = Modifier.size(11.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                if (isLiked) {
                    Icon(
                        imageVector = Icons.Filled.Favorite,
                        contentDescription = null,
                        tint = palette.accentLight,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                val sub = buildString {
                    append(track.artistLine)
                    if (track.seconds > 0) {
                        append(" · ")
                        append(formatTime(track.seconds.toDouble()))
                    }
                }
                Text(
                    text = sub,
                    color = palette.textMuted,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (onDownload != null && onCancelDownload != null && onDeleteDownload != null) {
            OfflineDownloadButton(
                track = track,
                offlineUi = offlineUi,
                palette = palette,
                onDownload = onDownload,
                onCancelDownload = onCancelDownload,
                onDeleteDownload = onDeleteDownload,
                buttonSize = 36.dp,
                iconSize = 19.dp
            )
        }
        IconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onMore()
            },
            modifier = Modifier.size(38.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = "Options",
                tint = palette.textMuted,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun ShelfSection(
    shelf: Shelf,
    currentTrackId: String?,
    palette: ZSPalette,
    offlineUi: OfflineUiSnapshot = OfflineUiSnapshot(),
    onTrackClick: (Track, List<Track>, String) -> Unit,
    onCollectionClick: (CollectionItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val displayTitle = ZSEditorial.brandShelfTitle(shelf.title)
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = displayTitle,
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
            itemsIndexed(shelf.tracks, key = { idx, it -> "tr_${idx}_${it.id}" }) { _, track ->
                TrackCard(
                    track = track,
                    isActive = track.id == currentTrackId,
                    palette = palette,
                    offlineUi = offlineUi,
                    onClick = { onTrackClick(track, shelf.tracks, displayTitle) }
                )
            }
            itemsIndexed(shelf.collections, key = { idx, it -> "col_${idx}_${it.id}" }) { _, col ->
                CollectionCard(
                    item = col,
                    palette = palette,
                    onClick = { onCollectionClick(col) }
                )
            }
        }
    }
}
