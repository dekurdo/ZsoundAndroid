package app.zsound.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import app.zsound.android.player.EQPreset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import java.util.Locale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zsound.android.BuildConfig
import app.zsound.android.data.UserPrefs
import app.zsound.android.model.AppThemeMode
import app.zsound.android.model.AudioQuality
import app.zsound.android.model.formatStorageBytes
import app.zsound.android.ui.components.ProfileAvatar
import app.zsound.android.ui.components.PseudoDialog
import app.zsound.android.ui.theme.ZSPalette
import app.zsound.android.ui.theme.ZsoundLogoMark
import app.zsound.android.ui.viewmodel.UpdateUiState
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    prefs: UserPrefs,
    updateState: UpdateUiState,
    offlineCount: Int,
    offlineBytes: Long,
    pendingRedownloadCount: Int,
    bottomPadding: Dp,
    palette: ZSPalette,
    onPseudoChange: (String) -> Unit,
    onThemeChange: (AppThemeMode) -> Unit,
    onWifiQualityChange: (AudioQuality) -> Unit,
    onCellularQualityChange: (AudioQuality) -> Unit,
    onDownloadQualityChange: (AudioQuality) -> Unit,
    onOfflineModeChange: (Boolean) -> Unit,
    onOpenDownloads: () -> Unit,
    onDeleteAllOffline: () -> Unit,
    onAudioCacheCapChange: (Int) -> Unit = {},
    onClearAudioCache: () -> Unit = {},
    onNormalizeChange: (Boolean) -> Unit,
    onZsEnhancementChange: (Boolean) -> Unit,
    onZsProfileChange: (String) -> Unit,
    onAutoplayChange: (Boolean) -> Unit,
    onCrossfadeChange: (Int) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onEqEnabledChange: (Boolean) -> Unit,
    onEqPresetChange: (EQPreset) -> Unit,
    onEqBandChange: (Int, Double) -> Unit,
    onBassBoostChange: (Double) -> Unit,
    onResetEq: () -> Unit,
    onFridayRadarNotifChange: (Boolean) -> Unit,
    onOpenImportSheet: () -> Unit,
    onExportJson: () -> Unit,
    onExportM3u: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onRedownloadPending: () -> Unit,
    onCheckUpdates: () -> Unit,
    onInstallUpdate: () -> Unit
) {
    var askClearAllOffline by remember { mutableStateOf(false) }
    var showEqSheet by remember { mutableStateOf(false) }
    var editPseudo by remember { mutableStateOf(false) }
    if (editPseudo) PseudoDialog(prefs.pseudo, palette, onSave = onPseudoChange, onDismiss = { editPseudo = false })
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item(key = "settings_title") {
            Text(
                text = "Réglages",
                color = palette.textPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )
        }

        item(key = "profile_section") {
            SettingsCard(title = "Profil", palette = palette) {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { editPseudo = true },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ProfileAvatar(palette = palette, pseudo = prefs.pseudo, size = 44.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Pseudo", color = palette.textMuted, fontSize = 12.5.sp)
                        Text(
                            text = prefs.pseudo.ifEmpty { "Choisir un pseudo" },
                            color = palette.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                    Text("Modifier", color = palette.accentLight, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        item(key = "theme_section") {
            SettingsCard(title = "Apparence", palette = palette) {
                Text("Thème de l'interface", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppThemeMode.entries.forEach { mode ->
                        val active = prefs.themeMode == mode
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) palette.accent.copy(alpha = 0.22f) else palette.cardFill)
                                .border(
                                    1.dp,
                                    if (active) palette.accentLight else palette.edge,
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable { onThemeChange(mode) }
                                .padding(12.dp)
                        ) {
                            Text(
                                text = mode.title,
                                color = if (active) palette.accentLight else palette.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = mode.subtitle,
                                color = palette.textMuted,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            }
        }

        item(key = "quality_wifi_section") {
            SettingsCard(title = "Qualité audio en Wi-Fi", palette = palette) {
                AudioQuality.entries.forEachIndexed { idx, q ->
                    QualityRow(
                        quality = q,
                        active = prefs.wifiQuality == q,
                        palette = palette,
                        onClick = { onWifiQualityChange(q) }
                    )
                    if (idx < AudioQuality.entries.lastIndex) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
                    }
                }
            }
        }

        item(key = "quality_cell_section") {
            SettingsCard(title = "Qualité audio en cellulaire", palette = palette) {
                AudioQuality.entries.forEachIndexed { idx, q ->
                    QualityRow(
                        quality = q,
                        active = prefs.cellularQuality == q,
                        palette = palette,
                        onClick = { onCellularQualityChange(q) }
                    )
                    if (idx < AudioQuality.entries.lastIndex) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
                    }
                }
            }
        }

        item(key = "playback_section") {
            SettingsCard(title = "Audio et égaliseur", palette = palette) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (prefs.eqEnabled) palette.accent.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable { showEqSheet = true }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Égaliseur 6 bandes & Bass Boost",
                            color = palette.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (prefs.eqEnabled) {
                                "${prefs.eqPreset.title} · Appliqué automatiquement"
                            } else {
                                "Désactivé (géré uniquement ici)"
                            },
                            color = if (prefs.eqEnabled) palette.accentLight else palette.textMuted,
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        text = "Régler",
                        color = palette.accentLight,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), modifier = Modifier.padding(vertical = 8.dp))
                ToggleRow(
                    title = "ZS Quality Enhancement",
                    subtitle = "Traitement 32-bit float : limiteur doux et clarté subtile",
                    checked = prefs.zsQualityEnhancement,
                    palette = palette,
                    onCheckedChange = onZsEnhancementChange
                )
                if (prefs.zsQualityEnhancement) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        app.zsound.android.player.ZsQualityProfile.entries.forEach { profile ->
                            val active = prefs.zsQualityProfile == profile.key
                            Text(
                                text = profile.title,
                                color = if (active) Color.Black else palette.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .background(if (active) Color.White else palette.cardFill)
                                    .border(0.7.dp, if (active) Color.Transparent else palette.edge, CircleShape)
                                    .clickable { onZsProfileChange(profile.key) }
                                    .padding(vertical = 8.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), modifier = Modifier.padding(vertical = 8.dp))
                ToggleRow(
                    title = "Normalisation du son",
                    subtitle = "Équilibre le volume entre les titres (LUFS)",
                    checked = prefs.normalizeVolume,
                    palette = palette,
                    onCheckedChange = onNormalizeChange
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), modifier = Modifier.padding(vertical = 8.dp))
                ToggleRow(
                    title = "Lecture automatique",
                    subtitle = "Enchaîne avec des titres similaires à la fin de la file",
                    checked = prefs.autoplay,
                    palette = palette,
                    onCheckedChange = onAutoplayChange
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), modifier = Modifier.padding(vertical = 8.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Fondu enchaîné (Crossfade)", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    val cfSec = prefs.crossfadeSeconds.roundToInt()
                    Text(
                        text = if (cfSec == 0) "Désactivé" else "$cfSec s",
                        color = palette.accentLight,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = prefs.crossfadeSeconds.toFloat().coerceIn(0f, 12f),
                    onValueChange = { onCrossfadeChange(it.roundToInt()) },
                    valueRange = 0f..12f,
                    steps = 11,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = palette.accent,
                        inactiveTrackColor = palette.cardFillStrong
                    )
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Vitesse de lecture", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text("${String.format(Locale.US, "%.2f", prefs.playbackSpeed)}×", color = palette.accentLight, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0.85f, 1.0f, 1.15f, 1.25f).forEach { sp ->
                        val active = abs(prefs.playbackSpeed.toFloat() - sp) < 0.02f
                        Text(
                            text = "${sp}×",
                            color = if (active) Color.White else palette.textSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) palette.accent else palette.cardFill)
                                .clickable { onSpeedChange(sp) }
                                .padding(vertical = 8.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        item(key = "offline_storage_section") {
            SettingsCard(title = "Stockage et hors-ligne", palette = palette) {
                ToggleRow(
                    title = "Mode hors-ligne",
                    subtitle = "Bloque le streaming réseau et n'affiche que les titres téléchargés",
                    checked = prefs.offlineMode,
                    palette = palette,
                    onCheckedChange = onOfflineModeChange
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), modifier = Modifier.padding(vertical = 8.dp))
                Text(
                    text = "Qualité des téléchargements",
                    color = palette.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                val dlChoices = listOf(AudioQuality.LOW, AudioQuality.NORMAL, AudioQuality.ZS)
                dlChoices.forEachIndexed { idx, q ->
                    QualityRow(
                        quality = q,
                        active = prefs.downloadQuality == q,
                        palette = palette,
                        onClick = { onDownloadQualityChange(q) }
                    )
                    if (idx < dlChoices.lastIndex) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), modifier = Modifier.padding(vertical = 8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenDownloads)
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Espace hors-ligne utilisé",
                            color = palette.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "${formatStorageBytes(offlineBytes)} · $offlineCount titre${if (offlineCount > 1) "s" else ""}",
                            color = palette.accentLight,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text("Gérer", color = palette.accentLight, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                if (offlineCount > 0) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { askClearAllOffline = true },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteSweep,
                            contentDescription = null,
                            tint = Color(0xFFFF6B6B),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Supprimer tous les téléchargements",
                            color = Color(0xFFFF6B6B),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                var audioCacheBytes by remember { mutableStateOf(app.zsound.android.data.AudioDiskCache.totalUsageBytes()) }
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Cache audio instantané",
                        color = palette.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Utilisé : ${formatStorageBytes(audioCacheBytes)} · Replays et retours instantanés",
                        color = palette.textMuted,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(1024 to "1 Go", 2048 to "2 Go", 5120 to "5 Go").forEach { (mb, label) ->
                            val active = prefs.audioCacheMaxMb == mb
                            Text(
                                text = label,
                                color = if (active) Color.Black else palette.textPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .background(if (active) Color.White else palette.cardFill)
                                    .border(0.7.dp, if (active) Color.Transparent else palette.edge, CircleShape)
                                    .clickable {
                                        onAudioCacheCapChange(mb)
                                        audioCacheBytes = app.zsound.android.data.AudioDiskCache.totalUsageBytes()
                                    }
                                    .padding(vertical = 8.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            onClearAudioCache()
                            audioCacheBytes = 0L
                        },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Vider le cache audio",
                            color = palette.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        item(key = "radar_transfer_section") {
            SettingsCard(title = "Playlists et radar", palette = palette) {
                ToggleRow(
                    title = "Radar du vendredi (09h00)",
                    subtitle = "Notification locale des sorties de tes artistes suivis",
                    checked = prefs.fridayRadarNotifications,
                    palette = palette,
                    onCheckedChange = onFridayRadarNotifChange
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = palette.edge)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accent.copy(alpha = 0.14f))
                        .clickable(onClick = onOpenImportSheet)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, tint = palette.accentLight, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Importer une playlist",
                            color = palette.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Spotify, Apple Music, Deezer, CSV, M3U, JSON",
                            color = palette.textMuted,
                            fontSize = 12.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onExportJson,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.UploadFile, contentDescription = null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Exporter .JSON", color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onExportM3u,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.UploadFile, contentDescription = null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Exporter .M3U", color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        item(key = "backup_section") {
            SettingsCard(title = "Données et sauvegarde", palette = palette) {
                Text(
                    text = "Android Auto Backup actif : likes, playlists, réglages, EQ et liste hors-ligne sont sauvegardés automatiquement (sans les fichiers audio lourds).",
                    color = palette.textMuted,
                    fontSize = 12.sp
                )
                if (pendingRedownloadCount > 0) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = onRedownloadPending,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Retélécharger mes $pendingRedownloadCount titres hors-ligne",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onExportBackup,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Exporter .zsound", color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onImportBackup,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Importer .zsound", color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        item(key = "updates_section") {
            SettingsCard(title = "Mises à jour", palette = palette) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (updateState.updateAvailable) {
                                "Mise à jour v${updateState.latestVersion ?: ""} disponible"
                            } else {
                                "Mises à jour automatiques"
                            },
                            color = palette.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = updateState.statusText,
                            color = if (updateState.updateAvailable) palette.accentLight else palette.textMuted,
                            fontSize = 12.sp
                        )
                    }
                    IconButton(onClick = onCheckUpdates, enabled = !updateState.isChecking) {
                        if (updateState.isChecking) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = palette.accentLight, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = "Vérifier", tint = palette.accentLight)
                        }
                    }
                }
                if (updateState.isDownloading) {
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { updateState.downloadProgress },
                        modifier = Modifier.fillMaxWidth().clip(CircleShape),
                        color = palette.accent,
                        trackColor = palette.cardFillStrong
                    )
                }
                if (updateState.updateAvailable && !updateState.apkUrl.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = onInstallUpdate,
                        enabled = !updateState.isDownloading,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.CloudDownload, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (updateState.isDownloading) {
                                "Téléchargement ${(updateState.downloadProgress * 100).toInt()} %"
                            } else {
                                "Télécharger et installer v${updateState.latestVersion ?: ""}"
                            },
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        item(key = "about_section") {
            SettingsCard(title = "À propos", palette = palette) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ZsoundLogoMark(size = 38.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Zsound Android v${BuildConfig.VERSION_NAME}",
                            color = palette.textPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Audio & Paroles ZS",
                            color = palette.textMuted,
                            fontSize = 12.5.sp
                        )
                    }
                }
            }
        }
    }

    if (showEqSheet) {
        ModalBottomSheet(
            onDismissRequest = { showEqSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = palette.surface,
            contentColor = palette.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Égaliseur",
                        color = palette.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onResetEq) {
                        Text("Réinitialiser", color = palette.accentLight, fontWeight = FontWeight.SemiBold)
                    }
                }
                ToggleRow(
                    title = "Activer l'égaliseur",
                    subtitle = "Appliqué automatiquement à chaque morceau et hors-ligne",
                    checked = prefs.eqEnabled,
                    palette = palette,
                    onCheckedChange = onEqEnabledChange
                )
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(EQPreset.entries.size) { idx ->
                        val preset = EQPreset.entries[idx]
                        if (preset != EQPreset.CUSTOM) {
                            val active = prefs.eqPreset == preset
                            Text(
                                text = preset.title,
                                color = if (active) Color.Black else palette.textMuted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (active) Color.White else Color(0xFF18181D))
                                    .clickable { onEqPresetChange(preset) }
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
                EQPreset.bandLabels.forEachIndexed { idx, label ->
                    val valDb = prefs.eqBands.getOrElse(idx) { 0.0 }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "$label Hz",
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(54.dp)
                        )
                        Slider(
                            value = valDb.toFloat().coerceIn(-12f, 12f),
                            onValueChange = { onEqBandChange(idx, it.toDouble()) },
                            valueRange = -12f..12f,
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = palette.accent,
                                inactiveTrackColor = palette.cardFillStrong
                            )
                        )
                        Text(
                            text = String.format(Locale.US, "%+.0f dB", valDb),
                            color = if (prefs.eqEnabled) palette.accentLight else palette.textMuted,
                            fontSize = 11.5.sp,
                            modifier = Modifier.width(46.dp),
                            textAlign = TextAlign.End
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Bass Boost", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(String.format(Locale.US, "+%.1f dB", prefs.bassBoostDb), color = palette.accentLight, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = prefs.bassBoostDb.toFloat().coerceIn(0f, 6f),
                    onValueChange = { onBassBoostChange(it.toDouble()) },
                    valueRange = 0f..6f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = palette.accent,
                        inactiveTrackColor = palette.cardFillStrong
                    )
                )
            }
        }
    }

    if (askClearAllOffline) {
        AlertDialog(
            onDismissRequest = { askClearAllOffline = false },
            containerColor = palette.surface,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Tout supprimer ?", fontWeight = FontWeight.Bold) },
            text = { Text("$offlineCount titre${if (offlineCount > 1) "s" else ""} hors-ligne (${formatStorageBytes(offlineBytes)}) seront supprimés de cet appareil.") },
            confirmButton = {
                Button(
                    onClick = {
                        askClearAllOffline = false
                        onDeleteAllOffline()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD9383A))
                ) {
                    Text("Tout supprimer", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { askClearAllOffline = false }) {
                    Text("Annuler", color = palette.textMuted)
                }
            }
        )
    }
}

@Composable
private fun QualityRow(
    quality: AudioQuality,
    active: Boolean,
    palette: ZSPalette,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) palette.accent.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(quality.title, color = if (active) palette.accentLight else palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(quality.spec, color = palette.textMuted, fontSize = 12.sp)
        }
        if (active) {
            Text("Actif", color = palette.accentLight, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    palette: ZSPalette,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            color = palette.textMuted,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(palette.surface)
                .border(1.dp, palette.edge, RoundedCornerShape(18.dp))
                .padding(14.dp),
            content = content
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    palette: ZSPalette,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = palette.textMuted, fontSize = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = palette.accent,
                uncheckedThumbColor = palette.textMuted,
                uncheckedTrackColor = palette.cardFillStrong
            )
        )
    }
}
