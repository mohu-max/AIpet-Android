package com.aipet.android.brain

import com.aipet.android.data.BrainChannel
import com.aipet.android.data.BrainDefaults
import com.aipet.android.data.MemoryEntry
import com.aipet.android.monitor.AppLogger
import com.aipet.android.monitor.TokenUsage
import com.aipet.android.network.OpenAiEndpointKind
import com.aipet.android.network.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class BrainResult(
    val text: String,
    val emotion: String,
    val action: String,
    val rawResponse: String,
    val elapsedSec: Double,
    val usedFallback: Boolean = false,
    val finishReason: String = "",
    val reasoningChars: Int = 0,
    val warnings: List<String> = emptyList(),
    val usage: TokenUsage = TokenUsage()
)

class BrainClient(
    private val baseHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {

    companion object {
        val VALID_ACTIONS = setOf("talk", "happy", "tease", "shock")
        private const val DEFAULT_MAX_TOKENS_FAST = 1024
        private const val DEFAULT_MAX_TOKENS_THINKING = 8192
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val THINK_TAG_REGEX = Regex("""<think>[\s\S]*?</think>""", RegexOption.IGNORE_CASE)
        private val CODE_FENCE_REGEX = Regex("""```(?:json)?\s*([\s\S]*?)```""", RegexOption.IGNORE_CASE)
        private val TEXT_FIELD_RESCUE_REGEX = Regex(""""text"\s*:\s*"([^"]+)"""")

        fun hasFormatInstructions(systemPrompt: String, formatPromptText: String = ""): Boolean {
            val base = systemPrompt.trim()
            if (base.isEmpty()) return false
            val fmt = formatPromptText.trim()
            if (fmt.isNotEmpty() && base.contains(fmt)) return true
            if (base.contains("【输出格式要求】") || base.contains("【重要输出约束】")) return true
            if (base.contains("\"text\"") && base.contains("\"action\"")) return true
            return false
        }

        fun assembleSystemPrompt(
            systemPrompt: String,
            appendFormatPrompt: Boolean = true,
            formatPromptText: String = ""
        ): String {
            val base = systemPrompt.trim()
            if (!appendFormatPrompt) return base

            val fmt = formatPromptText.trim().ifEmpty { BrainDefaults.DEFAULT_FORMAT_PROMPT }
            if (hasFormatInstructions(base, fmt)) return base
            return if (base.isNotEmpty()) "$base\n\n$fmt" else fmt
        }

        fun formatHistoryBlock(recentHistory: List<MemoryEntry>): String {
            val lines = mutableListOf<String>()
            recentHistory.forEach { entry ->
                if (entry.assistantText.isNotBlank()) {
                    lines.add(entry.formatLine(lines.size + 1))
                }
            }
            return lines.joinToString("\n")
        }

        /**
         * 生成精确到分钟含星期的当前本地时间戳，如 `[当前时间: 2026-12-21 17:46 周一]`。
         * 仅附在最新一条 user 消息末尾，绝不写入 System Prompt 或历史记忆，以最大化前缀缓存命中率。
         */
        fun formatCurrentLocalTimestamp(nowMillis: Long = System.currentTimeMillis()): String {
            val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
            val year = cal.get(Calendar.YEAR)
            val month = cal.get(Calendar.MONTH) + 1
            val day = cal.get(Calendar.DAY_OF_MONTH)
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            val minute = cal.get(Calendar.MINUTE)
            val weekday = when (cal.get(Calendar.DAY_OF_WEEK)) {
                Calendar.SUNDAY -> "周日"
                Calendar.MONDAY -> "周一"
                Calendar.TUESDAY -> "周二"
                Calendar.WEDNESDAY -> "周三"
                Calendar.THURSDAY -> "周四"
                Calendar.FRIDAY -> "周五"
                Calendar.SATURDAY -> "周六"
                else -> ""
            }
            return String.format(
                Locale.US,
                "[当前时间: %04d-%02d-%02d %02d:%02d %s]",
                year,
                month,
                day,
                hour,
                minute,
                weekday
            )
        }

        fun parseVlmResponse(
            rawResponse: String,
            elapsedSec: Double = 0.0,
            expectJson: Boolean = true
        ): BrainResult {
            val cleaned = THINK_TAG_REGEX.replace(rawResponse, "").trim()

            // When JSON mode is off and prompt did not ask for JSON, still support JSON if returned,
            // otherwise treat plain text cleanly with usedFallback = false.
            val obj = extractFirstJsonObject(cleaned)
            if (obj != null) {
                val textVal = listOf("text", "reply", "content", "message")
                    .firstNotNullOfOrNull { key ->
                        obj.optString(key, "").takeIf { it.isNotBlank() }
                    }
                if (!textVal.isNullOrBlank()) {
                    val emotionVal = obj.optString("emotion", "").trim()
                    val rawAction = obj.optString("action", "talk").trim().lowercase()
                    val actionVal = if (rawAction in VALID_ACTIONS) rawAction else "talk"
                    return BrainResult(
                        text = cleanSpokenText(textVal),
                        emotion = emotionVal,
                        action = actionVal,
                        rawResponse = rawResponse,
                        elapsedSec = elapsedSec,
                        usedFallback = false
                    )
                }
            }

            // Plain text / fallback path
            val rescued = if (expectJson) {
                TEXT_FIELD_RESCUE_REGEX.find(cleaned)?.groupValues?.getOrNull(1)
            } else {
                null
            }
            var spoken = cleanSpokenText(rescued ?: cleaned)
            if (spoken.isEmpty()) {
                spoken = "哎呀，刚刚走神了一下，屏幕上是啥好东西呀？"
            }
            if (spoken.length > 140) {
                spoken = spoken.take(140).trimEnd('，', ',', '、', ' ') + "……"
            }

            return BrainResult(
                text = spoken,
                emotion = "",
                action = "talk",
                rawResponse = rawResponse,
                elapsedSec = elapsedSec,
                usedFallback = expectJson
            )
        }

        private fun cleanSpokenText(text: String): String {
            var t = text.trim()
            t = t.replace(Regex("""^```[a-zA-Z]*\s*|\s*```$"""), "").trim()
            t = t.replace(Regex("""\s+"""), " ")
            if (t.length >= 2 && ((t.startsWith("\"") && t.endsWith("\"")) ||
                    (t.startsWith("“") && t.endsWith("”")))
            ) {
                t = t.substring(1, t.length - 1).trim()
            }
            return t
        }

        private fun extractFirstJsonObject(text: String): JSONObject? {
            if (text.isEmpty()) return null

            // 1. Direct JSON object
            if (text.startsWith("{")) {
                runCatching { return JSONObject(text) }
            }

            // 2. Code fence blocks
            for (match in CODE_FENCE_REGEX.findAll(text)) {
                val block = match.groupValues[1].trim()
                if (block.startsWith("{")) {
                    runCatching { return JSONObject(block) }
                }
            }

            // 3. Balanced brace scan
            var start = text.indexOf('{')
            while (start != -1) {
                var depth = 0
                var inStr = false
                var escape = false
                for (i in start until text.length) {
                    val ch = text[i]
                    if (inStr) {
                        if (escape) {
                            escape = false
                        } else if (ch == '\\') {
                            escape = true
                        } else if (ch == '"') {
                            inStr = false
                        }
                    } else {
                        when (ch) {
                            '"' -> inStr = true
                            '{' -> depth++
                            '}' -> {
                                depth--
                                if (depth == 0) {
                                    val candidate = text.substring(start, i + 1)
                                    val parsed = runCatching { JSONObject(candidate) }.getOrNull()
                                    if (parsed != null) return parsed
                                    break
                                }
                            }
                        }
                    }
                }
                start = text.indexOf('{', start + 1)
            }
            return null
        }

        private fun shouldDropOptionalParam(
            errText: String,
            hasThinking: Boolean,
            hasEffort: Boolean
        ): String? {
            val low = errText.lowercase()
            if (hasEffort && ("reasoning_effort" in low || "reasoning" in low)) {
                return "reasoning_effort"
            }
            if (hasThinking && (
                    "thinking" in low ||
                        "unknown field" in low ||
                        "unrecognized" in low ||
                        "not allowed" in low ||
                        "invalid parameter" in low ||
                        "additional properties" in low ||
                        "extra inputs" in low
                    )
            ) {
                return "thinking"
            }
            return null
        }
    }

    suspend fun analyzeScreen(
        imageBase64: String,
        systemPrompt: String,
        recentHistory: List<MemoryEntry>,
        baseUrl: String,
        apiKey: String,
        model: String,
        temperature: Float = 0.85f,
        disableThinking: Boolean = true,
        reasoningEffort: String = "low",
        timeoutSec: Int = BrainChannel.DEFAULT_TIMEOUT_SEC,
        appendFormatPrompt: Boolean = true,
        formatPromptText: String = ""
    ): BrainResult {
        val sysText = assembleSystemPrompt(
            systemPrompt = systemPrompt,
            appendFormatPrompt = appendFormatPrompt,
            formatPromptText = formatPromptText
        )
        // Strict decoupling: when appendFormatPrompt is OFF, do NOT inject any JSON user hint
        val expectJson = appendFormatPrompt || hasFormatInstructions(systemPrompt, formatPromptText)

        val userInstruction = buildString {
            append("这是用户当前的手机屏幕截图，请结合画面里的具体内容，用你的口吻简短吐槽或搭话一句")
            if (appendFormatPrompt) {
                append("（严格返回 JSON）")
            }
            append("。")

            val histBlock = formatHistoryBlock(recentHistory)
            if (histBlock.isNotEmpty()) {
                append("\n\n【最近交互记忆（按时间顺序，请保持连贯，绝不要重复说过的话或同一个梗）】\n")
                append(histBlock)
            }

            // Append current local timestamp ONLY at the tail of the latest user message (preserves prefix cache)
            append("\n\n")
            append(formatCurrentLocalTimestamp())
        }

        val messages = JSONArray().apply {
            if (sysText.isNotEmpty()) {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", sysText)
                })
            }
            put(JSONObject().apply {
                put("role", "user")
                put("content", JSONArray().apply {
                    put(JSONObject().apply {
                        put("type", "text")
                        put("text", userInstruction)
                    })
                    put(JSONObject().apply {
                        put("type", "image_url")
                        put("image_url", JSONObject().apply {
                            put("url", "data:image/jpeg;base64,$imageBase64")
                        })
                    })
                })
            })
        }

        return invokeChatApi(
            messages = messages,
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            temperature = temperature,
            disableThinking = disableThinking,
            reasoningEffort = reasoningEffort,
            timeoutSec = timeoutSec,
            expectJson = expectJson
        )
    }

    suspend fun chatWithUser(
        userText: String,
        imageBase64: String?,
        systemPrompt: String,
        recentHistory: List<MemoryEntry>,
        baseUrl: String,
        apiKey: String,
        model: String,
        temperature: Float = 0.85f,
        disableThinking: Boolean = true,
        reasoningEffort: String = "low",
        timeoutSec: Int = BrainChannel.DEFAULT_TIMEOUT_SEC,
        appendFormatPrompt: Boolean = true,
        formatPromptText: String = ""
    ): BrainResult {
        val cleanUser = userText.trim()
        require(cleanUser.isNotEmpty()) { "用户输入内容不能为空" }

        val sysText = assembleSystemPrompt(
            systemPrompt = systemPrompt,
            appendFormatPrompt = appendFormatPrompt,
            formatPromptText = formatPromptText
        )
        val expectJson = appendFormatPrompt || hasFormatInstructions(systemPrompt, formatPromptText)
        val histBlock = formatHistoryBlock(recentHistory)

        val parts = mutableListOf<String>()
        if (histBlock.isNotEmpty()) {
            parts.add("【最近交互记忆（按时间顺序，请紧扣上下文接梗，保持连贯）】\n$histBlock")
        }

        val tailHint = if (appendFormatPrompt) "（简短口语 1~2 句，严格返回 JSON）" else ""
        if (!imageBase64.isNullOrBlank()) {
            parts.add(
                "【用户刚刚主动对你说话（并附带了当前手机屏幕截图）】\n" +
                    "用户说：$cleanUser\n\n" +
                    "请直接回应用户的话，并结合屏幕画面和最近聊天记录自然接腔$tailHint。"
            )
        } else {
            parts.add(
                "【用户刚刚主动对你说话（纯文本，未附带截图）】\n" +
                    "用户说：$cleanUser\n\n" +
                    "请结合最近聊天记录自然直接地回应用户$tailHint。"
            )
        }
        // Append current local timestamp ONLY at the tail of the latest user message (preserves prefix cache)
        parts.add(formatCurrentLocalTimestamp())

        val userPromptText = parts.joinToString("\n\n")
        val messages = JSONArray().apply {
            if (sysText.isNotEmpty()) {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", sysText)
                })
            }
            put(JSONObject().apply {
                put("role", "user")
                if (!imageBase64.isNullOrBlank()) {
                    put("content", JSONArray().apply {
                        put(JSONObject().apply {
                            put("type", "text")
                            put("text", userPromptText)
                        })
                        put(JSONObject().apply {
                            put("type", "image_url")
                            put("image_url", JSONObject().apply {
                                put("url", "data:image/jpeg;base64,$imageBase64")
                            })
                        })
                    })
                } else {
                    put("content", userPromptText)
                }
            })
        }

        return invokeChatApi(
            messages = messages,
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            temperature = temperature,
            disableThinking = disableThinking,
            reasoningEffort = reasoningEffort,
            timeoutSec = timeoutSec,
            expectJson = expectJson
        )
    }

    private suspend fun invokeChatApi(
        messages: JSONArray,
        baseUrl: String,
        apiKey: String,
        model: String,
        temperature: Float,
        disableThinking: Boolean,
        reasoningEffort: String,
        timeoutSec: Int,
        expectJson: Boolean
    ): BrainResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanUrl = baseUrl.trim()
        val cleanModel = model.trim()

        if (cleanKey.isEmpty()) {
            throw IllegalArgumentException("尚未配置大脑 VLM 的 API Key，请先在「大脑」页面填写。")
        }
        if (cleanUrl.isEmpty()) {
            throw IllegalArgumentException("尚未配置大脑 VLM 的 Base URL。")
        }
        if (cleanModel.isEmpty()) {
            throw IllegalArgumentException("尚未配置大脑 VLM 的模型名称。")
        }

        val ep = UrlUtils.normalizeOpenAiUrl(cleanUrl, OpenAiEndpointKind.CHAT)
        if (!ep.valid || ep.finalEndpoint.isBlank()) {
            throw IllegalArgumentException("Base URL 格式无效：${ep.note.ifBlank { cleanUrl }}")
        }

        val effort = reasoningEffort.trim().lowercase().let {
            if (it in BrainChannel.VALID_REASONING_EFFORTS) it else "low"
        }

        val effectiveMaxTokens = if (disableThinking) DEFAULT_MAX_TOKENS_FAST else DEFAULT_MAX_TOKENS_THINKING
        val effectiveReadTimeoutSec = timeoutSec.toLong().coerceIn(
            BrainChannel.MIN_TIMEOUT_SEC.toLong(),
            BrainChannel.MAX_TIMEOUT_SEC.toLong()
        )
        val effectiveCallTimeoutSec = effectiveReadTimeoutSec + 20L

        val client = baseHttpClient.newBuilder()
            .connectTimeout(20L, TimeUnit.SECONDS)
            .readTimeout(effectiveReadTimeoutSec, TimeUnit.SECONDS)
            .writeTimeout(30L, TimeUnit.SECONDS)
            .callTimeout(effectiveCallTimeoutSec, TimeUnit.SECONDS)
            .build()

        val payload = JSONObject().apply {
            put("model", cleanModel)
            put("messages", messages)
            put("temperature", temperature.toDouble())
            put("max_tokens", effectiveMaxTokens)
            if (disableThinking) {
                put("thinking", JSONObject().put("type", "disabled"))
            } else {
                put("reasoning_effort", effort)
            }
        }

        val warnings = mutableListOf<String>()
        val startNs = System.nanoTime()
        var responseJson: JSONObject? = null

        for (attempt in 0 until 3) {
            currentCoroutineContext().ensureActive()
            val request = Request.Builder()
                .url(ep.finalEndpoint)
                .header("Authorization", "Bearer $cleanKey")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val call = client.newCall(request)
            val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause != null) {
                    runCatching { call.cancel() }
                }
            }
            try {
                call.awaitResponse().use { resp ->
                    val respBody = resp.body?.string().orEmpty()
                    if (resp.code == 400) {
                        val dropField = shouldDropOptionalParam(
                            errText = respBody,
                            hasThinking = payload.has("thinking"),
                            hasEffort = payload.has("reasoning_effort")
                        )
                        if (dropField == "reasoning_effort") {
                            payload.remove("reasoning_effort")
                            val warn = "目标接口不支持 reasoning_effort 参数，已自动降级重试。"
                            warnings.add(warn)
                            AppLogger.w("VLM $warn")
                            return@use
                        }
                        if (dropField == "thinking") {
                            payload.remove("thinking")
                            val warn = "目标接口不支持 thinking 参数，已自动降级重试。"
                            warnings.add(warn)
                            AppLogger.w("VLM $warn")
                            return@use
                        }
                    }

                    if (!resp.isSuccessful) {
                        val detail = respBody.trim().take(360)
                        throw RuntimeException(
                            "VLM 请求失败（HTTP ${resp.code}）[${ep.finalEndpoint}]：${detail.ifBlank { resp.message }}"
                        )
                    }

                    responseJson = try {
                        JSONObject(respBody)
                    } catch (e: Exception) {
                        throw RuntimeException("VLM 返回了非 JSON 响应：${e.localizedMessage}")
                    }
                }
            } finally {
                cancelHandle?.dispose()
            }
            if (responseJson != null) break
        }

        val finalObj = responseJson
            ?: throw RuntimeException("VLM 请求降级重试后仍未获得有效响应。")

        val elapsedSec = (System.nanoTime() - startNs) / 1_000_000_000.0
        val (rawContent, finishReason, reasoningChars) = extractContentAndMeta(finalObj)
        val usage = extractTokenUsage(finalObj)

        parseVlmResponse(
            rawResponse = rawContent,
            elapsedSec = elapsedSec,
            expectJson = expectJson
        ).copy(
            finishReason = finishReason,
            reasoningChars = reasoningChars,
            warnings = warnings,
            usage = usage
        )
    }

    private fun extractTokenUsage(root: JSONObject): TokenUsage {
        val u = root.optJSONObject("usage") ?: return TokenUsage()
        val promptTokens = u.optLong("prompt_tokens", 0L).coerceAtLeast(0L)
        val completionTokens = u.optLong("completion_tokens", 0L).coerceAtLeast(0L)
        val rawTotal = u.optLong("total_tokens", 0L).coerceAtLeast(0L)
        val totalTokens = if (rawTotal > 0L) rawTotal else (promptTokens + completionTokens)

        val cacheHitTokens = when {
            u.has("prompt_cache_hit_tokens") -> u.optLong("prompt_cache_hit_tokens", 0L)
            u.optJSONObject("prompt_tokens_details")?.has("cached_tokens") == true ->
                u.optJSONObject("prompt_tokens_details")!!.optLong("cached_tokens", 0L)
            u.has("cached_tokens") -> u.optLong("cached_tokens", 0L)
            else -> 0L
        }.coerceAtLeast(0L)

        val reasoningTokens = when {
            u.optJSONObject("completion_tokens_details")?.has("reasoning_tokens") == true ->
                u.optJSONObject("completion_tokens_details")!!.optLong("reasoning_tokens", 0L)
            u.has("reasoning_tokens") -> u.optLong("reasoning_tokens", 0L)
            else -> 0L
        }.coerceAtLeast(0L)

        return TokenUsage(
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            totalTokens = totalTokens,
            cacheHitTokens = cacheHitTokens,
            reasoningTokens = reasoningTokens
        )
    }

    private fun extractContentAndMeta(root: JSONObject): Triple<String, String, Int> {
        var rawContent = ""
        var finishReason = ""
        var reasoningChars = 0

        val choices = root.optJSONArray("choices")
        if (choices != null && choices.length() > 0) {
            val choice = choices.optJSONObject(0)
            if (choice != null) {
                finishReason = choice.optString("finish_reason", "")
                val msg = choice.optJSONObject("message")
                if (msg != null) {
                    val contentAny = msg.opt("content")
                    rawContent = when (contentAny) {
                        is String -> contentAny
                        is JSONArray -> buildString {
                            for (i in 0 until contentAny.length()) {
                                val part = contentAny.opt(i)
                                if (part is JSONObject) {
                                    append(part.optString("text", ""))
                                } else if (part is String) {
                                    append(part)
                                }
                            }
                        }
                        else -> ""
                    }
                    val rc = msg.optString("reasoning_content", "")
                    if (rc.isNotEmpty()) {
                        reasoningChars = rc.length
                    }
                }
            }
        }
        return Triple(rawContent, finishReason, reasoningChars)
    }

    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation {
            runCatching { cancel() }
        }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    cont.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) {
                    cont.resume(response)
                } else {
                    response.close()
                }
            }
        })
    }
}
