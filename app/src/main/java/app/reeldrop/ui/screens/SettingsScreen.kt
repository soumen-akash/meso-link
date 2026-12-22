package app.reeldrop.ui.screens

import android.os.Environment
import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.reeldrop.domain.model.AppSettings
import app.reeldrop.domain.model.MediaFormatters
import app.reeldrop.domain.model.StorageLocationType
import app.reeldrop.domain.model.ThemePreference
import app.reeldrop.ui.components.GlassCard
import app.reeldrop.ui.components.GradientActionButton
import app.reeldrop.ui.theme.LocalReelDropColors

@Composable
fun SettingsScreen(
    settings: AppSettings,
    isUpdatingEngine: Boolean,
    onSelectTheme: (ThemePreference) -> Unit,
    onSelectStorageType: (StorageLocationType) -> Unit,
    onPickCustomFolder: () -> Unit,
    onToggleAutoClipboard: (Boolean) -> Unit,
    onToggleEmbedArtwork: (Boolean) -> Unit,
    onToggleInstantDownload: (Boolean) -> Unit,
    onCheckEngineUpdates: () -> Unit,
    onClearStagingCache: () -> Unit
) {
    val c = LocalReelDropColors.current
    val availableBytes = remember {
        runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            stat.availableBytes
        }.getOrDefault(0L)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Column {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                color = c.textPrimary
            )
            Text(
                text = "Theme, save folder, and app options",
                style = MaterialTheme.typography.bodyMedium,
                color = c.textMuted
            )
        }

        SectionHeader("Theme")
        GlassCard(strong = true, contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemePreference.entries.forEach { pref ->
                    val active = settings.themePreference == pref
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) c.accentPrimary else Color.Transparent)
                            .border(
                                1.dp,
                                if (active) c.accentPrimary else c.glassBorder,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectTheme(pref) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = pref.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) Color.White else c.textSecondary
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionHeader("Save Location")
            if (availableBytes > 0L) {
                Text(
                    text = "${MediaFormatters.formatBytes(availableBytes)} free",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.accentSecondary
                )
            }
        }

        GlassCard(strong = true, contentPadding = PaddingValues(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StorageLocationType.entries.forEach { locType ->
                    val active = settings.defaultStorageType == locType
                    val subtitle = if (locType == StorageLocationType.CUSTOM_SAF && !settings.customFolderName.isNullOrBlank()) {
                        "Selected: ${settings.customFolderName}"
                    } else {
                        locType.subtitle
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (active) c.accentPrimary.copy(alpha = 0.16f) else Color.Transparent)
                            .border(
                                1.dp,
                                if (active) c.accentPrimary else c.glassBorder,
                                RoundedCornerShape(14.dp)
                            )
                            .clickable {
                                if (locType == StorageLocationType.CUSTOM_SAF && settings.customTreeUri.isNullOrBlank()) {
                                    onPickCustomFolder()
                                } else {
                                    onSelectStorageType(locType)
                                }
                            }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = locType.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = c.textPrimary
                            )
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.textMuted
                            )
                        }
                        if (locType == StorageLocationType.CUSTOM_SAF) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.accentSecondary.copy(alpha = 0.18f))
                                    .clickable { onPickCustomFolder() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderOpen,
                                        contentDescription = null,
                                        tint = c.accentSecondary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "Browse",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.accentSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        SectionHeader("Options")
        GlassCard(strong = true, contentPadding = PaddingValues(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ToggleSettingRow(
                    title = "Detect copied links",
                    subtitle = "Spot copied video links when opening the app",
                    checked = settings.autoDetectClipboard,
                    onCheckedChange = onToggleAutoClipboard
                )

                ToggleSettingRow(
                    title = "Audio cover image",
                    subtitle = "Save video thumbnail as song cover",
                    checked = settings.embedAudioArtwork,
                    onCheckedChange = onToggleEmbedArtwork
                )

                ToggleSettingRow(
                    title = "Instant download",
                    subtitle = "Save best video right away without popup",
                    checked = settings.instantDownload,
                    onCheckedChange = onToggleInstantDownload
                )
            }
        }

        SectionHeader("Maintenance")
        GlassCard(strong = true, contentPadding = PaddingValues(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "Platform support updates",
                            style = MaterialTheme.typography.titleMedium,
                            color = c.textPrimary
                        )
                        Text(
                            text = "Keep video downloads working smoothly",
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textMuted
                        )
                    }
                    GradientActionButton(
                        text = if (isUpdatingEngine) "Checking..." else "Check Updates",
                        enabled = !isUpdatingEngine,
                        leadingIcon = {
                            if (isUpdatingEngine) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.SystemUpdateAlt,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        },
                        onClick = onCheckEngineUpdates
                    )
                }

                GlassCard(
                    onClick = onClearStagingCache,
                    cornerRadius = 14.dp,
                    contentPadding = PaddingValues(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CleaningServices,
                            contentDescription = null,
                            tint = c.textSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = "  Clear Temporary Files",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.textPrimary
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SectionHeader(title: String) {
    val c = LocalReelDropColors.current
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = c.textMuted
    )
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val c = LocalReelDropColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = c.textMuted
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
