package com.apkeditor.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class ThemeMode { System, Light, Dark, Terminal }

private val Ink = Color(0xFF1C1B19)
private val Paper = Color(0xFFF6F5F3)
private val White = Color(0xFFFFFFFF)
private val Line = Color(0xFFD5D1CB)
private val Tide = Color(0xFF1B3A4B)
private val TideInk = Color(0xFFF7F4EE)
private val Clay = Color(0xFF6E4B3A)
private val Mist = Color(0xFF5C5852)

private val Night = Color(0xFF121416)
private val NightSurface = Color(0xFF1A1D20)
private val NightLine = Color(0xFF3A4046)
private val NightText = Color(0xFFE7E4DF)
private val NightTide = Color(0xFFA9C7D4)

private val TermBg = Color(0xFF101614)
private val TermSurface = Color(0xFF17201C)
private val TermLine = Color(0xFF31443B)
private val TermText = Color(0xFFE4F0E9)
private val TermAccent = Color(0xFF8FCBB0)

private val LightColors = lightColorScheme(
    primary = Tide,
    onPrimary = TideInk,
    secondary = Clay,
    onSecondary = Color.White,
    background = Paper,
    onBackground = Ink,
    surface = White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFEEEBE6),
    onSurfaceVariant = Mist,
    outline = Line,
    outlineVariant = Color(0xFFE4E1DB),
    error = Color(0xFF8C2F2F),
    onError = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = NightTide,
    onPrimary = Color(0xFF0E2A36),
    secondary = Color(0xFFE0C2B2),
    onSecondary = Color(0xFF2C1B14),
    background = Night,
    onBackground = NightText,
    surface = NightSurface,
    onSurface = NightText,
    surfaceVariant = Color(0xFF24282C),
    onSurfaceVariant = Color(0xFFB7B2AA),
    outline = NightLine,
    outlineVariant = Color(0xFF2C3136),
    error = Color(0xFFE7A3A3),
    onError = Color(0xFF3A1212),
)

private val TerminalColors = darkColorScheme(
    primary = TermAccent,
    onPrimary = Color(0xFF10241A),
    secondary = Color(0xFFD7C48A),
    onSecondary = Color(0xFF2A230F),
    background = TermBg,
    onBackground = TermText,
    surface = TermSurface,
    onSurface = TermText,
    surfaceVariant = Color(0xFF22302A),
    onSurfaceVariant = Color(0xFFB7CBBF),
    outline = TermLine,
    outlineVariant = Color(0xFF24332C),
    error = Color(0xFFE7A3A3),
    onError = Color(0xFF3A1212),
)

private val AppType = Typography(
    headlineSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.3.sp),
)

val Mono = FontFamily.Monospace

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
    val context = LocalContext.current
    val colors = when {
        mode == ThemeMode.Terminal -> TerminalColors
        dynamicColor && Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context)
        dynamicColor && Build.VERSION.SDK_INT >= 31 && !dark -> dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, typography = AppType, content = content)
}
