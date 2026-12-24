package app.zsound.android.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zsound.android.model.StreamMeta
import app.zsound.android.model.Track
import app.zsound.android.model.sizedThumb
import app.zsound.android.player.PlaybackClockState
import app.zsound.android.ui.theme.GlassSurface
import app.zsound.android.ui.theme.ZSPalette
import app.zsound.android.ui.viewmodel.RootTab
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun FloatingGlassTabBar(
    selectedTab: RootTab,
    palette: ZSPalette,
    onSelectTab: (RootTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    // Réglages opens from the profile menu, so the bar keeps 3 evenly spread tabs.
    val tabs = listOf(RootTab.HOME, RootTab.SEARCH, RootTab.LIBRARY)
    val inBar = selectedTab in tabs
    val selectedIdx = tabs.indexOf(selectedTab).coerceAtLeast(0)

    var isDragging by remember { mutableStateOf(false) }
    var dragCenterPx by remember { mutableStateOf<Float?>(null) }
    var hoveredIdx by remember { mutableStateOf(selectedIdx) }

    val barScale by animateFloatAsState(
        targetValue = if (isDragging) 1.02f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f),
        label = "tabBarScale"
    )

    GlassSurface(
        palette = palette,
        cornerRadius = 31.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(62.dp)
            .graphicsLayer {
                scaleX = barScale
                scaleY = barScale
            }
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp)
        ) {
            val totalWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val slotWidthDp = maxWidth / tabs.size
            val slotWidthPx = totalWidthPx / tabs.size
            val activeIdx = if (isDragging) hoveredIdx else selectedIdx
            val restingCenterPx = slotWidthPx * (activeIdx + 0.5f)
            val minCenterPx = slotWidthPx * 0.5f
            val maxCenterPx = totalWidthPx - slotWidthPx * 0.5f

            val rawCenterPx = dragCenterPx?.let { raw ->
                when {
                    raw < minCenterPx -> minCenterPx - (minCenterPx - raw) * 0.22f
                    raw > maxCenterPx -> maxCenterPx + (raw - maxCenterPx) * 0.22f
                    else -> raw
                }
            } ?: restingCenterPx

            val animatedLeftDp: Dp by animateDpAsState(
                targetValue = with(density) { (rawCenterPx - slotWidthPx * 0.5f).toDp() },
                animationSpec = if (isDragging) {
                    spring(dampingRatio = 0.9f, stiffness = 1200f)
                } else {
                    spring(dampingRatio = 0.72f, stiffness = 380f)
                },
                label = "tabLensOffset"
            )

            val lensScaleX by animateFloatAsState(
                targetValue = if (isDragging) 1.12f else 1f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f),
                label = "lensScaleX"
            )
            val lensScaleY by animateFloatAsState(
                targetValue = if (isDragging) 1.08f else 1f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f),
                label = "lensScaleY"
            )

            Box(
                modifier = Modifier
                    .offset(x = animatedLeftDp)
                    .width(slotWidthDp)
                    .fillMaxHeight()
                    .graphicsLayer {
                        scaleX = lensScaleX
                        scaleY = lensScaleY
                        alpha = if (inBar || isDragging) 1f else 0f
                    }
                    .clip(CircleShape)
                    .background(
                        if (palette.isAmoled) Color.White.copy(alpha = if (isDragging) 0.24f else 0.17f)
                        else palette.accent.copy(alpha = if (isDragging) 0.38f else 0.28f)
                    )
                    .border(
                        width = 0.6.dp,
                        color = if (palette.isAmoled) Color.White.copy(alpha = 0.14f) else palette.accentLight.copy(alpha = 0.26f),
                        shape = CircleShape
                    )
            )
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(tabs.size, totalWidthPx) {
                        detectHorizontalDragGestures(
                            onDragStart = { startOffset ->
                                isDragging = true
                                dragCenterPx = startOffset.x
                                val idx = (startOffset.x / slotWidthPx).toInt().coerceIn(0, tabs.lastIndex)
                                hoveredIdx = idx
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val nextX = (dragCenterPx ?: restingCenterPx) + dragAmount
                                dragCenterPx = nextX
                                val idx = (nextX / slotWidthPx).toInt().coerceIn(0, tabs.lastIndex)
                                if (hoveredIdx != idx) {
                                    hoveredIdx = idx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            },
                            onDragEnd = {
                                val target = tabs[hoveredIdx.coerceIn(0, tabs.lastIndex)]
                                isDragging = false
                                dragCenterPx = null
                                onSelectTab(target)
                            },
                            onDragCancel = {
                                isDragging = false
                                dragCenterPx = null
                            }
                        )
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { idx, tab ->
                    val slotCenter = slotWidthPx * (idx + 0.5f)
                    val dist = abs(rawCenterPx - slotCenter)
                    val prox = (1f - dist / slotWidthPx).coerceIn(0f, 1f)
                    val isSelected = idx == activeIdx && (inBar || isDragging)
                    val iconScale = if (isDragging) 1f + 0.14f * prox else if (isSelected) 1.04f else 1f
                    val icon = when (tab) {
                        RootTab.HOME -> if (isSelected) Icons.Filled.Home else Icons.Outlined.Home
                        RootTab.SEARCH -> if (isSelected) Icons.Filled.Search else Icons.Outlined.Search
                        RootTab.LIBRARY -> if (isSelected) Icons.Filled.LibraryMusic else Icons.Outlined.LibraryMusic
                        RootTab.SETTINGS -> if (isSelected) Icons.Filled.Settings else Icons.Outlined.Settings
                    }
                    val tint = when {
                        isDragging && prox > 0.45f -> if (palette.isAmoled) Color.White else palette.accentLight
                        isSelected -> Color.White
                        else -> palette.textMuted
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(24.dp))
                            .graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectTab(tab)
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = tab.label,
                            tint = tint,
                            modifier = Modifier.size(21.dp)
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = tab.label,
                            color = tint,
                            fontSize = 10.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun OfflineModeBanner(
    downloadedCount: Int,
    palette: ZSPalette,
    onOpenDownloads: () -> Unit,
    onDisable: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassSurface(
        palette = palette,
        cornerRadius = 18.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenDownloads),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.CloudOff,
                    contentDescription = null,
                    tint = palette.accentLight,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Mode hors-ligne actif · $downloadedCount titre${if (downloadedCount > 1) "s" else ""}",
                    color = palette.textPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "Désactiver",
                color = palette.accentLight,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onDisable)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

/**
 * Mini-player bar: clicking anywhere outside the Like / Play-Pause icons opens
 * FullPlayerScreen ONLY. It never opens the multi-artist picker sheet.
 */
@Composable
fun FloatingMiniPlayer(
    track: Track,
    isPlaying: Boolean,
    isLiked: Boolean,
    clockState: StateFlow<PlaybackClockState>,
    isOffline: Boolean = false,
    streamMeta: StreamMeta? = null,
    localCoverFile: File? = null,
    palette: ZSPalette,
    onOpenFullPlayer: () -> Unit,
    onToggleLike: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit = {},
    onNext: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val dragX = remember { Animatable(0f) }

    GlassSurface(
        palette = palette,
        cornerRadius = 22.dp,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { translationX = dragX.value }
            .pointerInput(track.id) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        scope.launch {
                            dragX.snapTo((dragX.value + dragAmount * 0.45f).coerceIn(-160f, 160f))
                        }
                    },
                    onDragEnd = {
                        val delta = dragX.value
                        scope.launch {
                            dragX.animateTo(0f, animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f))
                        }
                        if (delta < -65f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onNext()
                        } else if (delta > 65f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPrevious()
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            dragX.animateTo(0f, animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f))
                        }
                    }
                )
            }
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onOpenFullPlayer()
            }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = localCoverFile ?: sizedThumb(track.thumbnail, 160),
                    contentDescription = track.displayTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.cardFillStrong)
                )
                Spacer(modifier = Modifier.width(11.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.displayTitle,
                        color = palette.textPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isOffline || streamMeta?.isCached == true) {
                            Icon(
                                imageVector = Icons.Filled.DownloadDone,
                                contentDescription = null,
                                tint = palette.accentLight,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(
                            text = track.artistLine,
                            color = palette.textMuted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (streamMeta?.isZsQuality == true) {
                            Text(
                                text = " • ZS Quality",
                                color = if (palette.isAmoled) Color.White.copy(alpha = 0.75f) else palette.accentLight,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleLike()
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = "Liker",
                        tint = if (isLiked) palette.accentLight else palette.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onTogglePlayPause()
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                ) {
                    AnimatedContent(
                        targetState = isPlaying,
                        transitionSpec = {
                            (fadeIn(tween(110)) + scaleIn(initialScale = 0.78f)) togetherWith
                                (fadeOut(tween(90)) + scaleOut(targetScale = 0.78f))
                        },
                        label = "miniPlayPause"
                    ) { playing ->
                        Icon(
                            imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playing) "Pause" else "Lecture",
                            tint = palette.textPrimary,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                }
            }
            MiniPlayerProgressBar(
                clockState = clockState,
                fallbackDurationSec = track.seconds.toDouble(),
                palette = palette
            )
        }
    }
}

@Composable
private fun MiniPlayerProgressBar(
    clockState: StateFlow<PlaybackClockState>,
    fallbackDurationSec: Double,
    palette: ZSPalette
) {
    val clock by clockState.collectAsState()
    val dur = clock.durationSec.coerceAtLeast(fallbackDurationSec).coerceAtLeast(1.0)
    val progress = (clock.currentTimeSec / dur).toFloat().coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(2.dp)
            .background(Color.White.copy(alpha = 0.08f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress)
                .fillMaxHeight()
                .background(if (palette.isAmoled) Color.White else palette.accentLight)
        )
    }
}

@Composable
fun ToastBanner(
    message: String?,
    palette: ZSPalette,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = !message.isNullOrBlank(),
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier
    ) {
        GlassSurface(palette = palette, cornerRadius = 16.dp) {
            Text(
                text = message.orEmpty(),
                color = palette.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ShimmerBox(
    palette: ZSPalette,
    cornerRadius: Dp = 12.dp,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val translate by transition.animateFloat(
        initialValue = -200f,
        targetValue = 700f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerX"
    )
    val brush = Brush.linearGradient(
        colors = listOf(
            palette.cardFill,
            Color.White.copy(alpha = 0.14f),
            palette.cardFill
        ),
        start = Offset(translate, 0f),
        end = Offset(translate + 240f, 240f)
    )
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(brush)
    )
}
