package com.example.data.prefs

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val language: String = "en", // "en" default per user choice
    val theme: String = "dark", // "dark" default per user choice
    val showThoughts: Boolean = true,
    val autoExpandThoughts: Boolean = false,
    val smartCollapseCode: Boolean = true,
    val fontId: String = "Inter",
    val fontSizeSp: Int = 14,
    val rootFolderUri: String = "",
    val rootFolderName: String = "",
    val defaultSort: String = "last_desc",
    val activeHighlightColorId: Int = 1, // 1..5 calm palette, 6 = custom
    val activeHighlightCustomColorArgb: Long = 0xFFF3C969,
    val geminiApiKey: String = "",
    val chatDefaultModel: String = "gemini-3.5-flash-lite",
    val chatStreamEnabled: Boolean = true,
    val chatThinkingMode: String = "default",
    val chatThinkingBudget: Int = 1024,
    val chatTemperature: String = "",
    val chatMaxOutputTokens: Int = 0,
    val chatHiddenContext: Boolean = false,
    val chatToolSearch: Boolean = false,
    val chatToolUrlContext: Boolean = false,
    val chatToolCodeExecution: Boolean = false
)

class AppSettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
    private val secretsPrefs = context.applicationContext.getSharedPreferences("api_secrets", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readAll())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun readAll(): AppSettings = AppSettings(
        language = prefs.getString("language", "en") ?: "en",
        theme = prefs.getString("theme", "dark") ?: "dark",
        showThoughts = prefs.getBoolean("show_thoughts", true),
        autoExpandThoughts = prefs.getBoolean("auto_expand_thoughts", false),
        smartCollapseCode = prefs.getBoolean("smart_collapse_code", true),
        fontId = prefs.getString("font_id", "Inter") ?: "Inter",
        fontSizeSp = prefs.getInt("font_size", 14).coerceIn(10, 28),
        rootFolderUri = prefs.getString("root_folder_uri", "") ?: "",
        rootFolderName = prefs.getString("root_folder_name", "") ?: "",
        defaultSort = prefs.getString("default_sort", "last_desc") ?: "last_desc",
        activeHighlightColorId = prefs.getInt("active_highlight_color", 1).coerceIn(1, 6),
        activeHighlightCustomColorArgb = prefs.getLong("active_highlight_custom_color", 0xFFF3C969),
        geminiApiKey = secretsPrefs.getString("gemini_api_key", "") ?: "",
        chatDefaultModel = prefs.getString("chat_default_model", "gemini-3.5-flash-lite") ?: "gemini-3.5-flash-lite",
        chatStreamEnabled = prefs.getBoolean("chat_stream_enabled", true),
        chatThinkingMode = prefs.getString("chat_thinking_mode", "default") ?: "default",
        chatThinkingBudget = prefs.getInt("chat_thinking_budget", 1024).coerceAtLeast(0),
        chatTemperature = prefs.getString("chat_temperature", "") ?: "",
        chatMaxOutputTokens = prefs.getInt("chat_max_output_tokens", 0).coerceAtLeast(0),
        chatHiddenContext = prefs.getBoolean("chat_hidden_context", false),
        chatToolSearch = prefs.getBoolean("chat_tool_search", false),
        chatToolUrlContext = prefs.getBoolean("chat_tool_url_context", false),
        chatToolCodeExecution = prefs.getBoolean("chat_tool_code_execution", false)
    )

    fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        val next = transform(_settings.value).let {
            it.copy(
                language = if (it.language in listOf("en", "ar")) it.language else "en",
                theme = if (it.theme in listOf("dark", "light")) it.theme else "dark",
                fontSizeSp = it.fontSizeSp.coerceIn(10, 28),
                activeHighlightColorId = it.activeHighlightColorId.coerceIn(1, 6),
                defaultSort = if (it.defaultSort in listOf("recent", "last_desc", "last_asc", "first_desc", "first_asc", "name_asc")) it.defaultSort else "last_desc",
                chatThinkingBudget = it.chatThinkingBudget.coerceAtLeast(0),
                chatMaxOutputTokens = it.chatMaxOutputTokens.coerceAtLeast(0),
                geminiApiKey = it.geminiApiKey.trim(),
                chatDefaultModel = it.chatDefaultModel.trim().ifEmpty { "gemini-3.5-flash-lite" }
            )
        }
        prefs.edit()
            .putString("language", next.language)
            .putString("theme", next.theme)
            .putBoolean("show_thoughts", next.showThoughts)
            .putBoolean("auto_expand_thoughts", next.autoExpandThoughts)
            .putBoolean("smart_collapse_code", next.smartCollapseCode)
            .putString("font_id", next.fontId)
            .putInt("font_size", next.fontSizeSp)
            .putString("root_folder_uri", next.rootFolderUri)
            .putString("root_folder_name", next.rootFolderName)
            .putString("default_sort", next.defaultSort)
            .putInt("active_highlight_color", next.activeHighlightColorId)
            .putLong("active_highlight_custom_color", next.activeHighlightCustomColorArgb)
            .putString("chat_default_model", next.chatDefaultModel)
            .putBoolean("chat_stream_enabled", next.chatStreamEnabled)
            .putString("chat_thinking_mode", next.chatThinkingMode)
            .putInt("chat_thinking_budget", next.chatThinkingBudget)
            .putString("chat_temperature", next.chatTemperature)
            .putInt("chat_max_output_tokens", next.chatMaxOutputTokens)
            .putBoolean("chat_hidden_context", next.chatHiddenContext)
            .putBoolean("chat_tool_search", next.chatToolSearch)
            .putBoolean("chat_tool_url_context", next.chatToolUrlContext)
            .putBoolean("chat_tool_code_execution", next.chatToolCodeExecution)
            .apply()
        secretsPrefs.edit()
            .putString("gemini_api_key", next.geminiApiKey)
            .apply()
        _settings.value = next
        return next
    }

    /** Flush pending asynchronous preference writes before a full backup. */
    fun flush() {
        prefs.edit().commit()
        secretsPrefs.edit().commit()
    }
}
