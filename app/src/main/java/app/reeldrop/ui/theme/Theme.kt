package app.reeldrop.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.reeldrop.domain.model.ThemePreference

@Immutable
data class ReelDropColors(
    val isDark: Boolean,
    val bgTop: Color,
    val bgBottom: Color,
    val auroraPrimary: Color,
    val auroraSecondary: Color,
    val glassSurface: Color,
    val glassSurfaceStrong: Color,
    val glassBorder: Color,
    val glassHighlight: Color,
    val sheetSurface: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val accentSuccess: Color,
    val accentWarning: Color,
    val accentDanger: Color,
    val shimmerBase: Color,
    val shimmerHighlight: Color,
    val navBarSurface: Color
)

private val DarkPalette = ReelDropColors(
    isDark = true,
    bgTop = Color(0xFF0A0E1B),
    bgBottom = Color(0xFF10192D),
    auroraPrimary = Color(0xFF6D5BFF),
    auroraSecondary = Color(0xFF06B6D4),
    glassSurface = Color(0x1EFFFFFF),
    glassSurfaceStrong = Color(0x28FFFFFF),
    glassBorder = Color(0x36FFFFFF),
    glassHighlight = Color(0x52FFFFFF),
    sheetSurface = Color(0xFF141D33),
    textPrimary = Color(0xFFF8FAFC),
    textSecondary = Color(0xFFD6E0EF),
    textMuted = Color(0xFFA0AEC6),
    accentPrimary = Color(0xFF7C6CFF),
    accentSecondary = Color(0xFF22D3EE),
    accentSuccess = Color(0xFF34D399),
    accentWarning = Color(0xFFFBBF24),
    accentDanger = Color(0xFFFB7185),
    shimmerBase = Color(0xFF1F2A46),
    shimmerHighlight = Color(0xFF30416B),
    navBarSurface = Color(0xDC131C31)
)

private val LightPalette = ReelDropColors(
    isDark = false,
    bgTop = Color(0xFFF4F7FC),
    bgBottom = Color(0xFFE7EEF9),
    auroraPrimary = Color(0xFF635BFF),
    auroraSecondary = Color(0xFF0891B2),
    glassSurface = Color(0xC8FFFFFF),
    glassSurfaceStrong = Color(0xF0FFFFFF),
    glassBorder = Color(0xFFFFFFFF),
    glassHighlight = Color(0x70CBD5E1),
    sheetSurface = Color(0xFFF9FBFF),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF334155),
    textMuted = Color(0xFF5B6B82),
    accentPrimary = Color(0xFF5B4EFF),
    accentSecondary = Color(0xFF0891B2),
    accentSuccess = Color(0xFF059669),
    accentWarning = Color(0xFFD97706),
    accentDanger = Color(0xFFE11D48),
    shimmerBase = Color(0xFFE2E8F0),
    shimmerHighlight = Color(0xFFF8FAFC),
    navBarSurface = Color(0xECFFFFFF)
)

val LocalReelDropColors = staticCompositionLocalOf { DarkPalette }

private val CleanTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 27.sp,
        lineHeight = 33.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp
    )
)

@Composable
fun ReelDropTheme(
    preference: ThemePreference,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (preference) {
        ThemePreference.SYSTEM -> systemDark
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
    }

    val palette = if (useDark) DarkPalette else LightPalette
    val materialScheme = if (useDark) {
        darkColorScheme(
            primary = palette.accentPrimary,
            secondary = palette.accentSecondary,
            background = palette.bgTop,
            surface = palette.sheetSurface,
            onPrimary = Color.White,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary,
            error = palette.accentDanger
        )
    } else {
        lightColorScheme(
            primary = palette.accentPrimary,
            secondary = palette.accentSecondary,
            background = palette.bgTop,
            surface = palette.sheetSurface,
            onPrimary = Color.White,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary,
            error = palette.accentDanger
        )
    }

    CompositionLocalProvider(LocalReelDropColors provides palette) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = CleanTypography,
            content = content
        )
    }
}
