package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class ReaderColors(
    val isDark: Boolean,
    val bgApp: Color,
    val bgTopbar: Color,
    val bgSidebar: Color,
    val bgSurface: Color,
    val bgSurfaceHigh: Color,
    val bgSurfaceHighest: Color,
    val bgInput: Color,
    val bgBlockquote: Color,
    val bgCode: Color,
    val bgInlineCode: Color,
    val bgActive: Color,
    val bgHover: Color,
    val borderMain: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textBright: Color,
    val textSecondary: Color,
    val textDim: Color,
    val textLink: Color,
    val danger: Color,
    val dangerBg: Color,
    val msgUserBg: Color,
    val msgFlash: Color
)

val DarkReaderColors = ReaderColors(
    isDark = true,
    bgApp = DarkBgApp,
    bgTopbar = DarkBgTopbar,
    bgSidebar = DarkBgSidebar,
    bgSurface = DarkBgSurface,
    bgSurfaceHigh = DarkBgSurfaceHigh,
    bgSurfaceHighest = DarkBgSurfaceHighest,
    bgInput = DarkBgInput,
    bgBlockquote = DarkBgBlockquote,
    bgCode = DarkBgCode,
    bgInlineCode = DarkBgInlineCode,
    bgActive = DarkBgActive,
    bgHover = DarkBgHover,
    borderMain = DarkBorderMain,
    borderStrong = DarkBorderStrong,
    textPrimary = DarkTextPrimary,
    textBright = DarkTextBright,
    textSecondary = DarkTextSecondary,
    textDim = DarkTextDim,
    textLink = DarkTextLink,
    danger = DarkDanger,
    dangerBg = DarkDangerBg,
    msgUserBg = DarkMsgUserBg,
    msgFlash = DarkMsgFlash
)

val LightReaderColors = ReaderColors(
    isDark = false,
    bgApp = LightBgApp,
    bgTopbar = LightBgTopbar,
    bgSidebar = LightBgSidebar,
    bgSurface = LightBgSurface,
    bgSurfaceHigh = LightBgSurfaceHigh,
    bgSurfaceHighest = LightBgSurfaceHighest,
    bgInput = LightBgInput,
    bgBlockquote = LightBgBlockquote,
    bgCode = LightBgCode,
    bgInlineCode = LightBgInlineCode,
    bgActive = LightBgActive,
    bgHover = LightBgHover,
    borderMain = LightBorderMain,
    borderStrong = LightBorderStrong,
    textPrimary = LightTextPrimary,
    textBright = LightTextBright,
    textSecondary = LightTextSecondary,
    textDim = LightTextDim,
    textLink = LightTextLink,
    danger = LightDanger,
    dangerBg = LightDangerBg,
    msgUserBg = LightMsgUserBg,
    msgFlash = LightMsgFlash
)

val LocalReaderColors = staticCompositionLocalOf { DarkReaderColors }

private val DarkM3Scheme = darkColorScheme(
    primary = DarkTextBright,
    onPrimary = DarkBgApp,
    secondary = DarkTextSecondary,
    onSecondary = DarkBgApp,
    tertiary = DarkTextLink,
    background = DarkBgApp,
    onBackground = DarkTextPrimary,
    surface = DarkBgSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkBgSurfaceHigh,
    onSurfaceVariant = DarkTextSecondary,
    surfaceContainerLowest = DarkBgInput,
    surfaceContainerLow = DarkBgSidebar,
    surfaceContainer = DarkBgSurface,
    surfaceContainerHigh = DarkBgSurfaceHigh,
    surfaceContainerHighest = DarkBgSurfaceHighest,
    outline = DarkBorderStrong,
    outlineVariant = DarkBorderMain,
    error = DarkDanger,
    onError = Color.White,
    errorContainer = DarkDangerBg,
    onErrorContainer = DarkTextBright
)

private val LightM3Scheme = lightColorScheme(
    primary = LightTextBright,
    onPrimary = LightBgApp,
    secondary = LightTextSecondary,
    onSecondary = LightBgApp,
    tertiary = LightTextLink,
    background = LightBgApp,
    onBackground = LightTextPrimary,
    surface = LightBgSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightBgSurfaceHigh,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = LightBgInput,
    surfaceContainerLow = LightBgSidebar,
    surfaceContainer = LightBgSurface,
    surfaceContainerHigh = LightBgSurfaceHigh,
    surfaceContainerHighest = LightBgSurfaceHighest,
    outline = LightBorderStrong,
    outlineVariant = LightBorderMain,
    error = LightDanger,
    onError = Color.White,
    errorContainer = LightDangerBg,
    onErrorContainer = LightTextBright
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(7.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(18.dp)
)

@Composable
fun StudioReaderTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colors = if (darkTheme) DarkReaderColors else LightReaderColors
    val m3Scheme = if (darkTheme) DarkM3Scheme else LightM3Scheme

    CompositionLocalProvider(LocalReaderColors provides colors) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = Typography,
            shapes = AppShapes,
            content = content
        )
    }
}
