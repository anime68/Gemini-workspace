package com.donghua.cutstudio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object StudioColors {
    val Bg = Color(0xFF0B0D12)
    val Surface = Color(0xFF141821)
    val SurfaceRaised = Color(0xFF1D2230)
    val Border = Color(0xFF2B3245)
    val Primary = Color(0xFFFF3B5C)
    val Gold = Color(0xFFF5B041)
    val Cyan = Color(0xFF00D2FF)
    val Emerald = Color(0xFF10B981)
    val Purple = Color(0xFFA855F7)
    val TextPrimary = Color(0xFFF4F6FB)
    val TextSecondary = Color(0xFF9CA6BE)
}

private val StudioDarkScheme = darkColorScheme(
    primary = StudioColors.Primary,
    secondary = StudioColors.Cyan,
    tertiary = StudioColors.Gold,
    background = StudioColors.Bg,
    surface = StudioColors.Surface,
    surfaceVariant = StudioColors.SurfaceRaised,
    onPrimary = Color.White,
    onSecondary = Color(0xFF04131A),
    onBackground = StudioColors.TextPrimary,
    onSurface = StudioColors.TextPrimary,
    onSurfaceVariant = StudioColors.TextSecondary,
    outline = StudioColors.Border
)

@Composable
fun DonghuaCutStudioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StudioDarkScheme,
        content = content
    )
}
