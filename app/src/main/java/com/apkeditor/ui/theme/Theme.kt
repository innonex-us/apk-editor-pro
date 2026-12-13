package com.apkeditor.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apkeditor.R

enum class ThemeMode { System, Light, Dark, Terminal }

/** Spacing on an 8dp grid. Screen margins are 16dp compact and 24dp expanded. */
object Space {
    val x1 = 4.dp
    val x2 = 8.dp
    val x3 = 12.dp
    val x4 = 16.dp
    val x5 = 20.dp
    val x6 = 24.dp
    val x8 = 32.dp
    val x10 = 40.dp
    val x12 = 48.dp
}

object Radius {
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
}

private val Paper = Color(0xFFF7F7F5)
private val PaperRaised = Color(0xFFFFFFFF)
private val PaperSunken = Color(0xFFEEEDE9)
private val PaperLine = Color(0xFFE4E4E0)
private val PaperLineStrong = Color(0xFFD2D3CF)
private val Ink = Color(0xFF1A1C1F)
private val InkSoft = Color(0xFF5C6168)
private val Steel = Color(0xFF3E7492)
private val SteelWash = Color(0xFFE5EEF3)

private val Night = Color(0xFF0E0F12)
private val NightRaised = Color(0xFF15171C)
private val NightSunken = Color(0xFF1C1F26)
private val NightHigh = Color(0xFF23262E)
private val NightLine = Color(0xFF2C3038)
private val NightText = Color(0xFFE7E6E3)
private val NightSoft = Color(0xFFA7ABB3)
private val SteelNight = Color(0xFF8FB4D4)
private val SteelNightWash = Color(0xFF1A2833)

private val TermBg = Color(0xFF101412)
private val TermRaised = Color(0xFF161C19)
private val TermSunken = Color(0xFF1C2420)
private val TermLine = Color(0xFF2C3832)
private val TermText = Color(0xFFE4EFE8)
private val TermSoft = Color(0xFFB7C7BD)
private val TermAccent = Color(0xFF8FCBB0)

private val Danger = Color(0xFF8E3A3A)
private val DangerNight = Color(0xFFE3A8A8)
private val DangerWash = Color(0xFFF6E8E8)
private val DangerWashNight = Color(0xFF2A1818)

val DisplayFont = FontFamily(
    Font(R.font.outfit_regular, FontWeight.Normal),
    Font(R.font.outfit_medium, FontWeight.Medium),
)

val SansFont = FontFamily(
    Font(R.font.plex_regular, FontWeight.Normal),
    Font(R.font.plex_medium, FontWeight.Medium),
)

val Mono = FontFamily(
    Font(R.font.jet_regular, FontWeight.Normal),
    Font(R.font.jet_medium, FontWeight.Medium),
)

private val LightColors = lightColorScheme(
    primary = Steel,
    onPrimary = Paper,
    primaryContainer = SteelWash,
    onPrimaryContainer = Color(0xFF163244),
    secondary = InkSoft,
    onSecondary = Paper,
    secondaryContainer = PaperSunken,
    onSecondaryContainer = Ink,
    background = Paper,
    onBackground = Ink,
    surface = PaperRaised,
    onSurface = Ink,
    surfaceVariant = PaperSunken,
    onSurfaceVariant = InkSoft,
    surfaceContainerLowest = PaperRaised,
    surfaceContainerLow = Color(0xFFF3F3F1),
    surfaceContainer = PaperSunken,
    surfaceContainerHigh = Color(0xFFE8E7E3),
    outline = PaperLineStrong,
    outlineVariant = PaperLine,
    error = Danger,
    onError = Paper,
    errorContainer = DangerWash,
    onErrorContainer = Color(0xFF4A1616),
    scrim = Color(0x990E0F12),
    surfaceTint = Color.Transparent,
    inverseSurface = NightRaised,
    inverseOnSurface = NightText,
)

private val DarkColors = darkColorScheme(
    primary = SteelNight,
    onPrimary = Color(0xFF0E1418),
    primaryContainer = SteelNightWash,
    onPrimaryContainer = Color(0xFFD5E6F1),
    secondary = NightSoft,
    onSecondary = Night,
    secondaryContainer = NightSunken,
    onSecondaryContainer = NightText,
    background = Night,
    onBackground = NightText,
    surface = NightRaised,
    onSurface = NightText,
    surfaceVariant = NightSunken,
    onSurfaceVariant = NightSoft,
    surfaceContainerLowest = Night,
    surfaceContainerLow = NightRaised,
    surfaceContainer = NightSunken,
    surfaceContainerHigh = NightHigh,
    outline = NightLine,
    outlineVariant = Color(0xFF262A31),
    error = DangerNight,
    onError = Color(0xFF2A1212),
    errorContainer = DangerWashNight,
    onErrorContainer = DangerNight,
    scrim = Color(0xCC07080A),
    surfaceTint = Color.Transparent,
    inverseSurface = Paper,
    inverseOnSurface = Ink,
)

private val TerminalColors = darkColorScheme(
    primary = TermAccent,
    onPrimary = Color(0xFF102018),
    primaryContainer = Color(0xFF1A2C24),
    onPrimaryContainer = Color(0xFFD7EEE2),
    secondary = Color(0xFFD7C48A),
    onSecondary = Color(0xFF241E0E),
    background = TermBg,
    onBackground = TermText,
    surface = TermRaised,
    onSurface = TermText,
    surfaceVariant = TermSunken,
    onSurfaceVariant = TermSoft,
    surfaceContainerLow = TermRaised,
    surfaceContainer = TermSunken,
    outline = TermLine,
    outlineVariant = Color(0xFF24302B),
    error = DangerNight,
    onError = Color(0xFF2A1212),
    errorContainer = DangerWashNight,
    onErrorContainer = DangerNight,
    scrim = Color(0xCC07080A),
    surfaceTint = Color.Transparent,
)

private val AppType = Typography(
    displaySmall = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.Medium, fontSize = 32.sp, lineHeight = 40.sp, letterSpacing = (-0.4).sp),
    headlineLarge = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.Medium, fontSize = 28.sp, lineHeight = 36.sp, letterSpacing = (-0.3).sp),
    headlineMedium = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.Medium, fontSize = 24.sp, lineHeight = 32.sp, letterSpacing = (-0.2).sp),
    headlineSmall = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.15).sp),
    titleLarge = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 28.sp, letterSpacing = (-0.1).sp),
    titleMedium = TextStyle(fontFamily = SansFont, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = SansFont, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = SansFont, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = SansFont, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = SansFont, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = SansFont, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontFamily = SansFont, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.6.sp),
    labelSmall = TextStyle(fontFamily = SansFont, fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 14.sp, letterSpacing = 0.8.sp),
)

val CodeStyle = TextStyle(
    fontFamily = Mono,
    fontWeight = FontWeight.Normal,
    fontSize = 12.5.sp,
    lineHeight = 20.sp,
)

private val AppShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(Radius.s),
    small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(Radius.m),
    large = androidx.compose.foundation.shape.RoundedCornerShape(Radius.l),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
)

@Immutable
data class EditorPalette(val keyword: Color, val string: Color, val comment: Color, val gutter: Color)

val LocalEditorPalette = staticCompositionLocalOf {
    EditorPalette(Color(0xFF3E7492), Color(0xFF1A1C1F), Color(0xFF8A8E94), Color(0xFF8A8E94))
}

@Composable
fun editorPalette(): EditorPalette {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.4f
    return if (dark) {
        EditorPalette(
            keyword = MaterialTheme.colorScheme.primary,
            string = Color(0xFFE4D3C4),
            comment = Color(0xFF8E949C),
            gutter = Color(0xFF6E747C),
        )
    } else {
        EditorPalette(
            keyword = MaterialTheme.colorScheme.primary,
            string = Color(0xFF6A5346),
            comment = Color(0xFF8A8E94),
            gutter = Color(0xFF9A9EA4),
        )
    }
}

private fun Color.luminance(): Float {
    fun c(channel: Float): Float {
        val v = channel / 255f
        return if (v <= 0.03928f) v / 12.92f else Math.pow(((v + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    }
    return 0.2126f * c(red * 255f) + 0.7152f * c(green * 255f) + 0.0722f * c(blue * 255f)
}

@Composable
fun ApkEditorTheme(
    mode: ThemeMode,
    dynamicColor: Boolean,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark, ThemeMode.Terminal -> true
    }
    val colors = when {
        mode == ThemeMode.Terminal -> TerminalColors
        dynamicColor && android.os.Build.VERSION.SDK_INT >= 31 && dark ->
            androidx.compose.material3.dynamicDarkColorScheme(androidx.compose.ui.platform.LocalContext.current).copy(surfaceTint = Color.Transparent)
        dynamicColor && android.os.Build.VERSION.SDK_INT >= 31 && !dark ->
            androidx.compose.material3.dynamicLightColorScheme(androidx.compose.ui.platform.LocalContext.current).copy(surfaceTint = Color.Transparent)
        dark -> DarkColors
        else -> LightColors
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalEditorPalette provides editorPaletteFor(dark, mode)) {
        MaterialTheme(colorScheme = colors, typography = AppType, shapes = AppShapes, content = content)
    }
}

private fun editorPaletteFor(dark: Boolean, mode: ThemeMode): EditorPalette {
    if (mode == ThemeMode.Terminal) {
        return EditorPalette(Color(0xFF8FCBB0), Color(0xFFE4D3C4), Color(0xFF8AA396), Color(0xFF6E8478))
    }
    return if (dark) {
        EditorPalette(Color(0xFF8FB4D4), Color(0xFFE4D3C4), Color(0xFF8E949C), Color(0xFF6E747C))
    } else {
        EditorPalette(Color(0xFF3E7492), Color(0xFF6A5346), Color(0xFF8A8E94), Color(0xFF9A9EA4))
    }
}
