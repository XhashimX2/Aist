package com.example.data.gemini

import android.content.Context
import android.util.Base64
import com.example.data.model.ChatMessage
import com.example.data.model.ComposerImageAttachment
import com.example.data.model.GroundingInfo
import com.example.data.model.GroundingSource
import com.example.data.model.RemoteModelInfo
import com.example.data.model.ToolCodeOutput
import com.example.data.model.TurnUsage
import com.example.data.model.UrlContextEntry
import com.example.data.parser.ChatParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class GeminiApiException(
    message: String,
    val statusCode: Int = 500,
    val apiStatus: String = ""
) : Exception(message)

sealed class StreamEvent {
    data class TextDelta(val delta: String) : StreamEvent()
    data class ThoughtDelta(val delta: String) : StreamEvent()
    data class ToolOutput(val output: ToolCodeOutput) : StreamEvent()
    data class Cancelled(val partialMessage: ChatMessage) : StreamEvent()
    data class Done(val message: ChatMessage) : StreamEvent()
}

class GeminiService(
    private val context: Context,
    val usageTracker: GeminiUsageTracker
) {
    private val baseUrl = "https://generativelanguage.googleapis.com/v1beta"
    private val uploadUrl = "https://generativelanguage.googleapis.com/upload/v1beta/files"
    private val maxInlineBytes = 15L * 1024L * 1024L
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    fun buildHiddenContextLine(
        model: String,
        thinkingMode: String,
        thinkingBudget: Int,
        searchEnabled: Boolean,
        urlContextEnabled: Boolean,
        codeExecutionEnabled: Boolean,
        streamEnabled: Boolean
    ): String {
        val activeTools = buildList {
            if (searchEnabled) add("search")
            if (urlContextEnabled) add("url")
            if (codeExecutionEnabled) add("code")
        }
        val toolsLabel = if (activeTools.isEmpty()) "none" else activeTools.joinToString(",")
        val thinkLabel = if (thinkingMode == "budget") "budget:$thinkingBudget" else thinkingMode.ifBlank { "default" }
        val localTs = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        return "[Meta: model=$model | thinking=$thinkLabel | tools=$toolsLabel | stream=${if (streamEnabled) "on" else "off"} | time=$localTs]"
    }

    private fun parseHttpError(statusCode: Int, rawBody: String): GeminiApiException {
        var msg = rawBody
        var apiStatus = ""
        try {
            val obj = JSONObject(rawBody)
            val err = obj.optJSONObject("error")
            if (err != null) {
                msg = err.optString("message", rawBody)
                apiStatus = err.optString("status", "")
            }
        } catch (_: Exception) {
        }
        val prefix = when (statusCode) {
            429 -> "Rate limit exceeded (429 RESOURCE_EXHAUSTED): "
            403 -> "Forbidden / API Key or Tool permission denied (403): "
            400 -> "Bad Request (400): "
            404 -> "Model or endpoint not found (404): "
            else -> "HTTP $statusCode: "
        }
        return GeminiApiException(prefix + msg.trim(), statusCode, apiStatus)
    }

    suspend fun listRemoteModels(apiKey: String): List<RemoteModelInfo> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) throw GeminiApiException("API key is empty. Add your Gemini API key in Settings.", 400)

        val models = mutableListOf<RemoteModelInfo>()
        var pageToken = ""
        repeat(5) {
            val url = if (pageToken.isEmpty()) {
                "$baseUrl/models?pageSize=200"
            } else {
                "$baseUrl/models?pageSize=200&pageToken=${URLEncoder.encode(pageToken, "UTF-8")}"
            }
            val req = Request.Builder()
                .url(url)
                .header("x-goog-api-key", key)
                .get()
                .build()
            val bodyStr = client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw parseHttpError(resp.code, text)
                text
            }
            val obj = JSONObject(bodyStr)
            val arr = obj.optJSONArray("models") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                var supportsGenerate = false
                for (j in 0 until methods.length()) {
                    if (methods.optString(j) == "generateContent") {
                        supportsGenerate = true
                        break
                    }
                }
                if (supportsGenerate) {
                    val rawName = m.optString("name")
                    val shortId = if (rawName.startsWith("models/")) rawName.substringAfter("models/") else rawName
                    models.add(
                        RemoteModelInfo(
                            id = shortId,
                            displayName = m.optString("displayName", shortId),
                            inputTokenLimit = m.optInt("inputTokenLimit", 0),
                            outputTokenLimit = m.optInt("outputTokenLimit", 0)
                        )
                    )
                }
            }
            pageToken = obj.optString("nextPageToken", "")
            if (pageToken.isEmpty()) return@withContext models
        }
        models
    }

    suspend fun prepareImagePart(apiKey: String, image: ComposerImageAttachment): JSONObject =
        withContext(Dispatchers.IO) {
            val bytes = context.contentResolver.openInputStream(image.uri)?.use { it.readBytes() }
                ?: throw GeminiApiException("Could not read image: ${image.name}", 400)
            val mime = image.mimeType.ifBlank { "image/jpeg" }
            if (bytes.size <= maxInlineBytes) {
                val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
                JSONObject().put(
                    "inlineData",
                    JSONObject().put("mimeType", mime).put("data", encoded)
                )
            } else {
                val uploaded = uploadFileResumable(apiKey, bytes, mime, image.name)
                JSONObject().put(
                    "fileData",
                    JSONObject()
                        .put("mimeType", uploaded.first)
                        .put("fileUri", uploaded.second)
                )
            }
        }

    private fun uploadFileResumable(
        apiKey: String,
        bytes: ByteArray,
        mimeType: String,
        displayName: String
    ): Pair<String, String> {
        val metaJson = JSONObject()
            .put("file", JSONObject().put("display_name", displayName.ifBlank { "image" }))
            .toString()
        val startReq = Request.Builder()
            .url(uploadUrl)
            .header("x-goog-api-key", apiKey)
            .header("X-Goog-Upload-Protocol", "resumable")
            .header("X-Goog-Upload-Command", "start")
            .header("X-Goog-Upload-Header-Content-Length", bytes.size.toString())
            .header("X-Goog-Upload-Header-Content-Type", mimeType)
            .post(metaJson.toRequestBody(jsonMediaType))
            .build()

        val targetUploadUrl = client.newCall(startReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw parseHttpError(resp.code, body)
            resp.header("X-Goog-Upload-URL") ?: resp.header("x-goog-upload-url")
        } ?: throw GeminiApiException("Gemini upload server did not return upload URL.", 502)

        val upReq = Request.Builder()
            .url(targetUploadUrl)
            .header("X-Goog-Upload-Offset", "0")
            .header("X-Goog-Upload-Command", "upload, finalize")
            .post(bytes.toRequestBody(mimeType.toMediaType()))
            .build()

        var fileObj = client.newCall(upReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw parseHttpError(resp.code, body)
            JSONObject(body).optJSONObject("file")
        } ?: throw GeminiApiException("Invalid file upload response from Gemini.", 502)

        val fileApiName = fileObj.optString("name", "")
        val deadline = System.currentTimeMillis() + 120_000L
        while (fileObj.optString("state").equals("PROCESSING", ignoreCase = true) && System.currentTimeMillis() < deadline) {
            Thread.sleep(2000L)
            val pollReq = Request.Builder()
                .url("$baseUrl/$fileApiName")
                .header("x-goog-api-key", apiKey)
                .get()
                .build()
            fileObj = client.newCall(pollReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw parseHttpError(resp.code, body)
                JSONObject(body)
            }
        }
        if (fileObj.optString("state").equals("FAILED", ignoreCase = true)) {
            throw GeminiApiException("Gemini failed to process the uploaded image.", 400)
        }
        val uri = fileObj.optString("uri", "")
        if (uri.isEmpty()) throw GeminiApiException("Missing uploaded file URI.", 502)
        return (fileObj.optString("mimeType").ifBlank { mimeType }) to uri
    }

    fun buildContents(
        historyMessages: List<ChatMessage>,
        newUserText: String,
        newUserImageParts: List<JSONObject>,
        hiddenContextLine: String
    ): JSONArray {
        val contents = JSONArray()

        fun pushTurn(role: String, parts: List<JSONObject>) {
            if (parts.isEmpty()) return
            if (contents.length() > 0 && contents.getJSONObject(contents.length() - 1).optString("role") == role) {
                val targetParts = contents.getJSONObject(contents.length() - 1).getJSONArray("parts")
                parts.forEach { targetParts.put(it) }
            } else {
                val arr = JSONArray()
                parts.forEach { arr.put(it) }
                contents.put(JSONObject().put("role", role).put("parts", arr))
            }
        }

        for (msg in historyMessages) {
            val role = if (msg.role.equals("model", ignoreCase = true)) "model" else "user"
            if (role == "model" && msg.rawModelPartsJson.isNotBlank()) {
                try {
                    val rawArr = JSONArray(msg.rawModelPartsJson)
                    val parsedParts = mutableListOf<JSONObject>()
                    for (i in 0 until rawArr.length()) {
                        rawArr.optJSONObject(i)?.let { parsedParts.add(it) }
                    }
                    if (parsedParts.isNotEmpty()) {
                        pushTurn("model", parsedParts)
                        continue
                    }
                } catch (_: Exception) {
                }
            }
            if (msg.text.isNotEmpty()) {
                pushTurn(role, listOf(JSONObject().put("text", msg.text)))
            }
        }

        val finalParts = mutableListOf<JSONObject>()
        if (hiddenContextLine.isNotBlank()) {
            finalParts.add(JSONObject().put("text", hiddenContextLine))
        }
        finalParts.addAll(newUserImageParts)
        if (newUserText.isNotEmpty()) {
            finalParts.add(JSONObject().put("text", newUserText))
        }
        if (finalParts.isEmpty()) {
            finalParts.add(JSONObject().put("text", " "))
        }
        pushTurn("user", finalParts)

        if (contents.length() > 0 && contents.getJSONObject(0).optString("role") == "model") {
            val shifted = JSONArray()
            shifted.put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", "(Continued conversation)")))
            )
            for (i in 0 until contents.length()) shifted.put(contents.getJSONObject(i))
            return shifted
        }
        return contents
    }

    fun buildRequestBody(
        contents: JSONArray,
        systemInstruction: String,
        thinkingMode: String,
        thinkingBudget: Int,
        temperature: String,
        maxOutputTokens: Int,
        searchEnabled: Boolean,
        urlContextEnabled: Boolean,
        codeExecutionEnabled: Boolean
    ): JSONObject {
        val body = JSONObject().put("contents", contents)
        val sys = systemInstruction.trim()
        if (sys.isNotEmpty()) {
            body.put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
        }

        val genCfg = JSONObject()
        if (maxOutputTokens > 0) {
            genCfg.put("maxOutputTokens", maxOutputTokens)
        }
        val tempDouble = temperature.trim().toDoubleOrNull()
        if (tempDouble != null) {
            genCfg.put("temperature", tempDouble)
        }

        when (thinkingMode.lowercase()) {
            "off" -> genCfg.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            "budget" -> genCfg.put(
                "thinkingConfig",
                JSONObject()
                    .put("thinkingBudget", thinkingBudget.coerceAtLeast(0))
                    .put("includeThoughts", true)
            )
            "minimal", "low", "medium", "high", "extra_high" -> genCfg.put(
                "thinkingConfig",
                JSONObject()
                    .put("thinkingLevel", thinkingMode.uppercase())
                    .put("includeThoughts", true)
            )
        }
        if (genCfg.length() > 0) body.put("generationConfig", genCfg)

        val tools = JSONArray()
        if (searchEnabled) tools.put(JSONObject().put("googleSearch", JSONObject()))
        if (urlContextEnabled) tools.put(JSONObject().put("urlContext", JSONObject()))
        if (codeExecutionEnabled) tools.put(JSONObject().put("codeExecution", JSONObject()))
        if (tools.length() > 0) body.put("tools", tools)

        return body
    }

    private class Accumulator {
        val text = StringBuilder()
        val thought = StringBuilder()
        val toolCodes = mutableListOf<ToolCodeOutput>()
        val rawModelParts = mutableListOf<JSONObject>()
        var finishReason = ""
        var blockReason = ""
        var blockMessage = ""
        val queries = mutableListOf<String>()
        val sources = mutableListOf<GroundingSource>()
        val urlContext = mutableListOf<UrlContextEntry>()
        var usage: JSONObject? = null
        var modelVersion = ""

        fun consume(payload: JSONObject): List<StreamEvent> {
            val emitted = mutableListOf<StreamEvent>()
            val pf = payload.optJSONObject("promptFeedback")
            if (pf != null && pf.optString("blockReason").isNotEmpty()) {
                blockReason = pf.optString("blockReason")
                blockMessage = pf.optString("blockReasonMessage")
            }
            val um = payload.optJSONObject("usageMetadata")
            if (um != null && um.length() > 0) {
                usage = um
            }
            val mv = payload.optString("modelVersion")
            if (mv.isNotEmpty()) modelVersion = mv

            val candidates = payload.optJSONArray("candidates") ?: return emitted
            if (candidates.length() == 0) return emitted
            val cand = candidates.optJSONObject(0) ?: return emitted
            val fr = cand.optString("finishReason")
            if (fr.isNotEmpty()) finishReason = fr

            cand.optJSONObject("groundingMetadata")?.let { gm ->
                val qs = gm.optJSONArray("webSearchQueries")
                if (qs != null) {
                    for (i in 0 until qs.length()) {
                        val q = qs.optString(i).trim()
                        if (q.isNotEmpty() && q !in queries) queries.add(q)
                    }
                }
                val chunks = gm.optJSONArray("groundingChunks")
                if (chunks != null) {
                    val existingUris = sources.map { it.uri }.toMutableSet()
                    for (i in 0 until chunks.length()) {
                        val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
                        val uri = web.optString("uri").trim()
                        if (uri.isNotEmpty() && existingUris.add(uri)) {
                            sources.add(GroundingSource(uri, web.optString("title").ifBlank { uri }))
                        }
                    }
                }
            }

            cand.optJSONObject("urlContextMetadata")?.let { ucm ->
                val entries = ucm.optJSONArray("urlMetadata")
                if (entries != null) {
                    val seen = urlContext.map { it.url }.toMutableSet()
                    for (i in 0 until entries.length()) {
                        val e = entries.optJSONObject(i) ?: continue
                        val url = e.optString("retrievedUrl").trim()
                        if (url.isNotEmpty() && seen.add(url)) {
                            urlContext.add(UrlContextEntry(url, e.optString("urlRetrievalStatus")))
                        }
                    }
                }
            }

            val parts = cand.optJSONObject("content")?.optJSONArray("parts") ?: return emitted
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (part.has("inlineData")) continue // Pure message viewer

                val rawCopy = JSONObject(part.toString())
                val isThought = rawCopy.optBoolean("thought", false)
                val sig = rawCopy.optString("thoughtSignature")

                if (isThought && rawCopy.has("text")) {
                    val delta = rawCopy.optString("text")
                    if (delta.isNotEmpty()) {
                        thought.append(delta)
                        emitted.add(StreamEvent.ThoughtDelta(delta))
                    }
                    val last = rawModelParts.lastOrNull()
                    if (last != null && last.optBoolean("thought", false) && last.has("text") &&
                        last.optString("thoughtSignature").isEmpty() && sig.isEmpty()
                    ) {
                        last.put("text", last.optString("text") + delta)
                    } else {
                        rawModelParts.add(rawCopy)
                    }
                    continue
                }

                if (rawCopy.has("text") && !isThought) {
                    val delta = rawCopy.optString("text")
                    if (delta.isNotEmpty()) {
                        text.append(delta)
                        emitted.add(StreamEvent.TextDelta(delta))
                    }
                    val last = rawModelParts.lastOrNull()
                    if (last != null && !last.optBoolean("thought", false) && last.has("text") &&
                        last.optString("thoughtSignature").isEmpty() && sig.isEmpty()
                    ) {
                        last.put("text", last.optString("text") + delta)
                    } else {
                        rawModelParts.add(rawCopy)
                    }
                    continue
                }

                val exec = part.optJSONObject("executableCode")
                if (exec != null && exec.optString("code").isNotEmpty()) {
                    val out = ToolCodeOutput(
                        name = "Executable Code",
                        lang = exec.optString("language", "python").lowercase(),
                        code = exec.optString("code").take(200_000)
                    )
                    toolCodes.add(out)
                    rawModelParts.add(rawCopy)
                    emitted.add(StreamEvent.ToolOutput(out))
                    continue
                }

                val res = part.optJSONObject("codeExecutionResult")
                if (res != null && res.optString("output").isNotEmpty()) {
                    val outcome = res.optString("outcome").trim()
                    val out = ToolCodeOutput(
                        name = "Code Output $outcome".trim(),
                        lang = "",
                        code = res.optString("output").take(200_000)
                    )
                    toolCodes.add(out)
                    rawModelParts.add(rawCopy)
                    emitted.add(StreamEvent.ToolOutput(out))
                    continue
                }

                rawModelParts.add(rawCopy)
            }
            return emitted
        }

        fun finalize(requestedModel: String, latencyMs: Long): ChatMessage {
            val um = usage
            val inTok = um?.optInt("promptTokenCount", 0) ?: 0
            val outTok = um?.optInt("candidatesTokenCount", 0) ?: 0
            val thTok = um?.optInt("thoughtsTokenCount", 0) ?: 0
            val totTok = (um?.optInt("totalTokenCount", 0) ?: 0).let { if (it > 0) it else inTok + outTok + thTok }
            val cachedTok = um?.optInt("cachedContentTokenCount", 0) ?: 0
            val toolTok = um?.optInt("toolUsePromptTokenCount", 0) ?: 0
            val cleanUsage = TurnUsage(
                promptTokenCount = inTok,
                candidatesTokenCount = outTok,
                thoughtsTokenCount = thTok,
                totalTokenCount = totTok,
                cachedContentTokenCount = cachedTok,
                toolUsePromptTokenCount = toolTok
            )
            val rawArr = JSONArray()
            rawModelParts.forEach { rawArr.put(it) }
            val grounding = if (queries.isNotEmpty() || sources.isNotEmpty()) {
                GroundingInfo(queries.toList(), sources.toList())
            } else null

            return ChatMessage(
                index = 0,
                role = "model",
                text = text.toString(),
                thought = thought.toString(),
                tokens = thTok + outTok,
                thoughtTokens = thTok,
                textTokens = outTok,
                inputTokens = inTok,
                cachedTokens = cachedTok,
                toolUseTokens = toolTok,
                totalTurnTokens = totTok,
                latencyMs = latencyMs.toInt(),
                modelUsed = modelVersion.ifBlank { requestedModel },
                createTime = ChatParser.utcIsoNow(),
                finishReason = finishReason,
                toolCodes = toolCodes.toList(),
                grounding = grounding,
                urlContext = urlContext.toList(),
                usage = cleanUsage,
                rawModelPartsJson = rawArr.toString()
            )
        }
    }

    suspend fun generate(
        apiKey: String,
        model: String,
        requestBody: JSONObject
    ): ChatMessage = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) throw GeminiApiException("API key is empty. Add your Gemini API key in Settings.", 400)
        val modelId = model.trim().ifEmpty { GeminiCatalog.DEFAULT_MODEL }
        val encodedModel = URLEncoder.encode(modelId, "UTF-8").replace("+", "%20")
        val url = "$baseUrl/models/$encodedModel:generateContent"
        val req = Request.Builder()
            .url(url)
            .header("x-goog-api-key", key)
            .post(requestBody.toString().toRequestBody(jsonMediaType))
            .build()
        val t0 = System.currentTimeMillis()
        val bodyStr = try {
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = parseHttpError(resp.code, text)
                    usageTracker.recordError(modelId, err.statusCode)
                    throw err
                }
                text
            }
        } catch (e: GeminiApiException) {
            throw e
        } catch (e: Exception) {
            usageTracker.recordError(modelId, 502)
            throw GeminiApiException("Network error: ${e.message}", 502)
        }
        val acc = Accumulator()
        acc.consume(JSONObject(bodyStr))
        if (acc.blockReason.isNotEmpty() && acc.text.isEmpty() && acc.thought.isEmpty()) {
            usageTracker.recordError(modelId, 400)
            val detail = if (acc.blockMessage.isNotEmpty()) " (${acc.blockMessage})" else ""
            throw GeminiApiException("Prompt blocked: ${acc.blockReason}$detail", 400)
        }
        val msg = acc.finalize(modelId, System.currentTimeMillis() - t0)
        msg.usage?.let { usageTracker.recordSuccess(modelId, it) }
        msg
    }

    fun generateStream(
        apiKey: String,
        model: String,
        requestBody: JSONObject,
        cancelFlag: AtomicBoolean
    ): Flow<StreamEvent> = flow {
        val key = apiKey.trim()
        if (key.isEmpty()) throw GeminiApiException("API key is empty. Add your Gemini API key in Settings.", 400)
        val modelId = model.trim().ifEmpty { GeminiCatalog.DEFAULT_MODEL }
        val encodedModel = URLEncoder.encode(modelId, "UTF-8").replace("+", "%20")
        val url = "$baseUrl/models/$encodedModel:streamGenerateContent?alt=sse"
        val req = Request.Builder()
            .url(url)
            .header("x-goog-api-key", key)
            .post(requestBody.toString().toRequestBody(jsonMediaType))
            .build()
        val t0 = System.currentTimeMillis()
        val acc = Accumulator()
        val call = client.newCall(req)

        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errText = resp.body?.string().orEmpty()
                    val err = parseHttpError(resp.code, errText)
                    usageTracker.recordError(modelId, err.statusCode)
                    throw err
                }
                val source = resp.body?.source() ?: throw GeminiApiException("Empty response body", 502)
                val dataLines = mutableListOf<String>()

                while (!source.exhausted()) {
                    if (cancelFlag.get() || !currentCoroutineContext().isActive) {
                        call.cancel()
                        emit(StreamEvent.Cancelled(acc.finalize(modelId, System.currentTimeMillis() - t0)))
                        return@flow
                    }
                    val line = source.readUtf8Line() ?: break
                    if (line.startsWith("data:")) {
                        dataLines.add(line.substring(5).trimStart())
                    } else if (line.isEmpty() && dataLines.isNotEmpty()) {
                        val joined = dataLines.joinToString("\n").trim()
                        dataLines.clear()
                        if (joined.isNotEmpty() && joined != "[DONE]") {
                            try {
                                val events = acc.consume(JSONObject(joined))
                                events.forEach { emit(it) }
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
                if (dataLines.isNotEmpty()) {
                    val joined = dataLines.joinToString("\n").trim()
                    if (joined.isNotEmpty() && joined != "[DONE]") {
                        try {
                            acc.consume(JSONObject(joined)).forEach { emit(it) }
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        } catch (e: GeminiApiException) {
            throw e
        } catch (e: Exception) {
            if (cancelFlag.get() || !currentCoroutineContext().isActive) {
                emit(StreamEvent.Cancelled(acc.finalize(modelId, System.currentTimeMillis() - t0)))
                return@flow
            }
            usageTracker.recordError(modelId, 502)
            throw GeminiApiException("Network error: ${e.message}", 502)
        }

        if (acc.blockReason.isNotEmpty() && acc.text.isEmpty() && acc.thought.isEmpty()) {
            usageTracker.recordError(modelId, 400)
            val detail = if (acc.blockMessage.isNotEmpty()) " (${acc.blockMessage})" else ""
            throw GeminiApiException("Prompt blocked: ${acc.blockReason}$detail", 400)
        }
        val msg = acc.finalize(modelId, System.currentTimeMillis() - t0)
        msg.usage?.let { usageTracker.recordSuccess(modelId, it) }
        emit(StreamEvent.Done(msg))
    }.flowOn(Dispatchers.IO)
}
