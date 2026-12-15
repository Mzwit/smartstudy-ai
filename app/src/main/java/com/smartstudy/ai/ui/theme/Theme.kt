package com.smartstudy.ai.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colours from the approved screens (dark is the primary look). */
object Palette {
    val Navy = Color(0xFF0B1220)
    val Surface = Color(0xFF121A2B)
    val SurfaceHigh = Color(0xFF1A2438)
    val NavBar = Color(0xFF0F1728)
    val Border = Color(0xFF24304A)
    val Divider = Color(0xFF1E2A42)
    val Text = Color(0xFFE6EBF5)
    val TextSoft = Color(0xFFC7D2E8)
    val TextMuted = Color(0xFF9AA6BF)
    val Blue = Color(0xFF3B82F6)
    val BlueSoft = Color(0xFF93C5FD)
    val BlueTint = Color(0xFF1E3A6E)
    val BlueDeep = Color(0xFF13233F)
    val Green = Color(0xFF34D399)
    val GreenSoft = Color(0xFF6EE7B7)
    val GreenTint = Color(0xFF0E2A21)
    val Amber = Color(0xFFF59E0B)
    val AmberSoft = Color(0xFFFCD34D)
    val AmberTint = Color(0xFF2A1E0C)
    val Red = Color(0xFFF87171)
    val RedSoft = Color(0xFFFCA5B5)
    val RedTint = Color(0xFF2A111A)
    val HeroStart = Color(0xFF1D3A7A)
    val HeroEnd = Color(0xFF2A2460)

    /** Module badge tint / ink pairs, picked by ModuleEntity.colorIndex. */
    val moduleColors = listOf(
        BlueTint to Color(0xFFBFD3FF),
        GreenTint to GreenSoft,
        AmberTint to AmberSoft,
        Color(0xFF2A1530) to Color(0xFFF0ABFC),
        Color(0xFF0F2A33) to Color(0xFF67E8F9),
        Color(0xFF1F2340) to Color(0xFFC4B5FD),
    )
}

/** Semantic colours that Material's scheme has no slot for. */
@Immutable
data class StudyColors(
    val border: Color,
    val muted: Color,
    val soft: Color,
    val success: Color,
    val successTint: Color,
    val warning: Color,
    val warningTint: Color,
    val danger: Color,
    val dangerTint: Color,
    val accentTint: Color,
    val accentSoft: Color,
    val navBar: Color,
)

private val DarkStudyColors = StudyColors(
    border = Palette.Border, muted = Palette.TextMuted, soft = Palette.TextSoft,
    success = Palette.GreenSoft, successTint = Palette.GreenTint,
    warning = Palette.AmberSoft, warningTint = Palette.AmberTint,
    danger = Palette.RedSoft, dangerTint = Palette.RedTint,
    accentTint = Palette.BlueTint, accentSoft = Palette.BlueSoft, navBar = Palette.NavBar,
)

private val LightStudyColors = StudyColors(
    border = Color(0xFFD5DCE8), muted = Color(0xFF5B6680), soft = Color(0xFF3B4458),
    success = Color(0xFF047857), successTint = Color(0xFFD1FAE5),
    warning = Color(0xFF92400E), warningTint = Color(0xFFFEF3C7),
    danger = Color(0xFFB91C1C), dangerTint = Color(0xFFFEE2E2),
    accentTint = Color(0xFFDBEAFE), accentSoft = Color(0xFF1D4ED8), navBar = Color(0xFFF1F4F9),
)

val LocalStudyColors = staticCompositionLocalOf { DarkStudyColors }

private val DarkScheme = darkColorScheme(
    primary = Palette.Blue, onPrimary = Color.White,
    primaryContainer = Palette.BlueTint, onPrimaryContainer = Color(0xFFBFD3FF),
    secondary = Palette.BlueSoft,
    background = Palette.Navy, onBackground = Palette.Text,
    surface = Palette.Navy, onSurface = Palette.Text,
    surfaceVariant = Palette.Surface, onSurfaceVariant = Palette.TextSoft,
    surfaceContainer = Palette.Surface, surfaceContainerHigh = Palette.SurfaceHigh,
    outline = Palette.Border, outlineVariant = Palette.Divider,
    error = Palette.Red,
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF2563EB), onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE), onPrimaryContainer = Color(0xFF1E3A8A),
    background = Color(0xFFF7F9FC), onBackground = Color(0xFF0B1220),
    surface = Color(0xFFF7F9FC), onSurface = Color(0xFF0B1220),
    surfaceVariant = Color.White, onSurfaceVariant = Color(0xFF3B4458),
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFEEF2F8),
    outline = Color(0xFFD5DCE8), outlineVariant = Color(0xFFE3E8F0),
)

/*
 * The mockups use Space Grotesk for headings and Inter for text. To match exactly, add the
 * two font files under res/font and swap these families; the system sans is used until then.
 */
private val Heading = FontFamily.SansSerif
private val Body = FontFamily.SansSerif

private val StudyTypography = Typography(
    displaySmall = TextStyle(fontFamily = Heading, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 36.sp),
    headlineMedium = TextStyle(fontFamily = Heading, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontFamily = Heading, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Body, fontSize = 17.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontFamily = Body, fontSize = 15.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontFamily = Body, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    labelMedium = TextStyle(fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, letterSpacing = 0.7.sp),
    labelSmall = TextStyle(fontFamily = Body, fontSize = 11.sp),
)

private val StudyShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun SmartStudyTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    // Dark is the designed default; the light scheme is ready for the Settings toggle (Phase 9).
    val colors = if (darkTheme) DarkStudyColors else LightStudyColors
    androidx.compose.runtime.CompositionLocalProvider(LocalStudyColors provides colors) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkScheme else LightScheme,
            typography = StudyTypography,
            shapes = StudyShapes,
            content = content,
        )
    }
}

object StudyTheme {
    val colors: StudyColors @Composable get() = LocalStudyColors.current
}
