package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Dark palette matching AI Studio Local Reader styles.css
val DarkBgApp = Color(0xFF191919)
val DarkBgTopbar = Color(0xFF1F1F1F)
val DarkBgSidebar = Color(0xFF1C1C1C)
val DarkBgSurface = Color(0xFF1F1F1F)
val DarkBgSurfaceHigh = Color(0xFF252525)
val DarkBgSurfaceHighest = Color(0xFF2A2A2A)
val DarkBgInput = Color(0xFF141414)
val DarkBgBlockquote = Color(0xFF242424)
val DarkBgCode = Color(0xFF161616)
val DarkBgInlineCode = Color(0xFF303030)
val DarkBgActive = Color(0x1AFFFFFF)
val DarkBgHover = Color(0x0EFFFFFF)
val DarkBorderMain = Color(0xFF2A2A2A)
val DarkBorderStrong = Color(0xFF3A3A3A)
val DarkTextPrimary = Color(0xFFE5E2E1)
val DarkTextBright = Color(0xFFFCFCFC)
val DarkTextSecondary = Color(0xFFA8A8A8)
val DarkTextDim = Color(0xFF6F6F6F)
val DarkTextLink = Color(0xFF87A9FF)
val DarkDanger = Color(0xFFEF4444)
val DarkDangerBg = Color(0xFF3B1D1D)
val DarkMsgUserBg = Color(0x09FFFFFF)
val DarkMsgFlash = Color(0x14FFFFFF)

// Light palette matching AI Studio Local Reader styles.css [data-theme="light"]
val LightBgApp = Color(0xFFFCFCFC)
val LightBgTopbar = Color(0xFFF5F5F5)
val LightBgSidebar = Color(0xFFF5F5F5)
val LightBgSurface = Color(0xFFFFFFFF)
val LightBgSurfaceHigh = Color(0xFFEFEFEF)
val LightBgSurfaceHighest = Color(0xFFE6E6E6)
val LightBgInput = Color(0xFFFFFFFF)
val LightBgBlockquote = Color(0xFFF0F0F0)
val LightBgCode = Color(0xFFF3F3F3)
val LightBgInlineCode = Color(0xFFE8E8E8)
val LightBgActive = Color(0x1A1C1C1C)
val LightBgHover = Color(0x0D1C1C1C)
val LightBorderMain = Color(0x1A1C1C1C)
val LightBorderStrong = Color(0x381C1C1C)
val LightTextPrimary = Color(0xFF1C1C1C)
val LightTextBright = Color(0xFF000000)
val LightTextSecondary = Color(0xFF525252)
val LightTextDim = Color(0xFF9A9A9A)
val LightTextLink = Color(0xFF0B57D0)
val LightDanger = Color(0xFFB91C1C)
val LightDangerBg = Color(0xFFFEE2E2)
val LightMsgUserBg = Color(0x08000000)
val LightMsgFlash = Color(0x12000000)

val AccentGreen = Color(0xFF3DDB85)
val AccentWarn = Color(0xFFF59E0B)

// Exact 26 tag colors from config.py TAG_COLORS
val TagColorsMap: Map<String, Color> = mapOf(
    "a" to Color(0xFFEF4444),
    "b" to Color(0xFFF97316),
    "c" to Color(0xFFF59E0B),
    "d" to Color(0xFFEAB308),
    "e" to Color(0xFF84CC16),
    "f" to Color(0xFF22C55E),
    "g" to Color(0xFF10B981),
    "h" to Color(0xFF14B8A6),
    "i" to Color(0xFF06B6D4),
    "j" to Color(0xFF0EA5E9),
    "k" to Color(0xFF3B82F6),
    "l" to Color(0xFF6366F1),
    "m" to Color(0xFF8B5CF6),
    "n" to Color(0xFFA855F7),
    "o" to Color(0xFFD946EF),
    "p" to Color(0xFFEC4899),
    "q" to Color(0xFFF43F5E),
    "r" to Color(0xFFFB7185),
    "s" to Color(0xFF38BDF8),
    "t" to Color(0xFF4ADE80),
    "u" to Color(0xFFFACC15),
    "v" to Color(0xFFC084FC),
    "w" to Color(0xFF2DD4BF),
    "x" to Color(0xFFFB923C),
    "y" to Color(0xFFA3E635),
    "z" to Color(0xFF94A3B8)
)

// 5 calm study highlight colors (adaptive translucent fills for Dark & Light)
enum class HighlightPaletteColor(
    val id: Int,
    val labelEn: String,
    val labelAr: String,
    val swatch: Color,
    val darkFill: Color,
    val lightFill: Color,
    val darkBorder: Color,
    val lightBorder: Color
) {
    AMBER(
        id = 1,
        labelEn = "Yellow",
        labelAr = "أصفر",
        swatch = Color(0xFFF3C969),
        darkFill = Color(0x52F3C969),
        lightFill = Color(0x70FDE68A),
        darkBorder = Color(0x80F3C969),
        lightBorder = Color(0x99D97706)
    ),
    MINT(
        id = 2,
        labelEn = "Green",
        labelAr = "أخضر",
        swatch = Color(0xFF6EE7B7),
        darkFill = Color(0x476EE7B7),
        lightFill = Color(0x66A7F3D0),
        darkBorder = Color(0x786EE7B7),
        lightBorder = Color(0x8C059669)
    ),
    SKY(
        id = 3,
        labelEn = "Blue",
        labelAr = "أزرق",
        swatch = Color(0xFF7DD3FC),
        darkFill = Color(0x477DD3FC),
        lightFill = Color(0x66BAE6FD),
        darkBorder = Color(0x787DD3FC),
        lightBorder = Color(0x8C0284C7)
    ),
    ROSE(
        id = 4,
        labelEn = "Rose",
        labelAr = "وردي",
        swatch = Color(0xFFFDA4AF),
        darkFill = Color(0x4AFDA4AF),
        lightFill = Color(0x66FECDD3),
        darkBorder = Color(0x78FDA4AF),
        lightBorder = Color(0x8CE11D48)
    ),
    PEACH(
        id = 5,
        labelEn = "Peach",
        labelAr = "خوخي",
        swatch = Color(0xFFFDBA74),
        darkFill = Color(0x4AFDBA74),
        lightFill = Color(0x66FED7AA),
        darkBorder = Color(0x78FDBA74),
        lightBorder = Color(0x8CEA580C)
    );

    fun fill(isDark: Boolean): Color = if (isDark) darkFill else lightFill
    fun border(isDark: Boolean): Color = if (isDark) darkBorder else lightBorder

    companion object {
        fun fromId(id: Int): HighlightPaletteColor = entries.firstOrNull { it.id == id } ?: AMBER
    }
}

const val CUSTOM_HIGHLIGHT_COLOR_ID = 6

fun highlightSwatch(colorId: Int, customColorArgb: Long?): Color =
    if (colorId == CUSTOM_HIGHLIGHT_COLOR_ID && customColorArgb != null) {
        Color(customColorArgb)
    } else {
        HighlightPaletteColor.fromId(colorId).swatch
    }

fun highlightFill(colorId: Int, customColorArgb: Long?, isDark: Boolean): Color =
    if (colorId == CUSTOM_HIGHLIGHT_COLOR_ID && customColorArgb != null) {
        Color(customColorArgb).copy(alpha = if (isDark) 0.32f else 0.42f)
    } else {
        HighlightPaletteColor.fromId(colorId).fill(isDark)
    }

fun highlightBorder(colorId: Int, customColorArgb: Long?, isDark: Boolean): Color =
    if (colorId == CUSTOM_HIGHLIGHT_COLOR_ID && customColorArgb != null) {
        Color(customColorArgb).copy(alpha = if (isDark) 0.55f else 0.65f)
    } else {
        HighlightPaletteColor.fromId(colorId).border(isDark)
    }
