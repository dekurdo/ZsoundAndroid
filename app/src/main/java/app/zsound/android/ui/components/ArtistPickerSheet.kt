package app.zsound.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ArrowCircleDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zsound.android.model.ArtistParser
import app.zsound.android.model.CollectionItem
import app.zsound.android.model.CollectionKind
import app.zsound.android.model.LocalPlaylist
import app.zsound.android.model.Track
import app.zsound.android.model.sizedThumb
import app.zsound.android.ui.theme.ZSPalette
import app.zsound.android.ui.viewmodel.ArtistPickerState
import coil.compose.AsyncImage
import kotlin.math.abs

/**
 * Spotify-style multi-artist picker sheet, invoked exclusively from FullPlayerScreen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistPickerBottomSheet(
    state: ArtistPickerState,
    palette: ZSPalette,
    isArtistFollowed: (String?) -> Boolean,
    onToggleFollow: (CollectionItem) -> Unit,
    onSelectArtist: (String, String) -> Unit,
    onSelectAlbum: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
            Text(
                text = "Artistes",
                color = palette.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(14.dp))
            state.rows.forEach { row ->
                val artistId = row.browseId
                val followed = isArtistFollowed(artistId)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !artistId.isNullOrBlank()) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (!artistId.isNullOrBlank()) onSelectArtist(artistId, row.resolvedName)
                        }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!row.avatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = sizedThumb(row.avatarUrl, 160),
                            contentDescription = row.resolvedName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(palette.cardFillStrong)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF18181D))
                                .border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = ArtistParser.initials(row.resolvedName),
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = row.resolvedName,
                            color = palette.textPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = row.subtitle,
                            color = palette.textMuted,
                            fontSize = 12.5.sp
                        )
                    }
                    if (!artistId.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleFollow(
                                    CollectionItem(
                                        id = artistId,
                                        kind = CollectionKind.ARTIST,
                                        title = row.resolvedName,
                                        thumbnail = row.avatarUrl.orEmpty()
                                    )
                                )
                            },
                            shape = CircleShape,
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (followed) palette.accentLight else Color.White.copy(alpha = 0.28f)
                            )
                        ) {
                            Text(
                                text = if (followed) "Abonné" else "Suivre",
                                color = if (followed) palette.accentLight else palette.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
            if (state.track.album.isNotBlank() && !state.track.albumId.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectAlbum(state.track.albumId, state.track.album)
                        }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = sizedThumb(state.track.thumbnail, 160),
                        contentDescription = state.track.album,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.cardFillStrong)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.track.album,
                            color = palette.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Album / Single",
                            color = palette.textMuted,
                            fontSize = 12.5.sp
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.Album,
                        contentDescription = null,
                        tint = palette.textMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackActionsBottomSheet(
    track: Track,
    isLiked: Boolean,
    isDownloaded: Boolean = false,
    isDownloading: Boolean = false,
    playlists: List<LocalPlaylist>,
    playbackSpeed: Float,
    onSelectSpeed: (Float) -> Unit,
    palette: ZSPalette,
    /** Real stream format, shown when this track is the one playing. */
    streamInfo: String? = null,
    onToggleLike: () -> Unit,
    onDownload: () -> Unit = {},
    onCancelDownload: () -> Unit = {},
    onDeleteDownload: () -> Unit = {},
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onStartMix: () -> Unit,
    onAddToPlaylist: (LocalPlaylist) -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenAlbum: ((String, String) -> Unit)?,
    onDismiss: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var showPlaylists by remember { mutableStateOf(false) }
    var showSpeeds by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.surface,
        contentColor = palette.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = sizedThumb(track.thumbnail, 180),
                    contentDescription = track.displayTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.cardFillStrong)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.displayTitle,
                        color = palette.textPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artistLine,
                        color = palette.textMuted,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (streamInfo != null) {
                        Text(
                            text = streamInfo,
                            color = palette.accentLight,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            Spacer(modifier = Modifier.height(6.dp))

            if (showSpeeds) {
                listOf(0.5f, 0.75f, 0.85f, 1f, 1.15f, 1.25f, 1.5f, 1.75f, 2f).forEach { speed ->
                    val active = abs(playbackSpeed - speed) < 0.01f
                    ActionSheetItem(
                        icon = if (active) Icons.Filled.Check else Icons.Filled.Speed,
                        label = if (speed == 1f) "1× (Normal)" else speedLabel(speed),
                        tint = if (active) palette.accentLight else palette.textMuted,
                        palette = palette
                    ) {
                        onSelectSpeed(speed)
                        onDismiss()
                    }
                }
            } else if (!showPlaylists) {
                ActionSheetItem(
                    icon = if (isLiked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    label = if (isLiked) "Retirer des titres likés" else "Ajouter aux titres likés",
                    tint = if (isLiked) palette.accentLight else palette.textPrimary,
                    palette = palette
                ) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggleLike()
                    onDismiss()
                }
                when {
                    isDownloaded -> ActionSheetItem(
                        icon = Icons.Filled.DeleteOutline,
                        label = "Supprimer le téléchargement hors-ligne",
                        tint = Color(0xFFFF6B6B),
                        palette = palette
                    ) {
                        onDeleteDownload()
                        onDismiss()
                    }
                    isDownloading -> ActionSheetItem(
                        icon = Icons.Filled.ArrowCircleDown,
                        label = "Annuler le téléchargement",
                        tint = palette.accentLight,
                        palette = palette
                    ) {
                        onCancelDownload()
                        onDismiss()
                    }
                    else -> ActionSheetItem(
                        icon = Icons.Filled.ArrowCircleDown,
                        label = "Télécharger hors-ligne",
                        tint = palette.accentLight,
                        palette = palette
                    ) {
                        onDownload()
                        onDismiss()
                    }
                }
                ActionSheetItem(
                    icon = Icons.Filled.PlaylistPlay,
                    label = "Lire juste après",
                    palette = palette
                ) {
                    onPlayNext()
                    onDismiss()
                }
                ActionSheetItem(
                    icon = Icons.AutoMirrored.Filled.QueueMusic,
                    label = "Ajouter à la file d'attente",
                    palette = palette
                ) {
                    onAddToQueue()
                    onDismiss()
                }
                ActionSheetItem(
                    icon = Icons.Filled.Radio,
                    label = "Lancer la radio du titre",
                    palette = palette
                ) {
                    onStartMix()
                    onDismiss()
                }
                ActionSheetItem(
                    icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                    label = "Ajouter à une playlist",
                    palette = palette
                ) {
                    showPlaylists = true
                }
                ActionSheetItem(
                    icon = Icons.Filled.Speed,
                    label = "Vitesse de lecture · ${speedLabel(playbackSpeed)}",
                    palette = palette
                ) {
                    showSpeeds = true
                }
                if (onOpenAlbum != null && !track.albumId.isNullOrBlank() && track.album.isNotBlank()) {
                    ActionSheetItem(
                        icon = Icons.Filled.Album,
                        label = "Voir l'album (${track.album})",
                        palette = palette
                    ) {
                        onDismiss()
                        onOpenAlbum(track.albumId, track.album)
                    }
                }
            } else {
                ActionSheetItem(
                    icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                    label = "Nouvelle playlist...",
                    tint = palette.accentLight,
                    palette = palette
                ) {
                    onDismiss()
                    onCreatePlaylist()
                }
                playlists.forEach { pl ->
                    val alreadyIn = pl.tracks.any { it.id == track.id }
                    ActionSheetItem(
                        icon = if (alreadyIn) Icons.Filled.Check else Icons.AutoMirrored.Filled.QueueMusic,
                        label = "${pl.title} (${pl.tracks.size})",
                        palette = palette
                    ) {
                        onAddToPlaylist(pl)
                        onDismiss()
                    }
                }
            }
        }
    }
}

private fun speedLabel(speed: Float): String = "${speed.toString().removeSuffix(".0")}×"

@Composable
private fun ActionSheetItem(
    icon: ImageVector,
    label: String,
    palette: ZSPalette,
    tint: Color = palette.textPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            color = palette.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun CreatePlaylistDialog(
    palette: ZSPalette,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        titleContentColor = palette.textPrimary,
        textContentColor = palette.textSecondary,
        title = { Text("Nouvelle playlist", fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                singleLine = true,
                placeholder = { Text("Nom de la playlist", color = palette.textMuted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary,
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.edge
                )
            )
        },
        confirmButton = {
            Button(
                onClick = { if (title.isNotBlank()) onConfirm(title) },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
            ) {
                Text("Créer", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annuler", color = palette.textMuted)
            }
        }
    )
}
