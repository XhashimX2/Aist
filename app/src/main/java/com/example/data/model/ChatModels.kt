package com.example.data.model

import android.net.Uri

data class RunSettings(
    val model: String = "",
    val temperature: Double? = null,
    val topP: Double? = null,
    val topK: Int? = null,
    val maxOutputTokens: Int? = null,
    val thinkingBudget: Int? = null,
    val thinkingLevel: String? = null,
    val enableCodeExecution: Boolean = false,
    val enableSearchAsATool: Boolean = false,
    val enableBrowseAsATool: Boolean = false
)

data class GroundingSource(
    val uri: String,
    val title: String
)

data class GroundingInfo(
    val queries: List<String> = emptyList(),
    val sources: List<GroundingSource> = emptyList()
)

data class UrlContextEntry(
    val url: String,
    val status: String
)

data class ToolCodeOutput(
    val name: String,
    val lang: String,
    val code: String
)

data class TurnUsage(
    val promptTokenCount: Int = 0,
    val candidatesTokenCount: Int = 0,
    val thoughtsTokenCount: Int = 0,
    val totalTokenCount: Int = 0,
    val cachedContentTokenCount: Int = 0,
    val toolUsePromptTokenCount: Int = 0
)

/**
 * Pure message model for reading & API chats.
 * Archived inline media / attachments are intentionally stripped at parse time.
 * For live API chats, we only record lightweight tool code outputs and sent image counts.
 */
data class ChatMessage(
    val index: Int,
    val role: String, // "user" or "model"
    val text: String,
    val thought: String = "",
    val tokens: Int = 0,
    val thoughtTokens: Int = 0,
    val textTokens: Int = 0,
    val inputTokens: Int = 0,
    val cachedTokens: Int = 0,
    val toolUseTokens: Int = 0,
    val totalTurnTokens: Int = 0,
    val latencyMs: Int = 0,
    val modelUsed: String = "",
    val createTime: String = "",
    val finishReason: String = "",
    val hiddenContextApplied: Boolean = false,
    val hiddenContextText: String = "",
    val uploadedImageCount: Int = 0,
    val toolCodes: List<ToolCodeOutput> = emptyList(),
    val grounding: GroundingInfo? = null,
    val urlContext: List<UrlContextEntry> = emptyList(),
    val usage: TurnUsage? = null,
    val rawModelPartsJson: String = "" // preserved JSON array string for exact multi-turn Gemini continuity
)

data class ChatData(
    val id: String,
    val formatVersion: Int = 1,
    val runSettings: RunSettings = RunSettings(),
    val systemInstruction: String = "",
    val totalTokens: Int = 0,
    val messageCount: Int = 0,
    val firstMsgTime: String = "",
    val lastMsgTime: String = "",
    val messages: List<ChatMessage> = emptyList()
)

data class ParsedChatMeta(
    val model: String,
    val totalTokens: Int,
    val messageCount: Int,
    val firstMsgTime: String,
    val lastMsgTime: String,
    val searchText: String
)

data class ComposerImageAttachment(
    val id: String,
    val uri: Uri,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long
)

data class GeminiModelSpec(
    val id: String,
    val label: String,
    val rpm: Int,
    val tpm: Int,
    val rpd: Int,
    val note: String
)

data class RemoteModelInfo(
    val id: String,
    val displayName: String,
    val inputTokenLimit: Int,
    val outputTokenLimit: Int
)

data class ThinkingModeSpec(
    val id: String,
    val label: String
)

data class ModelUsageRow(
    val id: String,
    val label: String,
    val note: String,
    val rpmLimit: Int,
    val tpmLimit: Int,
    val rpdLimit: Int,
    val rpmUsed: Int,
    val tpmUsed: Int,
    val rpdUsed: Int,
    val errors: Int,
    val errors429: Int,
    val inputTokens: Int,
    val outputTokens: Int,
    val thoughtTokens: Int,
    val totalTokens: Int,
    val cachedTokens: Int,
    val lastRequestAt: Double
)

data class UsageTotals(
    val requests: Int = 0,
    val errors: Int = 0,
    val errors429: Int = 0,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val thoughtTokens: Int = 0,
    val totalTokens: Int = 0,
    val cachedTokens: Int = 0
)

data class UsageSnapshot(
    val dayKey: String,
    val nextResetIso: String,
    val secondsToReset: Long,
    val totals: UsageTotals,
    val models: List<ModelUsageRow>
)
