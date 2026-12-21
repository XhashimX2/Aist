package com.example.ui.markdown

import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection

object BiDiUtils {
    private val rtlRegex = Regex("[\\u0590-\\u05FF\\u0600-\\u06FF\\u0750-\\u077F\\u08A0-\\u08FF\\uFB50-\\uFDFF\\uFE70-\\uFEFF]")
    private val ltrRegex = Regex("[A-Za-z]")
    private val stripInlineRegex = Regex("(`[^`]*`|\\$\\$?[\\s\\S]*?\\$\\$?|\\*\\*|__|~~|\\[|\\]\\([^)]*\\))")

    /**
     * First-strong BiDi detection matching markdown.js FIRST_STRONG logic.
     */
    fun isRtlText(raw: String): Boolean {
        val cleaned = raw.replace(stripInlineRegex, " ")
        for (ch in cleaned) {
            val s = ch.toString()
            if (rtlRegex.containsMatchIn(s)) return true
            if (ltrRegex.containsMatchIn(s)) return false
        }
        return false
    }

    fun isMostlyArabic(raw: String): Boolean {
        var ar = 0
        var en = 0
        for (ch in raw) {
            val code = ch.code
            if (code in 0x0600..0x06FF || code in 0x0750..0x077F || code in 0x08A0..0x08FF) ar++
            else if (ch in 'A'..'Z' || ch in 'a'..'z') en++
        }
        return ar > en && ar >= 4
    }

    fun textDirectionFor(raw: String): TextDirection =
        if (isRtlText(raw)) TextDirection.Rtl else TextDirection.Ltr

    fun layoutDirectionFor(raw: String): LayoutDirection =
        if (isRtlText(raw)) LayoutDirection.Rtl else LayoutDirection.Ltr

    fun formatCompactTokens(tokens: Int): String {
        if (tokens < 1000) return tokens.toString()
        val k = tokens / 1000.0
        return if (k >= 100) "${k.toInt()}k" else String.format(java.util.Locale.US, "%.1fk", k)
    }

    fun formatTimestamp(iso: String): String {
        if (iso.isBlank()) return ""
        return try {
            // 2025-12-01T14:32:05.000Z -> 2025-12-01 14:32
            if (iso.length >= 16 && iso.contains("T")) {
                iso.substring(0, 10) + " " + iso.substring(11, 16)
            } else iso
        } catch (_: Exception) {
            iso
        }
    }
}
