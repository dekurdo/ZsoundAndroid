package app.zsound.android.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import app.zsound.android.player.upcomingSplit
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zsound.android.model.LyricsResult
import app.zsound.android.model.RepeatMode
import app.zsound.android.model.Track
import app.zsound.android.model.formatTime
import app.zsound.android.player.AudioOutputInfo
import app.zsound.android.player.AudioOutputKind
import app.zsound.android.player.PlaybackClockState
import app.zsound.android.player.PlayerUiState
import app.zsound.android.ui.components.OfflineDownloadButton
import app.zsound.android.ui.components.OfflineUiSnapshot
import app.zsound.android.ui.components.TrackRow
import app.zsound.android.ui.theme.ZSPalette
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

private enum class PlayerSurfaceTab { ARTWORK, LYRICS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullPlayerScreen(
    state: PlayerUiState,
    clockState: StateFlow<PlaybackClockState>,
    outputDevice: AudioOutputInfo,
    availableOutputs: List<app.zsound.android.player.AudioOutputDeviceOption>,
    isLiked: Boolean,
    likedIds: Set<String>,
    offlineUi: OfflineUiSnapshot,
    lyrics: LyricsResult?,
    lyricsLoading: Boolean,
    palette: ZSPalette,
    onClose: () -> Unit,
    onArtistsClick: (Track) -> Unit,
    onToggleLike: () -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Double) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSetSleepTimer: (Int?) -> Unit,
    onSleepAtEndOfTrack: () -> Unit,
    onOpenOutputSwitcher: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onSelectOutputDevice: (Int) -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onMoreTrack: (Track) -> Unit,
    onMoveQueue: (manual: Boolean, from: Int, to: Int) -> Unit = { _, _, _ -> },
    onRemoveQueue: (manual: Boolean, offset: Int) -> Unit = { _, _ -> },
    onClearQueue: () -> Unit = {}
) {
    val track = state.current ?: return
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var surfaceTab by remember { mutableStateOf(PlayerSurfaceTab.ARTWORK) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
    var showOutputSheet by remember { mutableStateOf(false) }
    var ambientColor by remember { mutableStateOf<Color?>(null) }

    LaunchedEffect(track.id, track.thumbnail) {
        if (track.thumbnail.isNotBlank()) {
            app.zsound.android.ui.theme.DominantColorCache.extract(context, track.thumbnail)?.let {
                ambientColor = it
            }
        } else {
            ambientColor = null
        }
    }
    val animatedGlow by androidx.compose.animation.animateColorAsState(
        targetValue = ambientColor ?: Color(0xFF1C1C24),
        animationSpec = tween(450),
        label = "playerAmbientGlow"
    )

    val dismissOffsetY = remember { Animatable(0f) }
    val dismissThresholdPx = with(density) { 120.dp.toPx() }
    val dragRadiusDp = ((dismissOffsetY.value / dismissThresholdPx) * 28f).coerceIn(0f, 32f).dp
    val dragScale = (1f - (dismissOffsetY.value / (dismissThresholdPx * 22f))).coerceIn(0.95f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .offset { IntOffset(0, dismissOffsetY.value.roundToInt().coerceAtLeast(0)) }
            .graphicsLayer {
                scaleX = dragScale
                scaleY = dragScale
            }
            .clip(RoundedCornerShape(topStart = dragRadiusDp, topEnd = dragRadiusDp))
            .background(Color.Black)
            .background(
                Brush.verticalGradient(
                    0.0f to animatedGlow.copy(alpha = if (palette.isAmoled) 0.44f else 0.60f),
                    0.44f to animatedGlow.copy(alpha = if (palette.isAmoled) 0.16f else 0.24f),
                    0.80f to Color.Black
                )
            )
            .pointerInput(track.id) {
                detectVerticalDragGestures(
                    onVerticalDrag = { change, dragAmount ->
                        val next = (dismissOffsetY.value + dragAmount).coerceAtLeast(0f)
                        if (next > 0f || dragAmount > 0f) {
                            change.consume()
                            scope.launch { dismissOffsetY.snapTo(next) }
                        }
                    },
                    onDragEnd = {
                        if (dismissOffsetY.value > dismissThresholdPx) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { dismissOffsetY.snapTo(0f) }
                            onClose()
                        } else {
                            scope.launch {
                                dismissOffsetY.animateTo(
                                    0f,
                                    animationSpec = spring(dampingRatio = 0.80f, stiffness = 420f)
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            dismissOffsetY.animateTo(
                                0f,
                                animationSpec = spring(dampingRatio = 0.80f, stiffness = 420f)
                            )
                        }
                    }
                )
            }
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.28f))
            )
            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClose()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Fermer",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Text(
                    text = state.source?.title ?: "Zsound",
                    color = Color.White.copy(alpha = 0.66f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onMoreTrack(track)
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreHoriz,
                        contentDescription = "Options",
                        tint = palette.textPrimary
                    )
                }
            }

            Spacer(modifier = Modifier.weight(0.65f))

            AnimatedContent(
                targetState = surfaceTab,
                transitionSpec = {
                    (fadeIn(tween(200)) + scaleIn(initialScale = 0.97f)) togetherWith
                        (fadeOut(tween(160)) + scaleOut(targetScale = 0.97f))
                },
                label = "playerArtworkLyrics",
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(5.5f)
            ) { tab ->
                when (tab) {
                    PlayerSurfaceTab.ARTWORK -> {
                        FullPlayerArtworkStage(
                            track = track,
                            isPlaying = state.isPlaying,
                            direction = state.trackSlideDirection,
                            offlineUi = offlineUi,
                            palette = palette,
                            onNext = onNext,
                            onPrevious = onPrevious
                        )
                    }
                    PlayerSurfaceTab.LYRICS -> {
                        FullPlayerLyricsSection(
                            lyrics = lyrics,
                            isLoading = lyricsLoading,
                            clockState = clockState,
                            palette = palette,
                            onSeek = onSeek
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.displayTitle,
                        color = palette.textPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        modifier = Modifier
                            .fillMaxWidth()
                            .basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1600)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    // Multi-artist sheet ONLY opened from this explicit tap in FullPlayerScreen
                    val resolvedNames = track.resolvedArtists.joinToString(" • ") { it.name }.ifBlank { track.artist }
                    Text(
                        text = resolvedNames,
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onArtistsClick(track)
                            }
                            .padding(vertical = 2.dp)
                    )
                }
                OfflineDownloadButton(
                    track = track,
                    offlineUi = offlineUi,
                    palette = palette,
                    onDownload = onDownloadTrack,
                    onCancelDownload = onCancelDownload,
                    onDeleteDownload = onDeleteDownload,
                    buttonSize = 44.dp,
                    iconSize = 24.dp
                )
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleLike()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = "Liker",
                        tint = if (isLiked) palette.accentLight else Color.White.copy(alpha = 0.86f),
                        modifier = Modifier.size(27.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Isolated clock section: 250ms ticks never recompose buttons/artwork
            FullPlayerSeekSection(
                clockState = clockState,
                fallbackDurationSec = track.seconds.toDouble(),
                palette = palette,
                onSeek = onSeek
            )

            Spacer(modifier = Modifier.height(20.dp))

            FullPlayerTransportBar(
                isPlaying = state.isPlaying,
                isBuffering = state.isBuffering && state.isLoading,
                shuffle = state.shuffle,
                repeatMode = state.repeatMode,
                palette = palette,
                onToggleShuffle = onToggleShuffle,
                onPrevious = onPrevious,
                onTogglePlayPause = onTogglePlayPause,
                onNext = onNext,
                onCycleRepeat = onCycleRepeat
            )

            Spacer(modifier = Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // White at rest, signature blue only while active.
                val highlight = palette.accentLight
                val idle = Color.White.copy(alpha = 0.62f)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showOutputSheet = true
                        }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = outputIcon(outputDevice.kind),
                        contentDescription = "Sortie audio",
                        tint = if (outputDevice.isExternal) Color.White else Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    // Device name on one line, ZS Quality badge underneath.
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = outputDevice.name,
                            color = if (outputDevice.isExternal) Color.White else Color.White.copy(alpha = 0.72f),
                            fontSize = 12.5.sp,
                            lineHeight = 15.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (state.streamMeta?.isZsQuality == true) {
                            Text(
                                text = "ZS Quality",
                                color = palette.accentLight,
                                fontSize = 10.5.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
                IconButton(
                    onClick = {
                        surfaceTab = if (surfaceTab == PlayerSurfaceTab.ARTWORK) PlayerSurfaceTab.LYRICS else PlayerSurfaceTab.ARTWORK
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lyrics,
                        contentDescription = "Paroles",
                        tint = if (surfaceTab == PlayerSurfaceTab.LYRICS) highlight else idle,
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(onClick = { showSleepSheet = true }, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Bedtime,
                        contentDescription = "Minuteur",
                        tint = if (state.sleepTimerEndMs != null || state.sleepAtEndOfTrack) highlight else idle,
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(onClick = { showQueueSheet = true }, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = "File d'attente",
                        tint = if (showQueueSheet) highlight else idle,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }

    if (showSleepSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSleepSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = palette.surface,
            contentColor = palette.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                val endMs = state.sleepTimerEndMs
                Text(
                    text = "Minuteur",
                    color = palette.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                if (endMs != null) {
                    Text(
                        text = "Arrêt à ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(endMs))}",
                        color = palette.textMuted,
                        fontSize = 13.sp
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                listOf(15, 30, 45, 60).forEach { minutes ->
                    SleepOption("$minutes minutes", active = false, palette = palette) {
                        onSetSleepTimer(minutes)
                        showSleepSheet = false
                    }
                }
                SleepOption("Fin du titre", active = state.sleepAtEndOfTrack, palette = palette) {
                    onSleepAtEndOfTrack()
                    showSleepSheet = false
                }
                if (endMs != null || state.sleepAtEndOfTrack) {
                    SleepOption("Désactiver", active = false, palette = palette) {
                        onSetSleepTimer(null)
                        showSleepSheet = false
                    }
                }
            }
        }
    }

    if (showOutputSheet) {
        ModalBottomSheet(
            onDismissRequest = { showOutputSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = palette.surface,
            contentColor = palette.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Sortie audio",
                    color = palette.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                availableOutputs.forEach { dev ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = if (dev.isActive) 0.12f else 0.05f))
                            .border(0.7.dp, Color.White.copy(alpha = if (dev.isActive) 0.22f else 0.08f), RoundedCornerShape(14.dp))
                            .clickable {
                                onSelectOutputDevice(dev.id)
                                showOutputSheet = false
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = outputIcon(dev.kind),
                            contentDescription = null,
                            tint = if (dev.isActive) palette.accentLight else palette.textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = dev.name,
                            color = palette.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = if (dev.isActive) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        if (dev.isActive) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Actif",
                                tint = palette.accentLight,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Sélecteur système",
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.10f))
                            .clickable {
                                showOutputSheet = false
                                onOpenOutputSwitcher()
                            }
                            .padding(vertical = 11.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Text(
                        text = "Bluetooth",
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.10f))
                            .clickable {
                                showOutputSheet = false
                                onOpenBluetoothSettings()
                            }
                            .padding(vertical = 11.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }
    }

    if (showQueueSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = palette.surface,
            contentColor = palette.textPrimary
        ) {
            QueueSheetContent(
                state = state,
                palette = palette,
                offlineUi = offlineUi,
                onPlayIndex = { idx ->
                    onSelectQueueIndex(idx)
                    showQueueSheet = false
                },
                onMove = onMoveQueue,
                onRemove = onRemoveQueue,
                onClear = onClearQueue
            )
        }
    }
}

private fun outputIcon(kind: AudioOutputKind): ImageVector = when (kind) {
    AudioOutputKind.BLUETOOTH_HEADSET -> Icons.Rounded.BluetoothAudio
    AudioOutputKind.HEADPHONES -> Icons.Rounded.Headphones
    AudioOutputKind.SPEAKER_BT -> Icons.Rounded.Speaker
    AudioOutputKind.USB_DAC -> Icons.Rounded.Usb
    AudioOutputKind.CAR -> Icons.Rounded.DirectionsCar
    AudioOutputKind.PHONE -> Icons.Rounded.Smartphone
}

@Composable
private fun SleepOption(label: String, active: Boolean, palette: ZSPalette, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, color = palette.textPrimary, fontSize = 15.5.sp, modifier = Modifier.weight(1f))
        if (active) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = "Actif",
                tint = palette.accentLight,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun FullPlayerArtworkStage(
    track: Track,
    isPlaying: Boolean,
    direction: Int,
    offlineUi: OfflineUiSnapshot,
    palette: ZSPalette,
    onNext: () -> Unit,
    onPrevious: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val dragX = remember { Animatable(0f) }
    val playScale by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.94f,
        animationSpec = spring(dampingRatio = 0.76f, stiffness = 360f),
        label = "artworkPlayScale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(track.id) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        scope.launch {
                            dragX.snapTo((dragX.value + dragAmount * 0.55f).coerceIn(-220f, 220f))
                        }
                    },
                    onDragEnd = {
                        val delta = dragX.value
                        scope.launch {
                            dragX.animateTo(0f, animationSpec = spring(dampingRatio = 0.80f, stiffness = 420f))
                        }
                        if (delta < -72f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onNext()
                        } else if (delta > 72f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPrevious()
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            dragX.animateTo(0f, animationSpec = spring(dampingRatio = 0.80f, stiffness = 420f))
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = track,
            contentKey = { it.id },
            transitionSpec = {
                val enterSlide = slideInHorizontally(
                    animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f)
                ) { width -> if (direction >= 0) width else -width }
                val exitSlide = slideOutHorizontally(
                    animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f)
                ) { width -> if (direction >= 0) -width else width }
                (enterSlide + fadeIn(tween(180)) + scaleIn(initialScale = 0.93f)) togetherWith
                    (exitSlide + fadeOut(tween(150)) + scaleOut(targetScale = 0.93f))
            },
            label = "artworkTrackTransition"
        ) { target ->
            val request = remember(target.id, offlineUi.coverFiles[target.id]) {
                ImageRequest.Builder(context)
                    .data(offlineUi.coverModel(target, 800))
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = target.displayTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .aspectRatio(1f)
                    .graphicsLayer {
                        translationX = dragX.value
                        rotationZ = dragX.value * 0.015f
                        scaleX = playScale
                        scaleY = playScale
                    }
                    .shadow(elevation = 20.dp, shape = RoundedCornerShape(12.dp), clip = false)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.cardFillStrong)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FullPlayerSeekSection(
    clockState: StateFlow<PlaybackClockState>,
    fallbackDurationSec: Double,
    palette: ZSPalette,
    onSeek: (Double) -> Unit
) {
    val clock by clockState.collectAsState()
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(0f) }

    val safeDuration = clock.durationSec.takeIf { it.isFinite() && it > 0.0 }
        ?: fallbackDurationSec.takeIf { it.isFinite() && it > 0.0 }
        ?: 1.0
    val duration = safeDuration.coerceAtLeast(1.0)
    val safeCurrent = clock.currentTimeSec.takeIf { it.isFinite() } ?: 0.0
    val safeScrub = scrubValue.toDouble().takeIf { it.isFinite() } ?: 0.0
    val displayPos = (if (isScrubbing) safeScrub else safeCurrent).coerceIn(0.0, duration)
    val maxRange = duration.toFloat().coerceAtLeast(1f)

    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = displayPos.toFloat().coerceIn(0f, maxRange),
            onValueChange = { raw ->
                if (raw.isFinite()) {
                    isScrubbing = true
                    scrubValue = raw.coerceIn(0f, maxRange)
                }
            },
            onValueChangeFinished = {
                isScrubbing = false
                onSeek(scrubValue.toDouble().coerceIn(0.0, duration))
            },
            valueRange = 0f..maxRange,
            thumb = { Box(modifier = Modifier.size(14.dp).background(palette.accentLight, CircleShape)) },
            track = { slider ->
                SliderDefaults.Track(
                    sliderState = slider,
                    modifier = Modifier.height(4.dp),
                    colors = SliderDefaults.colors(
                        activeTrackColor = palette.accentLight,
                        inactiveTrackColor = Color.White.copy(alpha = 0.20f)
                    ),
                    drawStopIndicator = null,
                    thumbTrackGapSize = 0.dp
                )
            },
            modifier = Modifier.fillMaxWidth()
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = formatTime(displayPos),
                color = palette.textMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "-${formatTime((duration - displayPos).coerceAtLeast(0.0))}",
                color = palette.textMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun FullPlayerTransportBar(
    isPlaying: Boolean,
    isBuffering: Boolean,
    shuffle: Boolean,
    repeatMode: RepeatMode,
    palette: ZSPalette,
    onToggleShuffle: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onCycleRepeat: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val prevNudge = remember { Animatable(0f) }
    val nextNudge = remember { Animatable(0f) }

    val playInteraction = remember { MutableInteractionSource() }
    val playPressed by playInteraction.collectIsPressedAsState()
    val playScale by animateFloatAsState(
        targetValue = if (playPressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 550f),
        label = "playPressScale"
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggleShuffle()
            },
            modifier = Modifier.size(52.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = "Aléatoire",
                    tint = if (shuffle) palette.accentLight else palette.textMuted,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (shuffle) palette.accentLight else Color.Transparent)
                )
            }
        }

        IconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                scope.launch {
                    prevNudge.snapTo(-18f)
                    prevNudge.animateTo(0f, animationSpec = spring(dampingRatio = 0.56f, stiffness = 520f))
                }
                onPrevious()
            },
            modifier = Modifier.size(56.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipPrevious,
                contentDescription = "Précédent",
                tint = palette.textPrimary,
                modifier = Modifier
                    .size(38.dp)
                    .graphicsLayer { translationX = prevNudge.value }
            )
        }

        Box(
            modifier = Modifier.size(78.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isBuffering) {
                CircularProgressIndicator(
                    color = palette.accent,
                    trackColor = Color.Transparent,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(78.dp)
                )
            }
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .graphicsLayer {
                        scaleX = playScale
                        scaleY = playScale
                    }
                    .shadow(
                        elevation = 8.dp,
                        shape = CircleShape,
                        clip = false
                    )
                    .clip(CircleShape)
                    .background(Color.White)
                    .clickable(
                        interactionSource = playInteraction,
                        indication = null
                    ) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onTogglePlayPause()
                    },
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = isPlaying,
                    transitionSpec = {
                        (fadeIn(tween(120)) + scaleIn(initialScale = 0.78f)) togetherWith
                            (fadeOut(tween(100)) + scaleOut(targetScale = 0.78f))
                    },
                    label = "fullPlayPauseMorph"
                ) { playing ->
                    Icon(
                        imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playing) "Pause" else "Lecture",
                        tint = Color.Black,
                        modifier = Modifier.size(38.dp)
                    )
                }
            }
        }

        IconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                scope.launch {
                    nextNudge.snapTo(18f)
                    nextNudge.animateTo(0f, animationSpec = spring(dampingRatio = 0.56f, stiffness = 520f))
                }
                onNext()
            },
            modifier = Modifier.size(56.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipNext,
                contentDescription = "Suivant",
                tint = palette.textPrimary,
                modifier = Modifier
                    .size(38.dp)
                    .graphicsLayer { translationX = nextNudge.value }
            )
        }

        IconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCycleRepeat()
            },
            modifier = Modifier.size(52.dp)
        ) {
            val icon = if (repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat
            val active = repeatMode != RepeatMode.OFF
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = icon,
                    contentDescription = "Répéter",
                    tint = if (active) palette.accentLight else palette.textMuted,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (active) palette.accentLight else Color.Transparent)
                )
            }
        }
    }
}

@Composable
private fun FullPlayerLyricsSection(
    lyrics: LyricsResult?,
    isLoading: Boolean,
    clockState: StateFlow<PlaybackClockState>,
    palette: ZSPalette,
    onSeek: (Double) -> Unit
) {
    val clock by clockState.collectAsState()
    LyricsPanel(
        lyrics = lyrics,
        isLoading = isLoading,
        currentSec = clock.currentTimeSec,
        palette = palette,
        onSeek = onSeek
    )
}

@Composable
private fun LyricsPanel(
    lyrics: LyricsResult?,
    isLoading: Boolean,
    currentSec: Double,
    palette: ZSPalette,
    onSeek: (Double) -> Unit
) {
    val listState = rememberLazyListState()
    val lines = lyrics?.synced.orEmpty()
    val activeIdx = remember(lines, currentSec) {
        lines.indexOfLast { it.timeSeconds <= currentSec + 0.25 }
    }

    LaunchedEffect(activeIdx) {
        if (activeIdx >= 0 && lines.isNotEmpty()) {
            runCatching { listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0)) }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(22.dp))
            .background(palette.cardFill)
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        when {
            isLoading -> CircularProgressIndicator(color = palette.accentLight)
            lines.isNotEmpty() -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(lines) { idx, line ->
                        val active = idx == activeIdx
                        Text(
                            text = line.text,
                            color = if (active) Color.White else palette.textMuted.copy(alpha = 0.65f),
                            fontSize = if (active) 20.sp else 17.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSeek(line.timeSeconds) }
                        )
                    }
                }
            }
            !lyrics?.plain.isNullOrBlank() -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item {
                        Text(
                            text = lyrics?.plain.orEmpty(),
                            color = palette.textSecondary,
                            fontSize = 16.sp,
                            lineHeight = 24.sp
                        )
                    }
                }
            }
            else -> {
                Text("Aucune parole disponible pour ce titre.", color = palette.textMuted, fontSize = 14.sp)
            }
        }
    }
}

private data class QueueDrag(val manual: Boolean, val from: Int, val dy: Float)

/** Keys that stay with their row when other rows move or disappear (a track can appear twice). */
private fun stableKeys(prefix: String, tracks: List<Track>): List<String> {
    val seen = HashMap<String, Int>()
    return tracks.map { t ->
        val n = (seen[t.id] ?: 0) + 1
        seen[t.id] = n
        "${prefix}_${t.id}_$n"
    }
}

/**
 * Queue sheet: "En cours de lecture", then the tracks added by hand (always played first), then "À suivre".
 * Drag the handle on the right to reorder inside a section, swipe left to remove, "Tout effacer" empties what follows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheetContent(
    state: PlayerUiState,
    palette: ZSPalette,
    offlineUi: OfflineUiSnapshot,
    onPlayIndex: (Int) -> Unit,
    onMove: (manual: Boolean, from: Int, to: Int) -> Unit,
    onRemove: (manual: Boolean, offset: Int) -> Unit,
    onClear: () -> Unit
) {
    val split = remember(state.queue, state.index, state.manualIds) { state.upcomingSplit() }
    val manual = split.first
    val next = split.second
    val rowHeight = 62.dp
    val rowPx = with(LocalDensity.current) { rowHeight.toPx() }
    val drag = remember { mutableStateOf<QueueDrag?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 620.dp)
            .padding(bottom = 24.dp)
    ) {
        item(key = "queue_title") {
            Text(
                text = "File d'attente",
                color = palette.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp)
            )
        }
        state.current?.let { cur ->
            item(key = "now_title") { QueueSectionTitle("En cours de lecture", palette) }
            item(key = "now_track") {
                QueueTrackLine(cur, palette, offlineUi, active = true, modifier = Modifier.height(rowHeight).padding(horizontal = 20.dp))
            }
        }
        if (manual.isNotEmpty()) {
            item(key = "manual_title") { QueueSectionTitle("File d'attente", palette) }
            queueRows(manual, stableKeys("m", manual), isManual = true, firstIndex = state.index + 1, rowHeight, rowPx, drag, palette, offlineUi, onPlayIndex, onMove, onRemove)
        }
        item(key = "next_title") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp)) {
                Box(modifier = Modifier.weight(1f)) {
                    QueueSectionTitle("À suivre" + (state.source?.title?.let { " · $it" } ?: ""), palette)
                }
                if (manual.isNotEmpty() || next.isNotEmpty()) {
                    TextButton(onClick = onClear) {
                        Text("Tout effacer", color = palette.textMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        if (next.isEmpty()) {
            item(key = "next_empty") {
                Text("Rien à suivre.", color = palette.textMuted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
        } else {
            queueRows(next, stableKeys("n", next), isManual = false, firstIndex = state.index + 1 + manual.size, rowHeight, rowPx, drag, palette, offlineUi, onPlayIndex, onMove, onRemove)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private fun LazyListScope.queueRows(
    tracks: List<Track>,
    keys: List<String>,
    isManual: Boolean,
    firstIndex: Int,
    rowHeight: Dp,
    rowPx: Float,
    drag: MutableState<QueueDrag?>,
    palette: ZSPalette,
    offlineUi: OfflineUiSnapshot,
    onPlayIndex: (Int) -> Unit,
    onMove: (manual: Boolean, from: Int, to: Int) -> Unit,
    onRemove: (manual: Boolean, offset: Int) -> Unit
) {
    itemsIndexed(tracks, key = { i, _ -> keys[i] }) { i, track ->
        val d = drag.value?.takeIf { it.manual == isManual }
        val target = d?.let { (it.from + (it.dy / rowPx).roundToInt()).coerceIn(0, tracks.lastIndex) } ?: -1
        val isDragged = d != null && d.from == i
        // Rows between the dragged one and its target slide one row to make room.
        val shift = when {
            d == null || isDragged -> 0f
            d.from < target && i in (d.from + 1)..target -> -rowPx
            d.from > target && i in target until d.from -> rowPx
            else -> 0f
        }
        val animatedShift by animateFloatAsState(
            targetValue = shift,
            animationSpec = if (d == null) snap() else spring(stiffness = Spring.StiffnessMediumLow),
            label = "queueShift"
        )
        val currentIndex by rememberUpdatedState(i)
        val haptic = LocalHapticFeedback.current
        // Compose asks for confirmation several times per swipe: without this, the rows below would go too.
        val removed = remember { mutableStateOf(false) }
        val dismissState = rememberSwipeToDismissBoxState(
            confirmValueChange = { value ->
                if (value == SwipeToDismissBoxValue.EndToStart && !removed.value) {
                    removed.value = true
                    onRemove(isManual, currentIndex)
                }
                false
            }
        )
        SwipeToDismissBox(
            state = dismissState,
            enableDismissFromStartToEnd = false,
            gesturesEnabled = drag.value == null,
            modifier = Modifier
                .zIndex(if (isDragged) 1f else 0f)
                .graphicsLayer {
                    translationY = if (isDragged) d!!.dy else animatedShift
                    shadowElevation = if (isDragged) 12f else 0f
                    scaleX = if (isDragged) 1.03f else 1f
                    scaleY = scaleX
                },
            backgroundContent = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFFD64545)),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "Retirer",
                        tint = Color.White,
                        modifier = Modifier.padding(end = 24.dp)
                    )
                }
            }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(rowHeight)
                    .background(palette.surface)
                    .clickable { onPlayIndex(firstIndex + i) }
                    .padding(start = 20.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                QueueTrackLine(track, palette, offlineUi, active = false, modifier = Modifier.weight(1f))
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = "Déplacer",
                    tint = palette.textMuted.copy(alpha = 0.75f),
                    modifier = Modifier
                        .size(44.dp)
                        .padding(10.dp)
                        .pointerInput(isManual, i) {
                            detectDragGestures(
                                onDragStart = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    drag.value = QueueDrag(isManual, i, 0f)
                                },
                                onDragEnd = {
                                    val cur = drag.value
                                    drag.value = null
                                    if (cur != null) {
                                        val to = (cur.from + (cur.dy / rowPx).roundToInt()).coerceIn(0, tracks.lastIndex)
                                        if (to != cur.from) onMove(isManual, cur.from, to)
                                    }
                                },
                                onDragCancel = { drag.value = null },
                                onDrag = { change, amount ->
                                    change.consume()
                                    drag.value = drag.value?.let { it.copy(dy = it.dy + amount.y) }
                                }
                            )
                        }
                )
            }
        }
    }
}

@Composable
private fun QueueSectionTitle(text: String, palette: ZSPalette) {
    Text(
        text = text,
        color = palette.textMuted,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp)
    )
}

@Composable
private fun QueueTrackLine(track: Track, palette: ZSPalette, offlineUi: OfflineUiSnapshot, active: Boolean, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = offlineUi.coverModel(track, 120),
            contentDescription = track.displayTitle,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(palette.cardFillStrong)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.displayTitle,
                color = if (active) palette.accentLight else palette.textPrimary,
                fontSize = 15.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artistLine,
                color = palette.textMuted,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
