package app.reeldrop.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.reeldrop.data.DetectedLink
import app.reeldrop.data.PlatformDetector
import app.reeldrop.domain.model.DownloadStatus
import app.reeldrop.domain.model.DownloadTask
import app.reeldrop.domain.model.EngineState
import app.reeldrop.domain.model.MediaFormatters
import app.reeldrop.domain.model.MediaKind
import app.reeldrop.domain.model.MediaLibraryItem
import app.reeldrop.domain.model.SocialPlatform
import app.reeldrop.ui.components.GlassCard
import app.reeldrop.ui.components.GlowingProgressBar
import app.reeldrop.ui.components.GradientActionButton
import app.reeldrop.ui.theme.LocalReelDropColors
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    linkInput: String,
    detectedLink: DetectedLink?,
    clipboardBanner: DetectedLink?,
    isSheetOpen: Boolean,
    engineState: EngineState,
    activeTasks: List<DownloadTask>,
    libraryItems: List<MediaLibraryItem>,
    onLinkChanged: (String) -> Unit,
    onPasteAndAnalyze: (String) -> Unit,
    onAnalyzeCurrent: () -> Unit,
    onDismissClipboardBanner: () -> Unit,
    onOpenDownloadsTab: () -> Unit,
    onOpenLibraryTab: (MediaKind) -> Unit
) {
    val c = LocalReelDropColors.current
    val clipboardManager = LocalClipboardManager.current
    var previousInputLen by remember { mutableStateOf(linkInput.length) }

    LaunchedEffect(linkInput) {
        val delta = linkInput.length - previousInputLen
        previousInputLen = linkInput.length
        if (delta > 12 && !isSheetOpen) {
            val detected = PlatformDetector.detect(linkInput)
            if (detected != null) {
                delay(320)
                if (!isSheetOpen) {
                    onAnalyzeCurrent()
                }
            }
        }
    }

    val videoCount = remember(libraryItems) { libraryItems.count { it.mediaKind == MediaKind.VIDEO } }
    val audioCount = remember(libraryItems) { libraryItems.count { it.mediaKind == MediaKind.AUDIO } }
    val runningTask = activeTasks.firstOrNull {
        it.status == DownloadStatus.DOWNLOADING ||
            it.status == DownloadStatus.PREPARING ||
            it.status == DownloadStatus.PROCESSING
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (engineState == EngineState.INITIALIZING) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(c.accentWarning)
                    )
                    Text(
                        text = "Getting ready...",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textMuted
                    )
                }
            }

            Text(
                text = "Save videos and audio\nin seconds.",
                style = MaterialTheme.typography.displaySmall,
                color = c.textPrimary
            )
            Text(
                text = "Paste any social video link below to save it to your phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = c.textSecondary
            )
        }

        AnimatedVisibility(
            visible = clipboardBanner != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            clipboardBanner?.let { clipLink ->
                GlassCard(
                    onClick = { onPasteAndAnalyze(clipLink.normalizedUrl) },
                    strong = true,
                    accentBorderColor = Color(clipLink.platform.accentHex),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = Color(clipLink.platform.accentHex),
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = "${clipLink.platform.displayName} link copied",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.textPrimary
                                )
                                Text(
                                    text = "Tap to open download options",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = c.textMuted
                                )
                            }
                        }
                        IconButton(
                            onClick = onDismissClipboardBanner,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss",
                                tint = c.textMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // Global Link Paste Card
        GlassCard(
            strong = true,
            accentBorderColor = detectedLink?.let { Color(it.platform.accentHex) } ?: c.accentPrimary.copy(alpha = 0.45f),
            cornerRadius = 26.dp,
            contentPadding = PaddingValues(18.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Paste Video Link",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textMuted
                    )
                    AnimatedVisibility(visible = detectedLink != null) {
                        detectedLink?.let {
                            PlatformBadgePill(
                                platform = it.platform,
                                subLabel = it.contentTypeBadge
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (c.isDark) Color(0x1EFFFFFF) else Color(0x100F172A))
                        .border(
                            1.dp,
                            if (detectedLink != null) Color(detectedLink.platform.accentHex).copy(alpha = 0.55f)
                            else c.glassBorder,
                            RoundedCornerShape(16.dp)
                        )
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null,
                        tint = detectedLink?.let { Color(it.platform.accentHex) } ?: c.textMuted,
                        modifier = Modifier.size(20.dp)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (linkInput.isEmpty()) {
                            Text(
                                text = "Paste link here...",
                                style = MaterialTheme.typography.bodyLarge,
                                color = c.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = linkInput,
                            onValueChange = onLinkChanged,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.textPrimary),
                            cursorBrush = SolidColor(c.accentPrimary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { onAnalyzeCurrent() }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (linkInput.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear",
                            tint = c.textMuted,
                            modifier = Modifier
                                .size(20.dp)
                                .clickable { onLinkChanged("") }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassCard(
                        onClick = {
                            val clip = clipboardManager.getText()?.text.orEmpty()
                            onPasteAndAnalyze(clip)
                        },
                        cornerRadius = 16.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = null,
                                tint = c.accentSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Paste",
                                style = MaterialTheme.typography.titleMedium,
                                color = c.textPrimary
                            )
                        }
                    }

                    GradientActionButton(
                        text = if (detectedLink != null) "Get ${detectedLink.platform.displayName}" else "Continue",
                        modifier = Modifier.weight(1f),
                        accentStart = detectedLink?.let { Color(it.platform.accentHex) } ?: c.accentPrimary,
                        accentEnd = detectedLink?.let { Color(it.platform.secondaryHex) } ?: c.accentSecondary,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = onAnalyzeCurrent
                    )
                }
            }
        }

        // Active Download Live Card
        AnimatedVisibility(visible = runningTask != null) {
            runningTask?.let { task ->
                GlassCard(
                    onClick = onOpenDownloadsTab,
                    strong = true,
                    accentBorderColor = c.accentSecondary,
                    contentPadding = PaddingValues(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = task.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = c.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${task.stageText} · ${task.formatLabel}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = c.textMuted
                                )
                            }
                            Text(
                                text = "${task.progress.toInt()}%",
                                style = MaterialTheme.typography.titleMedium,
                                color = c.accentSecondary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        GlowingProgressBar(
                            progressPercent = task.progress,
                            indeterminate = task.status == DownloadStatus.PREPARING || task.status == DownloadStatus.PROCESSING
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = task.speedText.ifBlank { "Downloading" },
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted
                            )
                            Text(
                                text = MediaFormatters.formatEta(task.etaSeconds),
                                style = MaterialTheme.typography.labelSmall,
                                color = c.accentSecondary
                            )
                        }
                    }
                }
            }
        }

        // Separate Video & Audio Library Quick Cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlassCard(
                modifier = Modifier.weight(1f),
                onClick = { onOpenLibraryTab(MediaKind.VIDEO) },
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.accentPrimary.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VideoLibrary,
                            contentDescription = null,
                            tint = c.accentPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = "$videoCount Videos",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary
                    )
                    Text(
                        text = "Watch saved videos",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textMuted
                    )
                }
            }

            GlassCard(
                modifier = Modifier.weight(1f),
                onClick = { onOpenLibraryTab(MediaKind.AUDIO) },
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.accentSecondary.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Audiotrack,
                            contentDescription = null,
                            tint = c.accentSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = "$audioCount Audio",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary
                    )
                    Text(
                        text = "Listen to saved audio",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textMuted
                    )
                }
            }
        }

        // Non-clickable Supported Platforms Display
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Supported Platforms",
                style = MaterialTheme.typography.labelMedium,
                color = c.textMuted
            )

            val supported = listOf(
                SocialPlatform.YOUTUBE,
                SocialPlatform.INSTAGRAM,
                SocialPlatform.FACEBOOK,
                SocialPlatform.TIKTOK,
                SocialPlatform.THREADS,
                SocialPlatform.X_TWITTER,
                SocialPlatform.SNAPCHAT,
                SocialPlatform.REDDIT,
                SocialPlatform.VIMEO
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                supported.forEach { platform ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.glassSurface)
                            .border(1.dp, c.glassBorder, RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Color(platform.accentHex))
                        )
                        Text(
                            text = platform.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            color = c.textPrimary
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
    }
}
