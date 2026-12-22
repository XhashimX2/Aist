package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

val InterFontFamily = FontFamily(
    Font(R.font.inter, FontWeight.Normal),
    Font(R.font.inter, FontWeight.Medium),
    Font(R.font.inter, FontWeight.SemiBold),
    Font(R.font.inter, FontWeight.Bold)
)

// Arial-compatible Liberation Sans, with Noto Sans Arabic as glyph fallback.
val ArialFontFamily = FontFamily(
    Font(R.font.arial, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.arial_bold, FontWeight.Bold, FontStyle.Normal),
    Font(R.font.arial_italic, FontWeight.Normal, FontStyle.Italic),
    Font(R.font.arial_bold_italic, FontWeight.Bold, FontStyle.Italic),
    Font(R.font.noto_sans_arabic, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.noto_sans_arabic, FontWeight.Bold, FontStyle.Normal)
)

val CairoFontFamily = FontFamily(
    Font(R.font.cairo, FontWeight.Normal),
    Font(R.font.cairo, FontWeight.Medium),
    Font(R.font.cairo, FontWeight.SemiBold),
    Font(R.font.cairo, FontWeight.Bold)
)

val TajawalFontFamily = FontFamily(
    Font(R.font.tajawal, FontWeight.Normal),
    Font(R.font.tajawal, FontWeight.Bold)
)

val IbmPlexArabicFontFamily = FontFamily(
    Font(R.font.ibm_plex_sans_arabic, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_arabic, FontWeight.Bold)
)

val NotoSansArabicFontFamily = FontFamily(
    Font(R.font.noto_sans_arabic, FontWeight.Normal),
    Font(R.font.noto_sans_arabic, FontWeight.Bold)
)

val AmiriFontFamily = FontFamily(
    Font(R.font.amiri, FontWeight.Normal),
    Font(R.font.amiri, FontWeight.Bold)
)

val JetBrainsMonoFontFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Bold)
)

data class AppFontOption(
    val id: String,
    val label: String,
    val family: FontFamily
)

val AvailableFonts: List<AppFontOption> = listOf(
    AppFontOption("Inter", "Inter", InterFontFamily),
    AppFontOption("Arial", "Arial", ArialFontFamily),
    AppFontOption("Cairo", "Cairo (Arabic / EN)", CairoFontFamily),
    AppFontOption("Tajawal", "Tajawal (Arabic)", TajawalFontFamily),
    AppFontOption("IBM Plex Sans Arabic", "IBM Plex Sans Arabic", IbmPlexArabicFontFamily),
    AppFontOption("Noto Sans Arabic", "Noto Sans Arabic", NotoSansArabicFontFamily),
    AppFontOption("Amiri", "Amiri (Serif Arabic)", AmiriFontFamily),
    AppFontOption("JetBrains Mono", "JetBrains Mono", JetBrainsMonoFontFamily),
    AppFontOption("System", "System Default", FontFamily.Default)
)

fun fontFamilyForId(id: String): FontFamily =
    AvailableFonts.firstOrNull { it.id.equals(id, ignoreCase = true) }?.family ?: InterFontFamily

val SampleEnglish = "The quick brown fox jumps over the lazy dog 12345"
val SampleArabic = "مرحباً بك في قارئ محادثات الذكاء الاصطناعي السريع 12345"

val Typography = Typography(
    titleLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    titleSmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 11.5.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp,
        lineHeight = 15.sp
    ),
    labelSmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        lineHeight = 14.sp
    )
)
