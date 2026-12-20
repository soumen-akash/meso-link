package app.reeldrop.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.reeldrop.domain.model.MediaFormatters
import app.reeldrop.domain.model.MediaKind
import app.reeldrop.domain.model.MediaLibraryItem
import app.reeldrop.ui.components.GlassCard
import app.reeldrop.ui.components.LocalMediaThumbnailBox
import app.reeldrop.ui.theme.LocalReelDropColors

@Composable
fun LibraryScreen(
    items: List<MediaLibraryItem>,
    selectedKind: MediaKind,
    onSelectKind: (MediaKind) -> Unit,
    resolveUri: (MediaLibraryItem) -> Uri?,
    onShareItem: (MediaLibraryItem) -> Unit,
    onOpenExternal: (MediaLibraryItem) -> Unit,
    onDeleteItem: (MediaLibraryItem) -> Unit
) {
    val c = LocalReelDropColors.current
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var playingItem by remember { mutableStateOf<Pair<MediaLibraryItem, Uri>?>(null) }
    var deleteCandidate by remember { mutableStateOf<MediaLibraryItem?>(null) }

    val videoCount = remember(items) { items.count { it.mediaKind == MediaKind.VIDEO } }
    val audioCount = remember(items) { items.count { it.mediaKind == MediaKind.AUDIO } }

    val filtered = remember(items, selectedKind, searchQuery) {
        val q = searchQuery.trim()
        items.filter { item ->
            item.mediaKind == selectedKind && (
                q.isEmpty() ||
                    item.title.contains(q, ignoreCase = true) ||
                    item.uploader.contains(q, ignoreCase = true) ||
                    item.platform.displayName.contains(q, ignoreCase = true)
                )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Library",
            style = MaterialTheme.typography.headlineSmall,
            color = c.textPrimary
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(if (c.isDark) Color(0x22FFFFFF) else Color(0x140F172A))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(
                Triple(MediaKind.VIDEO, "Videos ($videoCount)", Icons.Rounded.Videocam),
                Triple(MediaKind.AUDIO, "Audio ($audioCount)", Icons.Rounded.Audiotrack)
            ).forEach { (kind, label, icon) ->
                val active = selectedKind == kind
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) c.accentPrimary else Color.Transparent)
                        .clickable { onSelectKind(kind) }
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
                            color = if (active) Color.White else c.textSecondary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(c.glassSurface)
                .border(1.dp, c.glassBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = c.textMuted,
                modifier = Modifier.size(18.dp)
            )
            Box(modifier = Modifier.weight(1f)) {
                if (searchQuery.isEmpty()) {
                    Text(
                        text = if (selectedKind == MediaKind.VIDEO) "Search videos..." else "Search audio...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textMuted
                    )
                }
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.textPrimary),
                    cursorBrush = SolidColor(c.accentPrimary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (searchQuery.isNotEmpty()) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear",
                    tint = c.textMuted,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { searchQuery = "" }
                )
            }
        }

        if (filtered.isEmpty()) {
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
                            imageVector = if (selectedKind == MediaKind.VIDEO) Icons.Rounded.Videocam else Icons.Rounded.Audiotrack,
                            contentDescription = null,
                            tint = if (selectedKind == MediaKind.VIDEO) c.accentPrimary else c.accentSecondary,
                            modifier = Modifier.size(38.dp)
                        )
                        Text(
                            text = if (selectedKind == MediaKind.VIDEO) "No saved videos yet" else "No saved audio yet",
                            style = MaterialTheme.typography.titleLarge,
                            color = c.textPrimary
                        )
                        Text(
                            text = if (selectedKind == MediaKind.VIDEO) {
                                "Your downloaded videos will show up here."
                            } else {
                                "Audio saved from video links will show up here."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textMuted
                        )
                    }
                }
            }
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val columns = if (maxWidth >= 620.dp) 2 else 1
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 22.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        LibraryMediaCard(
                            item = item,
                            onPlay = {
                                val uri = resolveUri(item)
                                if (uri != null) {
                                    playingItem = item to uri
                                } else {
                                    Toast.makeText(context, "File was moved or deleted", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onShare = { onShareItem(item) },
                            onOpenExternal = { onOpenExternal(item) },
                            onDelete = { deleteCandidate = item }
                        )
                    }
                }
            }
        }
    }

    playingItem?.let { (item, uri) ->
        if (item.mediaKind == MediaKind.VIDEO) {
            VideoPlayerDialog(
                item = item,
                uri = uri,
                onDismiss = { playingItem = null },
                onShare = { onShareItem(item) },
                onOpenExternal = { onOpenExternal(item) }
            )
        } else {
            AudioPlayerSheet(
                item = item,
                uri = uri,
                onDismiss = { playingItem = null },
                onShare = { onShareItem(item) }
            )
        }
    }

    deleteCandidate?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Delete file?") },
            text = { Text("Remove \"${target.title}\" from your phone?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteItem(target)
                        deleteCandidate = null
                    }
                ) {
                    Text("Delete", color = c.accentDanger)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun LibraryMediaCard(
    item: MediaLibraryItem,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onOpenExternal: () -> Unit,
    onDelete: () -> Unit
) {
    val c = LocalReelDropColors.current
    GlassCard(
        onClick = onPlay,
        strong = true,
        contentPadding = PaddingValues(13.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(width = 96.dp, height = 68.dp)) {
                    LocalMediaThumbnailBox(
                        filePath = item.filePath,
                        contentUri = item.contentUri,
                        fallbackRemoteUrl = item.thumbnailUrl,
                        platform = item.platform,
                        isAudio = item.mediaKind == MediaKind.AUDIO,
                        modifier = Modifier.matchParentSize(),
                        cornerRadius = 14.dp
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(30.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x99090D16)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Play",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (item.durationSeconds > 0L) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xCC090D16))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = MediaFormatters.formatDuration(item.durationSeconds),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PlatformBadgePill(platform = item.platform)
                        Text(
                            text = item.formatLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${MediaFormatters.formatBytes(item.fileSizeBytes)} · ${item.savedLocationLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = null,
                        tint = c.textMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = item.containerExt,
                        style = MaterialTheme.typography.labelSmall,
                        color = c.accentSecondary
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = onShare, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Share",
                            tint = c.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onOpenExternal, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "Open externally",
                            tint = c.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete",
                            tint = c.accentDanger,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
