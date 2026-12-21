package com.example.data.parser

import com.example.data.model.ChatData
import com.example.data.model.ChatMessage
import com.example.data.model.GroundingInfo
import com.example.data.model.GroundingSource
import com.example.data.model.ParsedChatMeta
import com.example.data.model.RunSettings
import com.example.data.model.ToolCodeOutput
import com.example.data.model.TurnUsage
import com.example.data.model.UrlContextEntry
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object ChatParser {

    private val KNOWN_EXTENSIONS = setOf(
        ".png", ".jpg", ".jpeg", ".gif", ".webp", ".bmp", ".svg", ".ico", ".tiff", ".tif", ".avif", ".heic",
        ".mp3", ".wav", ".ogg", ".flac", ".m4a", ".aac", ".wma", ".opus", ".amr",
        ".mp4", ".mkv", ".avi", ".mov", ".wmv", ".webm", ".m4v", ".3gp", ".3gpp", ".flv",
        ".pdf", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx", ".odt", ".ods", ".odp", ".rtf",
        ".txt", ".md", ".csv", ".tsv", ".xml", ".yaml", ".yml", ".toml", ".ini", ".cfg", ".log",
        ".py", ".js", ".ts", ".jsx", ".tsx", ".html", ".htm", ".css", ".scss", ".less", ".php", ".rb",
        ".java", ".c", ".cpp", ".cc", ".h", ".hpp", ".cs", ".go", ".rs", ".swift", ".kt", ".sql",
        ".sh", ".bash", ".bat", ".cmd", ".ps1", ".vbs", ".lua", ".r", ".ipynb", ".env",
        ".zip", ".rar", ".7z", ".tar", ".gz", ".bz2", ".xz", ".iso",
        ".exe", ".msi", ".apk", ".dll", ".bin", ".db", ".sqlite", ".sqlite3", ".srt", ".vtt", ".ass"
    )

    private val EXTENSION_PATTERN = Regex("^\\.[a-z][a-z0-9]{0,6}$")
    private val PASTE_PREFIX_PATTERN = Regex("^paste(?:\\b|[\\s_\\-\\d])", RegexOption.IGNORE_CASE)
    private val BRANCH_PREFIX_PATTERN = Regex("^(?:local\\s+|branch\\s+of\\s+)+", RegexOption.IGNORE_CASE)

    /**
     * Matches config.py's is_attachment_filename:
     * AI Studio exports chats without extensions (or occasionally .json).
     * Skips PASTE* files and known media/code/archive extensions.
     */
    fun isAttachmentFilename(filename: String?): Boolean {
        val name = filename?.trim().orEmpty()
        if (name.isEmpty()) return true
        if (name.equals("desktop.ini", ignoreCase = true) || name.equals("thumbs.db", ignoreCase = true)) return true
        if (name.startsWith(".")) return true
        if (PASTE_PREFIX_PATTERN.containsMatchIn(name)) return true
        val dotIdx = name.lastIndexOf('.')
        if (dotIdx <= 0) return false
        val ext = name.substring(dotIdx).lowercase(Locale.US)
        if (ext == ".json") return false // Allow explicit JSON chat files too
        if (ext in KNOWN_EXTENSIONS) return true
        if (EXTENSION_PATTERN.matches(ext)) return true
        return false
    }

    fun stripBranchPrefixes(name: String?): String {
        var cleaned = name?.trim().orEmpty()
        var previous: String? = null
        while (cleaned != previous) {
            previous = cleaned
            cleaned = BRANCH_PREFIX_PATTERN.replace(cleaned, "").trim()
        }
        return cleaned.lowercase(Locale.US)
    }

    fun buildSearchText(messages: List<ChatMessage>): String {
        return messages
            .mapNotNull { it.text.trim().takeIf { t -> t.isNotEmpty() } }
            .joinToString("\n")
            .lowercase(Locale.US)
    }

    fun utcIsoNow(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date())
    }

    private fun isoFromMillis(millis: Long): String {
        if (millis <= 0L) return ""
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(millis))
    }

    /**
     * Parses a raw AI Studio export JSON file into pure message structures.
     * Deliberately ignores inline base64 blobs and archived attachments per user request.
     */
    fun parseRawAiStudioJson(rawJsonText: String, chatId: String, fileMtimeMillis: Long): Pair<ChatData, ParsedChatMeta> {
        val cleaned = rawJsonText.removePrefix("\uFEFF")
        val raw = JSONObject(cleaned)
        val fallbackTime = isoFromMillis(fileMtimeMillis)

        // If this is already our cached/local formatVersion=1 JSON
        if (raw.optInt("formatVersion", 0) == 1 && raw.has("messages")) {
            val chat = chatDataFromCacheJson(cleaned, chatId)
            val meta = ParsedChatMeta(
                model = chat.runSettings.model,
                totalTokens = chat.totalTokens,
                messageCount = chat.messages.size,
                firstMsgTime = chat.firstMsgTime.ifEmpty { fallbackTime },
                lastMsgTime = chat.lastMsgTime.ifEmpty { fallbackTime },
                searchText = buildSearchText(chat.messages)
            )
            return chat to meta
        }

        val rsObj = raw.optJSONObject("runSettings")
        val modelName = rsObj?.optString("model", "")?.trim().orEmpty()
        val sysObj = raw.opt("systemInstruction")
        val systemInstruction = when (sysObj) {
            is JSONObject -> sysObj.optString("text", "")
            is String -> sysObj
            else -> ""
        }

        val runSettings = RunSettings(
            model = modelName,
            temperature = rsObj?.let { if (it.has("temperature") && !it.isNull("temperature")) it.optDouble("temperature") else null },
            topP = rsObj?.let { if (it.has("topP") && !it.isNull("topP")) it.optDouble("topP") else null },
            topK = rsObj?.let { if (it.has("topK") && !it.isNull("topK")) it.optInt("topK") else null },
            maxOutputTokens = rsObj?.let { if (it.has("maxOutputTokens") && !it.isNull("maxOutputTokens")) it.optInt("maxOutputTokens") else null },
            thinkingBudget = rsObj?.let { if (it.has("thinkingBudget") && !it.isNull("thinkingBudget")) it.optInt("thinkingBudget") else null },
            thinkingLevel = rsObj?.let { if (it.has("thinkingLevel") && !it.isNull("thinkingLevel")) it.optString("thinkingLevel", "") else null }?.takeIf { it.isNotEmpty() },
            enableCodeExecution = rsObj?.optBoolean("enableCodeExecution", false) ?: false,
            enableSearchAsATool = rsObj?.optBoolean("enableSearchAsATool", false) ?: false,
            enableBrowseAsATool = rsObj?.optBoolean("enableBrowseAsATool", false) ?: false
        )

        val chunkedPrompt = raw.optJSONObject("chunkedPrompt")
        val rawChunks = chunkedPrompt?.optJSONArray("chunks") ?: JSONArray()

        val messages = mutableListOf<ChatMessage>()
        val timestamps = mutableListOf<String>()
        var totalTokens = 0

        var pendingThoughtText = ""
        var pendingThoughtTokens = 0
        var pendingThoughtTime = ""
        var hasPendingThought = false

        fun flushPendingThought() {
            if (hasPendingThought) {
                if (pendingThoughtText.isNotBlank()) {
                    messages.add(
                        ChatMessage(
                            index = messages.size,
                            role = "model",
                            text = "",
                            thought = pendingThoughtText,
                            tokens = pendingThoughtTokens,
                            thoughtTokens = pendingThoughtTokens,
                            textTokens = 0,
                            createTime = pendingThoughtTime
                        )
                    )
                }
                pendingThoughtText = ""
                pendingThoughtTokens = 0
                pendingThoughtTime = ""
                hasPendingThought = false
            }
        }

        for (i in 0 until rawChunks.length()) {
            val chunk = rawChunks.optJSONObject(i) ?: continue
            val rawRole = chunk.optString("role", "user").lowercase(Locale.US)
            val role = when (rawRole) {
                "model", "assistant" -> "model"
                else -> "user"
            }
            val isThought = chunk.optBoolean("isThought", false)
            val tokens = chunk.optInt("tokenCount", 0)
            val createTime = chunk.optString("createTime", "").trim()
            val finishReason = chunk.optString("finishReason", "").trim()

            totalTokens += tokens
            if (createTime.isNotEmpty()) timestamps.add(createTime)

            if (role == "model") {
                if (isThought) {
                    val tText = extractChunkText(chunk, isThoughtOnly = true).ifEmpty {
                        chunk.optString("text", "")
                    }
                    if (!hasPendingThought) {
                        hasPendingThought = true
                        pendingThoughtText = tText
                        pendingThoughtTokens = tokens
                        pendingThoughtTime = createTime
                    } else {
                        if (tText.isNotEmpty()) {
                            pendingThoughtText = (pendingThoughtText + "\n\n" + tText).trim()
                        }
                        pendingThoughtTokens += tokens
                        if (pendingThoughtTime.isEmpty() && createTime.isNotEmpty()) {
                            pendingThoughtTime = createTime
                        }
                    }
                    continue
                }

                val (mixedThought, mixedAnswer) = extractMixedModelParts(chunk)
                val directText = if (chunk.has("text") && !chunk.isNull("text")) chunk.optString("text", "") else null
                val answerText = if (!directText.isNullOrEmpty()) directText else mixedAnswer
                val inlineThought = if (directText == null) mixedThought else ""

                var combinedThought = ""
                var thoughtTokens = 0
                var msgTime = createTime

                if (hasPendingThought) {
                    combinedThought = pendingThoughtText
                    thoughtTokens = pendingThoughtTokens
                    if (msgTime.isEmpty() && pendingThoughtTime.isNotEmpty()) msgTime = pendingThoughtTime
                    pendingThoughtText = ""
                    pendingThoughtTokens = 0
                    pendingThoughtTime = ""
                    hasPendingThought = false
                }
                if (inlineThought.isNotEmpty()) {
                    combinedThought = if (combinedThought.isEmpty()) inlineThought else "$combinedThought\n\n$inlineThought".trim()
                }

                // Skip empty model turns that only carried stripped media
                if (answerText.isBlank() && combinedThought.isBlank()) continue

                messages.add(
                    ChatMessage(
                        index = messages.size,
                        role = "model",
                        text = answerText,
                        thought = combinedThought,
                        tokens = thoughtTokens + tokens,
                        thoughtTokens = thoughtTokens,
                        textTokens = tokens,
                        createTime = msgTime,
                        finishReason = finishReason
                    )
                )
            } else {
                flushPendingThought()
                val text = extractChunkText(chunk, isThoughtOnly = false)
                // Skip user chunks that only contained stripped media/attachments
                if (text.isBlank()) continue
                messages.add(
                    ChatMessage(
                        index = messages.size,
                        role = "user",
                        text = text,
                        tokens = tokens,
                        textTokens = tokens,
                        createTime = createTime
                    )
                )
            }
        }
        flushPendingThought()

        timestamps.sort()
        val firstMsgTime = timestamps.firstOrNull() ?: fallbackTime
        val lastMsgTime = timestamps.lastOrNull() ?: fallbackTime

        val chatData = ChatData(
            id = chatId,
            formatVersion = 1,
            runSettings = runSettings,
            systemInstruction = systemInstruction,
            totalTokens = totalTokens,
            messageCount = messages.size,
            firstMsgTime = firstMsgTime,
            lastMsgTime = lastMsgTime,
            messages = messages
        )
        val meta = ParsedChatMeta(
            model = modelName,
            totalTokens = totalTokens,
            messageCount = messages.size,
            firstMsgTime = firstMsgTime,
            lastMsgTime = lastMsgTime,
            searchText = buildSearchText(messages)
        )
        return chatData to meta
    }

    private fun extractChunkText(chunk: JSONObject, isThoughtOnly: Boolean): String {
        val direct = chunk.opt("text")
        if (direct is String && direct.isNotEmpty()) return direct
        val parts = chunk.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            val pText = p.opt("text") as? String ?: continue
            if (pText.isEmpty()) continue
            val pIsThought = p.optBoolean("thought", false)
            if (isThoughtOnly && pIsThought) sb.append(pText)
            else if (!isThoughtOnly && !pIsThought) sb.append(pText)
        }
        return sb.toString()
    }

    private fun extractMixedModelParts(chunk: JSONObject): Pair<String, String> {
        val parts = chunk.optJSONArray("parts") ?: return "" to ""
        val thoughtSb = StringBuilder()
        val answerSb = StringBuilder()
        for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            val pText = p.opt("text") as? String ?: continue
            if (pText.isEmpty()) continue
            if (p.optBoolean("thought", false)) thoughtSb.append(pText)
            else answerSb.append(pText)
        }
        return thoughtSb.toString() to answerSb.toString()
    }

    fun chatDataToCacheJson(chat: ChatData): String {
        val root = JSONObject()
        root.put("id", chat.id)
        root.put("formatVersion", 1)
        root.put("systemInstruction", chat.systemInstruction)
        root.put("totalTokens", chat.totalTokens)
        root.put("messageCount", chat.messages.size)
        root.put("firstMsgTime", chat.firstMsgTime)
        root.put("lastMsgTime", chat.lastMsgTime)

        val rs = JSONObject()
        rs.put("model", chat.runSettings.model)
        chat.runSettings.temperature?.let { rs.put("temperature", it) }
        chat.runSettings.topP?.let { rs.put("topP", it) }
        chat.runSettings.topK?.let { rs.put("topK", it) }
        chat.runSettings.maxOutputTokens?.let { rs.put("maxOutputTokens", it) }
        chat.runSettings.thinkingBudget?.let { rs.put("thinkingBudget", it) }
        chat.runSettings.thinkingLevel?.let { rs.put("thinkingLevel", it) }
        rs.put("enableCodeExecution", chat.runSettings.enableCodeExecution)
        rs.put("enableSearchAsATool", chat.runSettings.enableSearchAsATool)
        rs.put("enableBrowseAsATool", chat.runSettings.enableBrowseAsATool)
        root.put("runSettings", rs)

        val msgsArr = JSONArray()
        for (m in chat.messages) {
            val o = JSONObject()
            o.put("index", m.index)
            o.put("role", m.role)
            o.put("text", m.text)
            o.put("thought", m.thought)
            o.put("tokens", m.tokens)
            o.put("thoughtTokens", m.thoughtTokens)
            o.put("textTokens", m.textTokens)
            o.put("inputTokens", m.inputTokens)
            o.put("cachedTokens", m.cachedTokens)
            o.put("toolUseTokens", m.toolUseTokens)
            o.put("totalTurnTokens", m.totalTurnTokens)
            o.put("latencyMs", m.latencyMs)
            o.put("modelUsed", m.modelUsed)
            o.put("createTime", m.createTime)
            o.put("finishReason", m.finishReason)
            o.put("hiddenContextApplied", m.hiddenContextApplied)
            o.put("hiddenContextText", m.hiddenContextText)
            o.put("uploadedImageCount", m.uploadedImageCount)
            if (m.rawModelPartsJson.isNotEmpty()) {
                o.put("rawModelPartsJson", m.rawModelPartsJson)
            }
            if (m.toolCodes.isNotEmpty()) {
                val tcArr = JSONArray()
                for (tc in m.toolCodes) {
                    tcArr.put(
                        JSONObject()
                            .put("name", tc.name)
                            .put("lang", tc.lang)
                            .put("code", tc.code)
                    )
                }
                o.put("toolCodes", tcArr)
            }
            m.grounding?.let { g ->
                val go = JSONObject()
                val qArr = JSONArray()
                g.queries.forEach { qArr.put(it) }
                go.put("queries", qArr)
                val sArr = JSONArray()
                g.sources.forEach { sArr.put(JSONObject().put("uri", it.uri).put("title", it.title)) }
                go.put("sources", sArr)
                o.put("grounding", go)
            }
            if (m.urlContext.isNotEmpty()) {
                val uArr = JSONArray()
                m.urlContext.forEach { uArr.put(JSONObject().put("url", it.url).put("status", it.status)) }
                o.put("urlContext", uArr)
            }
            m.usage?.let { u ->
                o.put(
                    "usage", JSONObject()
                        .put("promptTokenCount", u.promptTokenCount)
                        .put("candidatesTokenCount", u.candidatesTokenCount)
                        .put("thoughtsTokenCount", u.thoughtsTokenCount)
                        .put("totalTokenCount", u.totalTokenCount)
                        .put("cachedContentTokenCount", u.cachedContentTokenCount)
                        .put("toolUsePromptTokenCount", u.toolUsePromptTokenCount)
                )
            }
            msgsArr.put(o)
        }
        root.put("messages", msgsArr)
        return root.toString()
    }

    fun chatDataFromCacheJson(jsonText: String, fallbackId: String): ChatData {
        val root = JSONObject(jsonText)
        val rsObj = root.optJSONObject("runSettings")
        val runSettings = RunSettings(
            model = rsObj?.optString("model", "").orEmpty(),
            temperature = rsObj?.let { if (it.has("temperature") && !it.isNull("temperature")) it.optDouble("temperature") else null },
            topP = rsObj?.let { if (it.has("topP") && !it.isNull("topP")) it.optDouble("topP") else null },
            topK = rsObj?.let { if (it.has("topK") && !it.isNull("topK")) it.optInt("topK") else null },
            maxOutputTokens = rsObj?.let { if (it.has("maxOutputTokens") && !it.isNull("maxOutputTokens")) it.optInt("maxOutputTokens") else null },
            thinkingBudget = rsObj?.let { if (it.has("thinkingBudget") && !it.isNull("thinkingBudget")) it.optInt("thinkingBudget") else null },
            thinkingLevel = rsObj?.let { if (it.has("thinkingLevel") && !it.isNull("thinkingLevel")) it.optString("thinkingLevel", "") else null }?.takeIf { it.isNotEmpty() },
            enableCodeExecution = rsObj?.optBoolean("enableCodeExecution", false) ?: false,
            enableSearchAsATool = rsObj?.optBoolean("enableSearchAsATool", false) ?: false,
            enableBrowseAsATool = rsObj?.optBoolean("enableBrowseAsATool", false) ?: false
        )

        val msgsArr = root.optJSONArray("messages") ?: JSONArray()
        val messages = mutableListOf<ChatMessage>()
        for (i in 0 until msgsArr.length()) {
            val o = msgsArr.optJSONObject(i) ?: continue
            val tcArr = o.optJSONArray("toolCodes")
            val toolCodes = mutableListOf<ToolCodeOutput>()
            if (tcArr != null) {
                for (k in 0 until tcArr.length()) {
                    val tc = tcArr.optJSONObject(k) ?: continue
                    toolCodes.add(
                        ToolCodeOutput(
                            name = tc.optString("name", "Code"),
                            lang = tc.optString("lang", ""),
                            code = tc.optString("code", "")
                        )
                    )
                }
            }
            val gObj = o.optJSONObject("grounding")
            val grounding = if (gObj != null) {
                val queries = mutableListOf<String>()
                gObj.optJSONArray("queries")?.let { qa ->
                    for (k in 0 until qa.length()) queries.add(qa.optString(k))
                }
                val sources = mutableListOf<GroundingSource>()
                gObj.optJSONArray("sources")?.let { sa ->
                    for (k in 0 until sa.length()) {
                        val so = sa.optJSONObject(k) ?: continue
                        val uri = so.optString("uri", "")
                        if (uri.isNotEmpty()) sources.add(GroundingSource(uri, so.optString("title", uri)))
                    }
                }
                GroundingInfo(queries, sources)
            } else null

            val uArr = o.optJSONArray("urlContext")
            val urlCtx = mutableListOf<UrlContextEntry>()
            if (uArr != null) {
                for (k in 0 until uArr.length()) {
                    val uo = uArr.optJSONObject(k) ?: continue
                    val u = uo.optString("url", "")
                    if (u.isNotEmpty()) urlCtx.add(UrlContextEntry(u, uo.optString("status", "")))
                }
            }

            val usageObj = o.optJSONObject("usage")
            val usage = if (usageObj != null) {
                TurnUsage(
                    promptTokenCount = usageObj.optInt("promptTokenCount", 0),
                    candidatesTokenCount = usageObj.optInt("candidatesTokenCount", 0),
                    thoughtsTokenCount = usageObj.optInt("thoughtsTokenCount", 0),
                    totalTokenCount = usageObj.optInt("totalTokenCount", 0),
                    cachedContentTokenCount = usageObj.optInt("cachedContentTokenCount", 0),
                    toolUsePromptTokenCount = usageObj.optInt("toolUsePromptTokenCount", 0)
                )
            } else null

            messages.add(
                ChatMessage(
                    index = o.optInt("index", i),
                    role = o.optString("role", "user"),
                    text = o.optString("text", ""),
                    thought = o.optString("thought", ""),
                    tokens = o.optInt("tokens", 0),
                    thoughtTokens = o.optInt("thoughtTokens", 0),
                    textTokens = o.optInt("textTokens", 0),
                    inputTokens = o.optInt("inputTokens", 0),
                    cachedTokens = o.optInt("cachedTokens", 0),
                    toolUseTokens = o.optInt("toolUseTokens", 0),
                    totalTurnTokens = o.optInt("totalTurnTokens", 0),
                    latencyMs = o.optInt("latencyMs", 0),
                    modelUsed = o.optString("modelUsed", ""),
                    createTime = o.optString("createTime", ""),
                    finishReason = o.optString("finishReason", ""),
                    hiddenContextApplied = o.optBoolean("hiddenContextApplied", false),
                    hiddenContextText = o.optString("hiddenContextText", ""),
                    uploadedImageCount = o.optInt("uploadedImageCount", 0),
                    toolCodes = toolCodes,
                    grounding = grounding,
                    urlContext = urlCtx,
                    usage = usage,
                    rawModelPartsJson = o.optString("rawModelPartsJson", "")
                )
            )
        }

        return ChatData(
            id = root.optString("id", fallbackId),
            formatVersion = 1,
            runSettings = runSettings,
            systemInstruction = root.optString("systemInstruction", ""),
            totalTokens = root.optInt("totalTokens", 0),
            messageCount = messages.size,
            firstMsgTime = root.optString("firstMsgTime", ""),
            lastMsgTime = root.optString("lastMsgTime", ""),
            messages = messages
        )
    }

    fun exportChatToMarkdown(chat: ChatData, displayTitle: String, includeThoughts: Boolean = true): String {
        val lines = mutableListOf<String>()
        lines.add("# $displayTitle")
        lines.add("")
        if (chat.runSettings.model.isNotEmpty()) {
            lines.add("- **Model:** `${chat.runSettings.model}`")
        }
        lines.add("- **Total Tokens:** ${chat.totalTokens}")
        lines.add("- **Messages:** ${chat.messages.size}")
        if (chat.firstMsgTime.isNotEmpty()) lines.add("- **First Message:** `${chat.firstMsgTime}`")
        if (chat.lastMsgTime.isNotEmpty()) lines.add("- **Last Message:** `${chat.lastMsgTime}`")
        lines.add("")

        val sys = chat.systemInstruction.trim()
        if (sys.isNotEmpty()) {
            lines.addAll(listOf("## System Instruction", "", sys, "", "---", ""))
        }

        chat.messages.forEachIndexed { idx, msg ->
            val roleLabel = if (msg.role == "user") "User" else "Model"
            val metaBits = mutableListOf<String>()
            if (msg.createTime.isNotEmpty()) metaBits.add(msg.createTime)
            if (msg.tokens > 0) metaBits.add("${msg.tokens} tokens")
            val header = if (metaBits.isNotEmpty()) {
                "## ${idx + 1}. $roleLabel (${metaBits.joinToString(" | ")})"
            } else {
                "## ${idx + 1}. $roleLabel"
            }
            lines.add(header)
            lines.add("")
            if (includeThoughts && msg.thought.isNotBlank()) {
                lines.addAll(listOf("<details>", "<summary>Thoughts</summary>", "", msg.thought.trim(), "", "</details>", ""))
            }
            val body = msg.text.trim()
            if (body.isNotEmpty()) {
                lines.add(body)
                lines.add("")
            }
            lines.addAll(listOf("---", ""))
        }
        return lines.joinToString("\n").trim() + "\n"
    }

    fun recalcChat(chat: ChatData): Pair<ChatData, ParsedChatMeta> {
        var totalTokens = 0
        val timestamps = mutableListOf<String>()
        val reindexed = chat.messages.mapIndexed { idx, m ->
            totalTokens += m.tokens
            if (m.createTime.isNotEmpty()) timestamps.add(m.createTime)
            m.copy(index = idx)
        }
        timestamps.sort()
        val first = timestamps.firstOrNull() ?: chat.firstMsgTime
        val last = timestamps.lastOrNull() ?: chat.lastMsgTime
        val updated = chat.copy(
            totalTokens = totalTokens,
            messageCount = reindexed.size,
            firstMsgTime = first,
            lastMsgTime = last,
            messages = reindexed
        )
        val meta = ParsedChatMeta(
            model = updated.runSettings.model,
            totalTokens = totalTokens,
            messageCount = reindexed.size,
            firstMsgTime = first,
            lastMsgTime = last,
            searchText = buildSearchText(reindexed)
        )
        return updated to meta
    }
}
