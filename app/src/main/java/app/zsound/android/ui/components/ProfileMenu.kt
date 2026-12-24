package app.zsound.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zsound.android.model.PlayRecord
import app.zsound.android.model.ZsPseudo
import app.zsound.android.ui.screens.TopBackBar
import app.zsound.android.ui.theme.GlassSurface
import app.zsound.android.ui.theme.ZSPalette
import kotlin.math.roundToInt

/** Round profile picture: the initial of the pseudo, a neutral icon while there is none. */
@Composable
fun ProfileAvatar(
    palette: ZSPalette,
    pseudo: String,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    val initial = ZsPseudo.initial(pseudo)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(if (initial != null) palette.accent else palette.cardFillStrong)
            .semantics { contentDescription = "Profil" },
        contentAlignment = Alignment.Center
    ) {
        if (initial != null) {
            Text(initial, color = Color.White, fontSize = (size.value * 0.44f).sp, fontWeight = FontWeight.SemiBold)
        } else {
            Icon(
                imageVector = Icons.Filled.Person,
                contentDescription = null,
                tint = palette.textSecondary,
                modifier = Modifier.size(size * 0.55f)
            )
        }
    }
}

/** Asks for the pseudo; an empty name removes it. */
@Composable
fun PseudoDialog(pseudo: String, palette: ZSPalette, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(pseudo) }
    val save = {
        onSave(text)
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Ton pseudo", color = palette.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(ZsPseudo.MAX_LENGTH) },
                singleLine = true,
                placeholder = { Text("Pseudo", color = palette.textMuted) },
                supportingText = { Text("Visible seulement sur ton téléphone", color = palette.textMuted) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary,
                    cursorColor = palette.accentLight,
                    focusedBorderColor = palette.accentLight,
                    unfocusedBorderColor = palette.edge
                )
            )
        },
        confirmButton = { TextButton(onClick = save) { Text("Enregistrer", color = palette.accentLight) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = palette.textMuted) } }
    )
}

/** Side menu, Spotify style: closes on an outside tap or a swipe to the left. */
@Composable
fun ProfileDrawer(
    open: Boolean,
    palette: ZSPalette,
    pseudo: String,
    onPseudoChange: (String) -> Unit,
    onClose: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenRecents: () -> Unit,
    onOpenNews: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var editing by remember { mutableStateOf(false) }
    if (editing) PseudoDialog(pseudo, palette, onSave = onPseudoChange, onDismiss = { editing = false })
    AnimatedVisibility(visible = open, enter = fadeIn(), exit = fadeOut()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.42f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)
        )
    }
    AnimatedVisibility(
        visible = open,
        enter = slideInHorizontally(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) { -it },
        exit = slideOutHorizontally(spring(dampingRatio = 0.92f, stiffness = Spring.StiffnessMedium)) { -it }
    ) {
        var dragX by remember { mutableFloatStateOf(0f) }
        GlassSurface(
            palette = palette,
            cornerRadius = 30.dp,
            modifier = Modifier
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(start = 8.dp, top = 8.dp, bottom = 8.dp)
                .width(320.dp)
                .fillMaxHeight()
                .offset { IntOffset(dragX.roundToInt(), 0) }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (dragX < -140f) onClose()
                            dragX = 0f
                        },
                        onDragCancel = { dragX = 0f },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            dragX = (dragX + amount).coerceAtMost(0f)
                        }
                    )
                }
        ) {
            Column(modifier = Modifier.fillMaxSize().background(palette.surface.copy(alpha = 0.9f))) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editing = true }
                        .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ProfileAvatar(palette = palette, pseudo = pseudo, size = 52.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = pseudo.ifEmpty { "Choisir un pseudo" },
                            color = palette.textPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (pseudo.isNotEmpty()) Text("Modifier le pseudo", color = palette.textMuted, fontSize = 13.sp)
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(0.6.dp)
                        .background(palette.edge)
                )
                DrawerRow(Icons.Filled.BarChart, "Stats d'écoute", palette, onOpenStats)
                DrawerRow(Icons.Filled.History, "Récents", palette, onOpenRecents)
                DrawerRow(Icons.Filled.NotificationsActive, "Fil d'actualités", palette, onOpenNews)
                DrawerRow(Icons.Filled.Settings, "Préférences et confidentialité", palette, onOpenSettings)
            }
        }
    }
}

@Composable
private fun DrawerRow(icon: ImageVector, title: String, palette: ZSPalette, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = palette.textPrimary, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Settings → Compte & Synchronisation. */
@Composable
fun ListeningStatsScreen(
    playLog: List<PlayRecord>,
    palette: ZSPalette,
    bottomPadding: Dp,
    onBack: () -> Unit
) {
    val plays = remember(playLog) { playLog.filter { it.countsAsPlay } }
    val totalMinutes = remember(playLog) { playLog.sumOf { it.secs } / 60 }
    val topArtists = remember(plays) {
        plays.groupingBy { it.track.artist }.eachCount().entries.sortedByDescending { it.value }.take(5)
    }
    val topTracks = remember(plays) {
        plays.groupBy { it.track.id }.values.sortedByDescending { it.size }.take(10).map { it.first().track to it.size }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        TopBackBar(title = "Stats d'écoute", palette = palette, onBack = onBack)
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    text = if (totalMinutes >= 60) "${totalMinutes / 60} h ${totalMinutes % 60} min" else "$totalMinutes min",
                    color = palette.accentLight,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold
                )
                Text("d'écoute sur cet appareil · ${plays.size} écoutes", color = palette.textMuted, fontSize = 13.sp)
                Spacer(modifier = Modifier.height(12.dp))
                Text("Top artistes", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            items(topArtists) { (artist, count) -> StatLine(artist, "$count écoutes", palette) }
            item {
                Spacer(modifier = Modifier.height(12.dp))
                Text("Top titres", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            items(topTracks) { (track, count) -> StatLine("${track.displayTitle} · ${track.artistLine}", "$count écoutes", palette) }
            if (plays.isEmpty()) {
                item { Text("Écoute quelques titres pour voir tes stats ici.", color = palette.textMuted, fontSize = 14.sp) }
            }
        }
    }
}

@Composable
private fun StatLine(title: String, value: String, palette: ZSPalette) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(value, color = palette.textMuted, fontSize = 13.sp)
    }
}
