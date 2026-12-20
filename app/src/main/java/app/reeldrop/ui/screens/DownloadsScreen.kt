package app.reeldrop.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.reeldrop.domain.model.DownloadStatus
import app.reeldrop.domain.model.DownloadTask
import app.reeldrop.domain.model.MediaFormatters
import app.reeldrop.domain.model.MediaKind
import app.reeldrop.ui.components.GlassCard
import app.reeldrop.ui.components.GlowingProgressBar
import app.reeldrop.ui.components.RemoteThumbnailBox
import app.reeldrop.ui.theme.LocalReelDropColors

@Composable
fun DownloadsScreen(
    tasks: List<DownloadTask>,
    onCancelTask: (String) -> Unit,
    onRetryTask: (String) -> Unit,
    onRemoveTask: (String) -> Unit,
    onClearFinished: () -> Unit,
    onOpenLibrary: (MediaKind) -> Unit
) {
    val c = LocalReelDropColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Downloads",
                    style = MaterialTheme.typography.headlineSmall,
                    color = c.textPrimary
                )
                Text(
                    text = if (tasks.isEmpty()) "No downloads yet" else "${tasks.size} items",
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.textMuted
                )
            }
            if (tasks.any {
                    it.status == DownloadStatus.COMPLETED ||
                        it.status == DownloadStatus.FAILED ||
                        it.status == DownloadStatus.CANCELLED
                }) {
                GlassCard(
                    onClick = onClearFinished,
                    cornerRadius = 12.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = null,
                            tint = c.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.textSecondary
                        )
                    }
                }
            }
        }

        if (tasks.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                GlassCard(
                    strong = true,
                    contentPadding = PaddingValues(28.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DownloadDone,
                            contentDescription = null,
                            tint = c.accentPrimary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "No downloads yet",
                            style = MaterialTheme.typography.titleLarge,
                            color = c.textPrimary
                        )
                        Text(
                            text = "Your active and finished downloads will show progress and time left here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textMuted
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                items(tasks, key = { it.id }) { task ->
                    DownloadTaskCard(
                        task = task,
                        onCancel = { onCancelTask(task.id) },
                        onRetry = { onRetryTask(task.id) },
                        onRemove = { onRemoveTask(task.id) },
                        onViewInLibrary = { onOpenLibrary(task.mediaKind) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadTaskCard(
    task: DownloadTask,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onViewInLibrary: () -> Unit
) {
    val c = LocalReelDropColors.current
    val isActive = task.status == DownloadStatus.QUEUED ||
        task.status == DownloadStatus.PREPARING ||
        task.status == DownloadStatus.DOWNLOADING ||
        task.status == DownloadStatus.PROCESSING

    val borderAccent = when (task.status) {
        DownloadStatus.COMPLETED -> c.accentSuccess
        DownloadStatus.FAILED -> c.accentDanger
        DownloadStatus.DOWNLOADING, DownloadStatus.PROCESSING -> Color(task.platform.accentHex)
        else -> null
    }

    GlassCard(
        strong = isActive,
        accentBorderColor = borderAccent,
        onClick = if (task.status == DownloadStatus.COMPLETED) onViewInLibrary else null,
        contentPadding = PaddingValues(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RemoteThumbnailBox(
                    thumbnailUrl = task.thumbnailUrl,
                    platform = task.platform,
                    isAudio = task.mediaKind == MediaKind.AUDIO,
                    modifier = Modifier.size(width = 76.dp, height = 56.dp),
                    cornerRadius = 12.dp
                )

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PlatformBadgePill(
                            platform = task.platform,
                            subLabel = if (task.mediaKind == MediaKind.AUDIO) "Audio" else "Video"
                        )
                        Text(
                            text = task.formatLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted
                        )
                    }
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isActive) {
                    IconButton(onClick = onCancel) {
                        Icon(
                            imageVector = Icons.Rounded.Cancel,
                            contentDescription = "Cancel",
                            tint = c.accentDanger
                        )
                    }
                } else if (task.status == DownloadStatus.COMPLETED) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Done",
                        tint = c.accentSuccess,
                        modifier = Modifier.size(24.dp)
                    )
                } else {
                    IconButton(onClick = onRetry) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Try again",
                            tint = c.accentPrimary
                        )
                    }
                }
            }

            if (isActive) {
                GlowingProgressBar(
                    progressPercent = task.progress,
                    indeterminate = task.status == DownloadStatus.QUEUED ||
                        task.status == DownloadStatus.PREPARING ||
                        task.status == DownloadStatus.PROCESSING,
                    accentStart = Color(task.platform.accentHex),
                    accentEnd = c.accentSecondary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val leftInfo = buildList {
                        add(task.stageText)
                        if (task.speedText.isNotBlank()) add(task.speedText)
                        if (task.downloadedSizeText.isNotBlank()) add(task.downloadedSizeText)
                    }.joinToString(" · ")

                    Text(
                        text = leftInfo,
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (task.progress > 0f) {
                            Text(
                                text = "${task.progress.toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = c.accentSecondary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = c.textMuted,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = MediaFormatters.formatEta(task.etaSeconds),
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted
                            )
                        }
                    }
                }
            } else if (task.status == DownloadStatus.COMPLETED) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${task.stageText} · ${task.downloadedSizeText}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.accentSuccess
                    )
                    Text(
                        text = "Open →",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.accentSecondary
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = c.accentDanger,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = task.errorMessage ?: task.stageText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "Remove",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textMuted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onRemove() }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}
