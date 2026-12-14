package com.sightline.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

object SightlineColors {
    val Obsidian = Color(0xFF090908)
    val SurfaceLow = Color(0xFF121210)
    val SurfaceMid = Color(0xFF1A1917)
    val SurfaceHigh = Color(0xFF252420)
    val Hairline = Color(0xFF2B2925)
    val ImageOutline = Color(0x1AFFFFFF) // pure white 10% alpha per surface outline spec
    val Ivory = Color(0xFFF4F1EA)
    val WarmStone = Color(0xFF9C968B)
    val MutedAsh = Color(0xFF5D5952)
    val FilmAmber = Color(0xFFE8A838)
    val LeicaRed = Color(0xFFD93829)
    val LockGreen = Color(0xFF34D399)
}

object SightlineTypography {
    fun displaySerif(size: TextUnit = 30.sp): TextStyle = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = size,
        letterSpacing = (-0.6).sp,
        color = SightlineColors.Ivory
    )

    fun sectionSerif(size: TextUnit = 20.sp): TextStyle = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Medium,
        fontSize = size,
        letterSpacing = (-0.3).sp,
        color = SightlineColors.Ivory
    )

    fun monoMeta(
        size: TextUnit = 11.5.sp,
        color: Color = SightlineColors.WarmStone,
        weight: FontWeight = FontWeight.Medium
    ): TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = weight,
        fontSize = size,
        letterSpacing = 0.4.sp,
        fontFeatureSettings = "tnum",
        color = color
    )

    fun labelCaps(
        size: TextUnit = 10.5.sp,
        color: Color = SightlineColors.WarmStone
    ): TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = size,
        letterSpacing = 1.1.sp,
        color = color
    )
}

private val LeicaEditorialScheme = darkColorScheme(
    primary = SightlineColors.FilmAmber,
    onPrimary = SightlineColors.Obsidian,
    secondary = SightlineColors.Ivory,
    onSecondary = SightlineColors.Obsidian,
    tertiary = SightlineColors.LeicaRed,
    background = SightlineColors.Obsidian,
    surface = SightlineColors.SurfaceLow,
    surfaceVariant = SightlineColors.SurfaceMid,
    onBackground = SightlineColors.Ivory,
    onSurface = SightlineColors.Ivory,
    onSurfaceVariant = SightlineColors.WarmStone,
    outline = SightlineColors.Hairline
)

@Composable
fun SightlineTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LeicaEditorialScheme,
        content = content
    )
}
