package app.reeldrop.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.reeldrop.data.MediaBitmapLoader
import app.reeldrop.domain.model.SocialPlatform

@Composable
fun RemoteThumbnailBox(
    thumbnailUrl: String?,
    platform: SocialPlatform,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    isAudio: Boolean = false
) {
    var bitmap by remember(thumbnailUrl) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(thumbnailUrl) {
        bitmap = MediaBitmapLoader.loadRemoteThumbnail(thumbnailUrl)
    }

    ThumbnailSurface(
        bitmap = bitmap,
        platform = platform,
        modifier = modifier,
        cornerRadius = cornerRadius,
        isAudio = isAudio
    )
}

@Composable
fun LocalMediaThumbnailBox(
    filePath: String?,
    contentUri: String?,
    fallbackRemoteUrl: String?,
    platform: SocialPlatform,
    isAudio: Boolean,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp
) {
    val context = LocalContext.current
    var bitmap by remember(filePath, contentUri, fallbackRemoteUrl) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(filePath, contentUri, fallbackRemoteUrl) {
        bitmap = MediaBitmapLoader.loadLocalMediaPreview(
            context = context,
            filePath = filePath,
            contentUri = contentUri,
            isAudio = isAudio,
            fallbackRemoteUrl = fallbackRemoteUrl
        )
    }

    ThumbnailSurface(
        bitmap = bitmap,
        platform = platform,
        modifier = modifier,
        cornerRadius = cornerRadius,
        isAudio = isAudio
    )
}

@Composable
private fun ThumbnailSurface(
    bitmap: Bitmap?,
    platform: SocialPlatform,
    modifier: Modifier,
    cornerRadius: Dp,
    isAudio: Boolean
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(platform.accentHex).copy(alpha = 0.85f),
                        Color(platform.secondaryHex).copy(alpha = 0.68f)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = if (isAudio) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.92f),
                modifier = Modifier.size(28.dp)
            )
        }
    }
}
