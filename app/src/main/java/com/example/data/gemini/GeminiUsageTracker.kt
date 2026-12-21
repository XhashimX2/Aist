package com.example.data.gemini

import android.content.Context
import com.example.data.model.GeminiModelSpec
import com.example.data.model.ModelUsageRow
import com.example.data.model.ThinkingModeSpec
import com.example.data.model.TurnUsage
import com.example.data.model.UsageSnapshot
import com.example.data.model.UsageTotals
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

object GeminiCatalog {
    const val DEFAULT_MODEL = "gemini-3.5-flash-lite"

    val FREE_MODELS: List<GeminiModelSpec> = listOf(
        GeminiModelSpec("gemini-3.5-flash-lite", "Gemini 3.5 Flash Lite", 15, 250000, 500, "Default daily driver"),
        GeminiModelSpec("gemini-3.1-flash-lite", "Gemini 3.1 Flash Lite", 15, 250000, 500, "High daily quota"),
        GeminiModelSpec("gemini-helium", "Gemini Helium", 5, 250000, 20, "Gemini 4 balanced"),
        GeminiModelSpec("gemini-4-hydrogen", "Gemini 4 Hydrogen", 5, 250000, 20, "Gemini 4"),
        GeminiModelSpec("gemini-3.8-flash", "Gemini 3.8 Flash", 5, 250000, 20, "Strong flash model"),
        GeminiModelSpec("gemini-3.6-flash", "Gemini 3.6 Flash", 5, 250000, 20, "Balanced flash model"),
        GeminiModelSpec("gemini-3-flash-preview", "Gemini 3 Flash Preview", 5, 250000, 20, "Preview flash model"),
        GeminiModelSpec("gemini-2.5-flash-lite", "Gemini 2.5 Flash Lite", 10, 250000, 20, "Legacy restricted")
    )

    val THINKING_MODES: List<ThinkingModeSpec> = listOf(
        ThinkingModeSpec("default", "Default"),
        ThinkingModeSpec("off", "Off (Budget 0)"),
        ThinkingModeSpec("minimal", "Minimal"),
        ThinkingModeSpec("low", "Low"),
        ThinkingModeSpec("medium", "Medium"),
        ThinkingModeSpec("high", "High"),
        ThinkingModeSpec("extra_high", "Extra High (Exp)"),
        ThinkingModeSpec("budget", "Custom Budget")
    )
}

class GeminiUsageTracker(context: Context) {
    private val usageFile = File(context.applicationContext.filesDir, "api_usage.json")
    private val lock = Any()
    private val pacificTz = TimeZone.getTimeZone("America/Los_Angeles")
    private val utcTz = TimeZone.getTimeZone("UTC")

    private var data: JSONObject = loadLocked()
    private val _snapshot = MutableStateFlow(buildSnapshotLocked())
    val snapshot: StateFlow<UsageSnapshot> = _snapshot.asStateFlow()

    private fun pacificResetInfo(): Triple<String, String, Long> {
        val nowMs = System.currentTimeMillis()
        val cal = Calendar.getInstance(pacificTz).apply { timeInMillis = nowMs }
        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = pacificTz }
        val dayKey = dayFmt.format(cal.time)

        val nextMidnight = Calendar.getInstance(pacificTz).apply {
            timeInMillis = nowMs
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val secsToReset = ((nextMidnight.timeInMillis - nowMs) / 1000L).coerceAtLeast(0L)
        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = utcTz }
        val nextResetIso = isoFmt.format(nextMidnight.time)
        return Triple(dayKey, nextResetIso, secsToReset)
    }

    private fun emptyTotalsJson(): JSONObject = JSONObject()
        .put("requests", 0)
        .put("errors", 0)
        .put("errors_429", 0)
        .put("input_tokens", 0)
        .put("output_tokens", 0)
        .put("thought_tokens", 0)
        .put("total_tokens", 0)
        .put("cached_tokens", 0)

    private fun emptyModelJson(): JSONObject = emptyTotalsJson()
        .put("last_request_at", 0.0)
        .put("minute_events", JSONArray())

    private fun emptyStateJson(dayKey: String): JSONObject = JSONObject()
        .put("day_key", dayKey)
        .put("totals", emptyTotalsJson())
        .put("models", JSONObject())
        .put("history", JSONObject())

    private fun loadLocked(): JSONObject {
        val (dayKey, _, _) = pacificResetInfo()
        if (usageFile.exists()) {
            try {
                val obj = JSONObject(usageFile.readText(Charsets.UTF_8))
                if (!obj.has("day_key")) obj.put("day_key", dayKey)
                if (!obj.has("totals")) obj.put("totals", emptyTotalsJson())
                if (!obj.has("models")) obj.put("models", JSONObject())
                if (!obj.has("history")) obj.put("history", JSONObject())
                return obj
            } catch (_: Exception) {
                // fall back to fresh state
            }
        }
        return emptyStateJson(dayKey)
    }

    private fun saveLocked() {
        val tmp = File(usageFile.parentFile, "${usageFile.name}.tmp")
        tmp.writeText(data.toString(2), Charsets.UTF_8)
        if (usageFile.exists()) usageFile.delete()
        if (!tmp.renameTo(usageFile)) {
            tmp.copyTo(usageFile, overwrite = true)
            tmp.delete()
        }
    }

    private fun rolloverLocked() {
        val (todayKey, _, _) = pacificResetInfo()
        val prevKey = data.optString("day_key", "")
        if (prevKey != todayKey) {
            val prevTotals = data.optJSONObject("totals") ?: emptyTotalsJson()
            if (prevKey.isNotEmpty() && (prevTotals.optInt("requests", 0) > 0 || prevTotals.optInt("errors", 0) > 0)) {
                val history = data.optJSONObject("history") ?: JSONObject().also { data.put("history", it) }
                history.put(prevKey, JSONObject(prevTotals.toString()))
                val keys = mutableListOf<String>()
                val it = history.keys()
                while (it.hasNext()) keys.add(it.next())
                keys.sort()
                while (keys.size > 30) {
                    history.remove(keys.removeAt(0))
                }
            }
            data.put("day_key", todayKey)
            data.put("totals", emptyTotalsJson())
            data.put("models", JSONObject())
            saveLocked()
        }
    }

    private fun pruneMinuteEvents(events: JSONArray?, nowSec: Double): JSONArray {
        val out = JSONArray()
        if (events == null) return out
        val cutoff = nowSec - 60.0
        for (i in 0 until events.length()) {
            val pair = events.optJSONArray(i) ?: continue
            if (pair.length() >= 2) {
                val ts = pair.optDouble(0, 0.0)
                if (ts >= cutoff) {
                    out.put(JSONArray().put(ts).put(pair.optInt(1, 0)))
                }
            }
        }
        return out
    }

    fun recordSuccess(modelId: String, usage: TurnUsage) {
        synchronized(lock) {
            rolloverLocked()
            val nowSec = System.currentTimeMillis() / 1000.0
            val inTok = usage.promptTokenCount
            val outTok = usage.candidatesTokenCount
            val thTok = usage.thoughtsTokenCount
            val totTok = if (usage.totalTokenCount > 0) usage.totalTokenCount else (inTok + outTok + thTok)
            val cachedTok = usage.cachedContentTokenCount

            val totals = data.optJSONObject("totals") ?: emptyTotalsJson().also { data.put("totals", it) }
            totals.put("requests", totals.optInt("requests", 0) + 1)
            totals.put("input_tokens", totals.optInt("input_tokens", 0) + inTok)
            totals.put("output_tokens", totals.optInt("output_tokens", 0) + outTok)
            totals.put("thought_tokens", totals.optInt("thought_tokens", 0) + thTok)
            totals.put("total_tokens", totals.optInt("total_tokens", 0) + totTok)
            totals.put("cached_tokens", totals.optInt("cached_tokens", 0) + cachedTok)

            val models = data.optJSONObject("models") ?: JSONObject().also { data.put("models", it) }
            val m = models.optJSONObject(modelId) ?: emptyModelJson().also { models.put(modelId, it) }
            m.put("requests", m.optInt("requests", 0) + 1)
            m.put("input_tokens", m.optInt("input_tokens", 0) + inTok)
            m.put("output_tokens", m.optInt("output_tokens", 0) + outTok)
            m.put("thought_tokens", m.optInt("thought_tokens", 0) + thTok)
            m.put("total_tokens", m.optInt("total_tokens", 0) + totTok)
            m.put("cached_tokens", m.optInt("cached_tokens", 0) + cachedTok)
            m.put("last_request_at", nowSec)
            val pruned = pruneMinuteEvents(m.optJSONArray("minute_events"), nowSec)
            pruned.put(JSONArray().put(nowSec).put(inTok))
            m.put("minute_events", pruned)

            saveLocked()
            _snapshot.value = buildSnapshotLocked()
        }
    }

    fun recordError(modelId: String, statusCode: Int) {
        synchronized(lock) {
            rolloverLocked()
            val nowSec = System.currentTimeMillis() / 1000.0
            val is429 = statusCode == 429

            val totals = data.optJSONObject("totals") ?: emptyTotalsJson().also { data.put("totals", it) }
            totals.put("errors", totals.optInt("errors", 0) + 1)
            if (is429) totals.put("errors_429", totals.optInt("errors_429", 0) + 1)

            val models = data.optJSONObject("models") ?: JSONObject().also { data.put("models", it) }
            val m = models.optJSONObject(modelId) ?: emptyModelJson().also { models.put(modelId, it) }
            m.put("errors", m.optInt("errors", 0) + 1)
            if (is429) m.put("errors_429", m.optInt("errors_429", 0) + 1)
            m.put("last_request_at", nowSec)
            val pruned = pruneMinuteEvents(m.optJSONArray("minute_events"), nowSec)
            pruned.put(JSONArray().put(nowSec).put(0))
            m.put("minute_events", pruned)

            saveLocked()
            _snapshot.value = buildSnapshotLocked()
        }
    }

    fun resetToday(): UsageSnapshot {
        synchronized(lock) {
            val (dayKey, _, _) = pacificResetInfo()
            data.put("day_key", dayKey)
            data.put("totals", emptyTotalsJson())
            data.put("models", JSONObject())
            saveLocked()
            val snap = buildSnapshotLocked()
            _snapshot.value = snap
            return snap
        }
    }

    fun refreshSnapshot(): UsageSnapshot {
        synchronized(lock) {
            rolloverLocked()
            val snap = buildSnapshotLocked()
            _snapshot.value = snap
            return snap
        }
    }

    private fun buildSnapshotLocked(): UsageSnapshot {
        val nowSec = System.currentTimeMillis() / 1000.0
        val (dayKey, nextResetIso, secsToReset) = pacificResetInfo()
        val totalsObj = data.optJSONObject("totals") ?: emptyTotalsJson()
        val modelsObj = data.optJSONObject("models") ?: JSONObject()

        val rows = mutableListOf<ModelUsageRow>()
        val seen = mutableSetOf<String>()

        for (spec in GeminiCatalog.FREE_MODELS) {
            seen.add(spec.id)
            val st = modelsObj.optJSONObject(spec.id) ?: emptyModelJson()
            val events = pruneMinuteEvents(st.optJSONArray("minute_events"), nowSec)
            var tpmUsed = 0
            for (i in 0 until events.length()) {
                tpmUsed += events.optJSONArray(i)?.optInt(1, 0) ?: 0
            }
            rows.add(
                ModelUsageRow(
                    id = spec.id,
                    label = spec.label,
                    note = spec.note,
                    rpmLimit = spec.rpm,
                    tpmLimit = spec.tpm,
                    rpdLimit = spec.rpd,
                    rpmUsed = events.length(),
                    tpmUsed = tpmUsed,
                    rpdUsed = st.optInt("requests", 0),
                    errors = st.optInt("errors", 0),
                    errors429 = st.optInt("errors_429", 0),
                    inputTokens = st.optInt("input_tokens", 0),
                    outputTokens = st.optInt("output_tokens", 0),
                    thoughtTokens = st.optInt("thought_tokens", 0),
                    totalTokens = st.optInt("total_tokens", 0),
                    cachedTokens = st.optInt("cached_tokens", 0),
                    lastRequestAt = st.optDouble("last_request_at", 0.0)
                )
            )
        }

        val keys = modelsObj.keys()
        while (keys.hasNext()) {
            val mid = keys.next()
            if (mid in seen) continue
            val st = modelsObj.optJSONObject(mid) ?: continue
            val events = pruneMinuteEvents(st.optJSONArray("minute_events"), nowSec)
            var tpmUsed = 0
            for (i in 0 until events.length()) {
                tpmUsed += events.optJSONArray(i)?.optInt(1, 0) ?: 0
            }
            rows.add(
                ModelUsageRow(
                    id = mid,
                    label = mid,
                    note = "Custom model",
                    rpmLimit = 0,
                    tpmLimit = 0,
                    rpdLimit = 0,
                    rpmUsed = events.length(),
                    tpmUsed = tpmUsed,
                    rpdUsed = st.optInt("requests", 0),
                    errors = st.optInt("errors", 0),
                    errors429 = st.optInt("errors_429", 0),
                    inputTokens = st.optInt("input_tokens", 0),
                    outputTokens = st.optInt("output_tokens", 0),
                    thoughtTokens = st.optInt("thought_tokens", 0),
                    totalTokens = st.optInt("total_tokens", 0),
                    cachedTokens = st.optInt("cached_tokens", 0),
                    lastRequestAt = st.optDouble("last_request_at", 0.0)
                )
            )
        }

        return UsageSnapshot(
            dayKey = dayKey,
            nextResetIso = nextResetIso,
            secondsToReset = secsToReset,
            totals = UsageTotals(
                requests = totalsObj.optInt("requests", 0),
                errors = totalsObj.optInt("errors", 0),
                errors429 = totalsObj.optInt("errors_429", 0),
                inputTokens = totalsObj.optInt("input_tokens", 0),
                outputTokens = totalsObj.optInt("output_tokens", 0),
                thoughtTokens = totalsObj.optInt("thought_tokens", 0),
                totalTokens = totalsObj.optInt("total_tokens", 0),
                cachedTokens = totalsObj.optInt("cached_tokens", 0)
            ),
            models = rows
        )
    }
}
