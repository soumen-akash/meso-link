package app.reeldrop.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.reeldrop.ui.theme.LocalReelDropColors

@Composable
fun AdaptiveAuroraBackground(content: @Composable BoxScope.() -> Unit) {
    val c = LocalReelDropColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(c.bgTop, c.bgBottom)
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        c.auroraPrimary.copy(alpha = if (c.isDark) 0.24f else 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.15f, size.height * 0.08f),
                    radius = size.maxDimension * 0.55f
                ),
                radius = size.maxDimension * 0.55f,
                center = Offset(size.width * 0.15f, size.height * 0.08f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        c.auroraSecondary.copy(alpha = if (c.isDark) 0.18f else 0.12f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.92f, size.height * 0.34f),
                    radius = size.maxDimension * 0.48f
                ),
                radius = size.maxDimension * 0.48f,
                center = Offset(size.width * 0.92f, size.height * 0.34f)
            )
        }
        content()
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    strong: Boolean = false,
    accentBorderColor: Color? = null,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val c = LocalReelDropColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isHovered by interactionSource.collectIsHoveredAsState()

    val scale by animateFloatAsState(
        targetValue = when {
            onClick != null && isPressed -> 0.982f
            onClick != null && isHovered -> 1.01f
            else -> 1f
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "glass_scale"
    )

    val shape = RoundedCornerShape(cornerRadius)
    val baseFill = if (strong) c.glassSurfaceStrong else c.glassSurface
    val fill by animateColorAsState(
        targetValue = if (onClick != null && isHovered) baseFill.copy(alpha = (baseFill.alpha + 0.06f).coerceAtMost(0.95f)) else baseFill,
        label = "glass_fill"
    )
    val borderBrush = if (accentBorderColor != null) {
        Brush.linearGradient(
            listOf(
                accentBorderColor.copy(alpha = 0.72f),
                c.accentSecondary.copy(alpha = 0.45f),
                c.glassBorder
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                c.glassBorder,
                c.glassHighlight.copy(alpha = if (c.isDark) 0.14f else 0.35f)
            )
        )
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (!c.isDark) {
                    Modifier.shadow(
                        elevation = if (strong) 10.dp else 5.dp,
                        shape = shape,
                        ambientColor = Color(0x220F172A),
                        spotColor = Color(0x180F172A)
                    )
                } else Modifier
            )
            .clip(shape)
            .background(fill)
            .border(width = 1.dp, brush = borderBrush, shape = shape)
            .then(
                if (onClick != null) {
                    Modifier
                        .hoverable(interactionSource)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = onClick
                        )
                } else Modifier
            )
            .padding(contentPadding),
        content = content
    )
}

@Composable
fun GradientActionButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accentStart: Color? = null,
    accentEnd: Color? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val c = LocalReelDropColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "btn_scale"
    )
    val start = accentStart ?: c.accentPrimary
    val end = accentEnd ?: c.accentSecondary
    val shape = RoundedCornerShape(16.dp)

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.45f
            }
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(start, end)
                )
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 18.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (leadingIcon != null) {
                leadingIcon()
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun ShimmerBox(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp
) {
    val c = LocalReelDropColors.current
    val transition = rememberInfiniteTransition(label = "shimmer")
    val shift by transition.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_shift"
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(
                Brush.linearGradient(
                    colors = listOf(c.shimmerBase, c.shimmerHighlight, c.shimmerBase),
                    start = Offset(shift * 600f, 0f),
                    end = Offset((shift + 0.65f) * 600f, 240f)
                )
            )
    )
}

@Composable
fun AnalysisSkeletonContent() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ShimmerBox(modifier = Modifier.size(width = 112.dp, height = 78.dp), cornerRadius = 16.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.45f).height(16.dp), cornerRadius = 8.dp)
                ShimmerBox(modifier = Modifier.fillMaxWidth().height(18.dp), cornerRadius = 8.dp)
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.72f).height(14.dp), cornerRadius = 8.dp)
            }
        }
        ShimmerBox(modifier = Modifier.fillMaxWidth().height(46.dp), cornerRadius = 16.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ShimmerBox(modifier = Modifier.weight(1f).height(38.dp), cornerRadius = 12.dp)
            ShimmerBox(modifier = Modifier.weight(1f).height(38.dp), cornerRadius = 12.dp)
            ShimmerBox(modifier = Modifier.weight(1f).height(38.dp), cornerRadius = 12.dp)
        }
        repeat(3) {
            ShimmerBox(modifier = Modifier.fillMaxWidth().height(58.dp), cornerRadius = 16.dp)
        }
        ShimmerBox(modifier = Modifier.fillMaxWidth().height(52.dp), cornerRadius = 16.dp)
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
fun GlowingProgressBar(
    progressPercent: Float,
    indeterminate: Boolean,
    modifier: Modifier = Modifier,
    accentStart: Color? = null,
    accentEnd: Color? = null
) {
    val c = LocalReelDropColors.current
    val start = accentStart ?: c.accentPrimary
    val end = accentEnd ?: c.accentSecondary
    val transition = rememberInfiniteTransition(label = "progress_glow")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse"
    )
    val animatedFraction by animateFloatAsState(
        targetValue = (progressPercent / 100f).coerceIn(0f, 1f),
        animationSpec = tween(280),
        label = "progress_fraction"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(9.dp)
            .clip(CircleShape)
            .background(if (c.isDark) Color(0x28FFFFFF) else Color(0x1F0F172A))
    ) {
        if (indeterminate) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val barW = size.width * 0.36f
                val startX = (size.width + barW) * pulse - barW
                drawRoundRect(
                    brush = Brush.horizontalGradient(listOf(start, end)),
                    topLeft = Offset(startX, 0f),
                    size = Size(barW, size.height),
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedFraction.coerceAtLeast(0.02f))
                    .height(9.dp)
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(start, end)))
            )
        }
    }
}

@Composable
fun ReelDropBrandLogo(modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val c = LocalReelDropColors.current
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF1E1B4B), Color(0xFF4F46E5), Color(0xFF0891B2))
                )
            )
            .border(1.dp, c.glassBorder, RoundedCornerShape(size * 0.28f)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size * 0.62f)) {
            val w = this.size.width
            val h = this.size.height
            val strokeW = w * 0.13f

            val arrow = Path().apply {
                moveTo(w * 0.5f, h * 0.12f)
                lineTo(w * 0.5f, h * 0.64f)
                moveTo(w * 0.25f, h * 0.43f)
                lineTo(w * 0.5f, h * 0.68f)
                lineTo(w * 0.75f, h * 0.43f)
            }
            drawPath(
                path = arrow,
                color = Color.White,
                style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawLine(
                brush = Brush.horizontalGradient(listOf(Color(0xFF22D3EE), Color(0xFFC4B5FD))),
                start = Offset(w * 0.22f, h * 0.88f),
                end = Offset(w * 0.78f, h * 0.88f),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
        }
    }
}

fun Modifier.pressableScale(): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "press_scale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
