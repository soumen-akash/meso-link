package app.reeldrop.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.reeldrop.data.DetectedLink
import app.reeldrop.domain.model.AppSettings
import app.reeldrop.domain.model.AudioCodecOption
import app.reeldrop.domain.model.MediaAnalysis
import app.reeldrop.domain.model.MediaFormatters
import app.reeldrop.domain.model.MediaKind
import app.reeldrop.domain.model.SocialPlatform
import app.reeldrop.domain.model.StorageLocationType
import app.reeldrop.domain.model.VideoContainer
import app.reeldrop.domain.model.VideoQualityOption
import app.reeldrop.ui.components.AnalysisSkeletonContent
import app.reeldrop.ui.components.GlassCard
import app.reeldrop.ui.components.GradientActionButton
import app.reeldrop.ui.components.RemoteThumbnailBox
import app.reeldrop.ui.theme.LocalReelDropColors
import app.reeldrop.ui.viewmodel.AnalysisUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadOptionsSheet(
    state: AnalysisUiState,
    settings: AppSettings,
    onDismiss: () -> Unit,
    onRetry: (AnalysisUiState.Error) -> Unit,
    onQuickDownload: (DetectedLink) -> Unit,
    onPickCustomFolder: () -> Unit,
    onStartVideoDownload: (MediaAnalysis, VideoQualityOption, VideoContainer, StorageLocationType) -> Unit,
    onStartAudioExtraction: (MediaAnalysis, AudioCodecOption, StorageLocationType, Boolean) -> Unit
) {
    if (state is AnalysisUiState.Hidden) return

    val c = LocalReelDropColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.sheetSurface,
        contentColor = c.textPrimary
    ) {
        when (state) {
            is AnalysisUiState.Hidden -> Unit
            is AnalysisUiState.Loading -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(bottom = 18.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        PlatformBadgePill(
                            platform = state.detected.platform,
                            subLabel = state.detected.contentTypeBadge
                        )
                        Text(
                            text = "Getting video info...",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.textMuted
                        )
                    }
                    AnalysisSkeletonContent()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    ) {
                        GradientActionButton(
                            text = "Quick Save Best MP4 Now",
                            modifier = Modifier.fillMaxWidth(),
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = { onQuickDownload(state.detected) }
                        )
                    }
                }
            }

            is AnalysisUiState.Error -> {
                ErrorAnalysisContent(
                    error = state,
                    onRetry = { onRetry(state) },
                    onDismiss = onDismiss
                )
            }

            is AnalysisUiState.Ready -> {
                ReadyAnalysisContent(
                    analysis = state.analysis,
                    settings = settings,
                    onPickCustomFolder = onPickCustomFolder,
                    onStartVideoDownload = onStartVideoDownload,
                    onStartAudioExtraction = onStartAudioExtraction
                )
            }
        }
    }
}

@Composable
private fun ErrorAnalysisContent(
    error: AnalysisUiState.Error,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = LocalReelDropColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PlatformBadgePill(
            platform = error.detected.platform,
            subLabel = error.detected.contentTypeBadge
        )

        GlassCard(
            strong = true,
            accentBorderColor = c.accentDanger
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = c.accentDanger,
                    modifier = Modifier.size(24.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Couldn't load this video",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary
                    )
                    Text(
                        text = error.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textSecondary
                    )
                }
            }
        }

        GradientActionButton(
            text = "Try Again",
            modifier = Modifier.fillMaxWidth(),
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            },
            onClick = onRetry
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { onDismiss() }
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Close",
                style = MaterialTheme.typography.labelMedium,
                color = c.textMuted
            )
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun ReadyAnalysisContent(
    analysis: MediaAnalysis,
    settings: AppSettings,
    onPickCustomFolder: () -> Unit,
    onStartVideoDownload: (MediaAnalysis, VideoQualityOption, VideoContainer, StorageLocationType) -> Unit,
    onStartAudioExtraction: (MediaAnalysis, AudioCodecOption, StorageLocationType, Boolean) -> Unit
) {
    val c = LocalReelDropColors.current
    var selectedKind by remember(analysis.rawUrl) {
        mutableStateOf(
            if (analysis.platform == SocialPlatform.SOUNDCLOUD) MediaKind.AUDIO else MediaKind.VIDEO
        )
    }
    var selectedContainer by remember(analysis.rawUrl) { mutableStateOf(VideoContainer.MP4) }
    var selectedQuality by remember(analysis.rawUrl) {
        mutableStateOf(
            analysis.videoOptions.firstOrNull { it.height == 1080 }
                ?: analysis.videoOptions.firstOrNull()
        )
    }
    var selectedAudio by remember(analysis.rawUrl) { mutableStateOf(AudioCodecOption.MP3_320) }
    var selectedStorage by remember(analysis.rawUrl, settings.defaultStorageType) {
        mutableStateOf(settings.defaultStorageType)
    }
    var embedArtwork by remember(analysis.rawUrl) { mutableStateOf(settings.embedAudioArtwork) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Media Info Header Card
        GlassCard(
            strong = true,
            accentBorderColor = Color(analysis.platform.accentHex),
            contentPadding = PaddingValues(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(width = 114.dp, height = 80.dp)) {
                    RemoteThumbnailBox(
                        thumbnailUrl = analysis.thumbnailUrl,
                        platform = analysis.platform,
                        modifier = Modifier.matchParentSize(),
                        cornerRadius = 14.dp
                    )
                    if (analysis.durationSeconds > 0L) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xCC090D16))
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = MediaFormatters.formatDuration(analysis.durationSeconds),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    PlatformBadgePill(
                        platform = analysis.platform,
                        subLabel = analysis.contentTypeBadge
                    )
                    Text(
                        text = analysis.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = buildList {
                        add(analysis.uploader)
                        if (analysis.durationSeconds > 0L) {
                            add(MediaFormatters.formatDuration(analysis.durationSeconds))
                        }
                    }.joinToString(" · ")
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Video vs Audio Switch
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(if (c.isDark) Color(0x22FFFFFF) else Color(0x140F172A))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(
                Triple(MediaKind.VIDEO, "Video", Icons.Rounded.Videocam),
                Triple(MediaKind.AUDIO, "Audio Only", Icons.Rounded.Audiotrack)
            ).forEach { (kind, label, icon) ->
                val active = selectedKind == kind
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) c.accentPrimary else Color.Transparent)
                        .clickable { selectedKind = kind }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (active) Color.White else c.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) Color.White else c.textSecondary
                        )
                    }
                }
            }
        }

        AnimatedContent(targetState = selectedKind, label = "kind_switch") { kind ->
            if (kind == MediaKind.VIDEO) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Format",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.textMuted
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VideoContainer.entries.forEach { container ->
                                val active = selectedContainer == container
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (active) c.accentPrimary.copy(alpha = 0.22f) else c.glassSurface)
                                        .border(
                                            width = 1.dp,
                                            color = if (active) c.accentPrimary else c.glassBorder,
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                        .clickable { selectedContainer = container }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = container.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (active) c.accentPrimary else c.textSecondary
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = "Quality",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textMuted
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        analysis.videoOptions.forEach { option ->
                            val active = selectedQuality?.id == option.id
                            val sizeLabel = MediaFormatters.formatBytes(option.estimatedBytes)
                            val sub = buildList {
                                add(selectedContainer.label)
                                if (option.fps != null && option.fps > 30) add("${option.fps}fps")
                                if (sizeLabel.isNotBlank()) add("~$sizeLabel")
                            }.joinToString(" · ")

                            OptionRowCard(
                                title = option.label,
                                subtitle = sub,
                                badge = option.badge,
                                selected = active,
                                onClick = { selectedQuality = option }
                            )
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Audio Quality",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textMuted
                    )
                    analysis.audioOptions.forEach { audioOpt ->
                        val active = selectedAudio == audioOpt
                        OptionRowCard(
                            title = audioOpt.title,
                            subtitle = audioOpt.subtitle,
                            badge = audioOpt.ext.uppercase(),
                            selected = active,
                            onClick = { selectedAudio = audioOpt }
                        )
                    }

                    GlassCard(
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        cornerRadius = 14.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Save cover image",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = c.textPrimary
                                )
                                Text(
                                    text = "Use video thumbnail as audio cover",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = c.textMuted
                                )
                            }
                            Switch(
                                checked = embedArtwork,
                                onCheckedChange = { embedArtwork = it }
                            )
                        }
                    }
                }
            }
        }

        // Save Location Picker
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Save to",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.textMuted
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onPickCustomFolder() }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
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
                        text = "Choose folder",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.accentSecondary
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val locOptions = listOf(
                    StorageLocationType.DOWNLOADS to "Downloads",
                    StorageLocationType.MEDIA_PUBLIC to if (selectedKind == MediaKind.AUDIO) "Music" else "Movies",
                    StorageLocationType.CUSTOM_SAF to (settings.customFolderName ?: "Custom")
                )
                locOptions.forEach { (locType, label) ->
                    val active = selectedStorage == locType
                    val disabledCustom = locType == StorageLocationType.CUSTOM_SAF && settings.customTreeUri.isNullOrBlank()
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) c.accentSecondary.copy(alpha = 0.2f) else c.glassSurface)
                            .border(
                                1.dp,
                                if (active) c.accentSecondary else c.glassBorder,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                if (disabledCustom) onPickCustomFolder()
                                else selectedStorage = locType
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = if (disabledCustom) "+ Pick Folder" else label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) c.accentSecondary else c.textSecondary
                        )
                    }
                }
            }
        }

        val ctaLabel = if (selectedKind == MediaKind.VIDEO) {
            "Download Video (${selectedQuality?.badge ?: "Best"})"
        } else {
            "Download Audio (${selectedAudio.ext.uppercase()})"
        }
        GradientActionButton(
            text = ctaLabel,
            modifier = Modifier.fillMaxWidth(),
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            },
            onClick = {
                if (selectedKind == MediaKind.VIDEO) {
                    val quality = selectedQuality ?: analysis.videoOptions.first()
                    onStartVideoDownload(analysis, quality, selectedContainer, selectedStorage)
                } else {
                    onStartAudioExtraction(analysis, selectedAudio, selectedStorage, embedArtwork)
                }
            }
        )

        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun OptionRowCard(
    title: String,
    subtitle: String,
    badge: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val c = LocalReelDropColors.current
    GlassCard(
        onClick = onClick,
        cornerRadius = 15.dp,
        strong = selected,
        accentBorderColor = if (selected) c.accentPrimary else null,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (selected) c.accentPrimary.copy(alpha = 0.22f)
                            else if (c.isDark) Color(0x1EFFFFFF) else Color(0x120F172A)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) c.accentPrimary else c.textSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (selected) c.accentPrimary else Color.Transparent)
                        .border(
                            width = 1.5.dp,
                            color = if (selected) c.accentPrimary else c.textMuted.copy(alpha = 0.5f),
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PlatformBadgePill(
    platform: SocialPlatform,
    subLabel: String? = null
) {
    val accent = Color(platform.accentHex)
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(accent.copy(alpha = 0.16f))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = if (subLabel.isNullOrBlank()) platform.displayName else "${platform.displayName} · $subLabel",
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            fontWeight = FontWeight.Bold
        )
    }
}
