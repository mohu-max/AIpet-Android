package com.aipet.android.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

enum class OpenAiEndpointKind(val suffix: String) {
    CHAT("/chat/completions"),
    TTS("/audio/speech")
}

data class NormalizedEndpoint(
    val rawInput: String,
    val sdkBaseUrl: String,
    val finalEndpoint: String,
    val modelsUrl: String,
    val forceRaw: Boolean = false,
    val kind: OpenAiEndpointKind = OpenAiEndpointKind.CHAT,
    val valid: Boolean = true,
    val note: String = ""
)

data class ModelsFetchResult(
    val models: List<String>,
    val modelsUrl: String
)

data class VoicesFetchResult(
    val voices: List<String>,
    val sourceUrl: String,
    val usedFallback: Boolean = false,
    val note: String = ""
)

/**
 * Cherry Studio 风格 OpenAI 兼容接口 URL 智能归一化与模型列表拉取工具。
 * 供阶段 2A 大脑 VLM（/chat/completions）与阶段 2B OpenAI 兼容 TTS（/audio/speech）共用。
 */
object UrlUtils {

    const val CHAT_ENDPOINT_SUFFIX = "/chat/completions"
    const val TTS_ENDPOINT_SUFFIX = "/audio/speech"

    private val VERSION_OR_COMPAT_REGEX = Regex(
        """(?:/v\d+(?:alpha|beta)?(?:/openai)?|/openai|/compatible-mode(?:/v\d+)?)$""",
        RegexOption.IGNORE_CASE
    )

    private val VERSION_SEGMENT_REGEX = Regex(
        """^(.*?/v\d+(?:alpha|beta)?(?:/openai)?)(?:/.*)?$""",
        RegexOption.IGNORE_CASE
    )

    private val TTS_MODEL_PRIORITY_KEYWORDS = listOf(
        "tts", "speech", "cosy", "fish", "audio", "voice"
    )

    val OPENAI_STANDARD_VOICES = listOf(
        "alloy", "ash", "ballad", "coral", "echo",
        "fable", "nova", "onyx", "sage", "shimmer", "verse"
    )

    fun isLocalUrl(url: String): Boolean {
        return try {
            val host = URI(url).host?.lowercase().orEmpty()
            host == "127.0.0.1" || host == "localhost" || host == "0.0.0.0" || host == "::1" ||
                host.startsWith("192.168.") || host.startsWith("10.")
        } catch (_: Exception) {
            false
        }
    }

    private fun stripSuffixIgnoreCase(path: String, suffix: String): Pair<String, Boolean> {
        return if (path.endsWith(suffix, ignoreCase = true)) {
            path.substring(0, path.length - suffix.length) to true
        } else {
            path to false
        }
    }

    private fun buildOrigin(uri: URI): String {
        val scheme = uri.scheme.lowercase()
        val host = uri.host
        val port = uri.port
        return if (port != -1) "$scheme://$host:$port" else "$scheme://$host"
    }

    private fun deriveModelsUrlFromRaw(rawUrl: String): String {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return ""
        val origin = buildOrigin(uri)
        val path = (uri.rawPath ?: "").trimEnd('/')
        for (suffix in listOf(CHAT_ENDPOINT_SUFFIX, TTS_ENDPOINT_SUFFIX, "/completions", "/embeddings")) {
            val (stripped, matched) = stripSuffixIgnoreCase(path, suffix)
            if (matched) {
                return "$origin${stripped.trimEnd('/')}/models"
            }
        }
        val versionMatch = VERSION_SEGMENT_REGEX.find(path)
        val modelsPath = when {
            versionMatch != null -> "${versionMatch.groupValues[1].trimEnd('/')}/models"
            path.trimStart('/').contains('/') -> {
                val parent = path.substringBeforeLast('/')
                "${parent.trimEnd('/')}/models"
            }
            path.isNotEmpty() -> "$path/models"
            else -> "/v1/models"
        }
        return "$origin$modelsPath"
    }

    fun normalizeOpenAiUrl(
        rawUrl: String,
        kind: OpenAiEndpointKind = OpenAiEndpointKind.CHAT
    ): NormalizedEndpoint {
        val suffix = kind.suffix
        val cleaned = rawUrl.trim()

        if (cleaned.isEmpty()) {
            return NormalizedEndpoint(
                rawInput = rawUrl,
                sdkBaseUrl = "",
                finalEndpoint = "",
                modelsUrl = "",
                forceRaw = false,
                kind = kind,
                valid = false,
                note = "请输入 Base URL"
            )
        }

        // Cherry Studio `#` 原样直连防补全语法
        if (cleaned.endsWith("#")) {
            val exact = cleaned.dropLast(1).trim()
            if (exact.isEmpty()) {
                return NormalizedEndpoint(
                    rawInput = rawUrl,
                    sdkBaseUrl = "",
                    finalEndpoint = "",
                    modelsUrl = "",
                    forceRaw = true,
                    kind = kind,
                    valid = false,
                    note = "请输入有效的 URL（# 前不能为空）"
                )
            }
            val uri = runCatching { URI(exact) }.getOrNull()
            val scheme = uri?.scheme?.lowercase()
            if (uri == null || (scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) {
                return NormalizedEndpoint(
                    rawInput = rawUrl,
                    sdkBaseUrl = exact.trimEnd('/'),
                    finalEndpoint = exact,
                    modelsUrl = "",
                    forceRaw = true,
                    kind = kind,
                    valid = false,
                    note = "请以 http:// 或 https:// 开头"
                )
            }

            var sdkBase = exact.trimEnd('/')
            for (known in listOf(CHAT_ENDPOINT_SUFFIX, TTS_ENDPOINT_SUFFIX)) {
                if (sdkBase.endsWith(known, ignoreCase = true)) {
                    sdkBase = sdkBase.substring(0, sdkBase.length - known.length).trimEnd('/')
                    break
                }
            }
            return NormalizedEndpoint(
                rawInput = rawUrl,
                sdkBaseUrl = sdkBase,
                finalEndpoint = exact,
                modelsUrl = deriveModelsUrlFromRaw(exact),
                forceRaw = true,
                kind = kind,
                valid = true,
                note = "已启用 # 原样直连（不自动补全路径）"
            )
        }

        val noSlash = cleaned.trimEnd('/')
        val uri = runCatching { URI(noSlash) }.getOrNull()
        val scheme = uri?.scheme?.lowercase()
        if (uri == null || (scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) {
            return NormalizedEndpoint(
                rawInput = rawUrl,
                sdkBaseUrl = noSlash,
                finalEndpoint = "",
                modelsUrl = "",
                forceRaw = false,
                kind = kind,
                valid = false,
                note = "请以 http:// 或 https:// 开头"
            )
        }

        val origin = buildOrigin(uri)
        val path = (uri.rawPath ?: "").trimEnd('/')

        val (strippedRaw, hadExplicitSuffix) = stripSuffixIgnoreCase(path, suffix)
        val strippedPath = strippedRaw.trimEnd('/')

        val basePath = when {
            hadExplicitSuffix -> strippedPath
            strippedPath.isEmpty() -> "/v1"
            VERSION_OR_COMPAT_REGEX.containsMatchIn(strippedPath) -> strippedPath
            else -> "$strippedPath/v1"
        }

        val sdkBaseUrl = "$origin$basePath".trimEnd('/')
        val finalEndpoint = "$sdkBaseUrl$suffix"
        val modelsUrl = "$sdkBaseUrl/models"

        return NormalizedEndpoint(
            rawInput = rawUrl,
            sdkBaseUrl = sdkBaseUrl,
            finalEndpoint = finalEndpoint,
            modelsUrl = modelsUrl,
            forceRaw = false,
            kind = kind,
            valid = true,
            note = ""
        )
    }

    fun formatEndpointPreview(
        rawUrl: String,
        kind: OpenAiEndpointKind = OpenAiEndpointKind.CHAT,
        strings: com.aipet.android.ui.i18n.AppStrings = com.aipet.android.ui.i18n.AppI18n.current
    ): String {
        val ep = normalizeOpenAiUrl(rawUrl, kind)
        if (!ep.valid) {
            val localizedNote = when (ep.note) {
                "请输入 Base URL" -> strings.endpointEnterBaseUrl
                "请输入有效的 URL（# 前不能为空）" -> strings.endpointEnterValidBeforeHash
                "请以 http:// 或 https:// 开头" -> strings.endpointStartWithHttp
                else -> ep.note.ifBlank { strings.endpointInvalid }
            }
            return "${strings.endpointPrefix}$localizedNote"
        }
        return if (ep.forceRaw) {
            "${strings.endpointPrefix}${ep.finalEndpoint}${strings.endpointRawSuffix}"
        } else {
            "${strings.endpointPrefix}${ep.finalEndpoint}"
        }
    }

    fun sortModelIds(
        modelIds: List<String>,
        kind: OpenAiEndpointKind = OpenAiEndpointKind.CHAT
    ): List<String> {
        val unique = modelIds
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        return if (kind == OpenAiEndpointKind.TTS) {
            unique.sortedWith(
                compareBy<String> { name ->
                    val low = name.lowercase()
                    if (TTS_MODEL_PRIORITY_KEYWORDS.any { it in low }) 0 else 1
                }.thenBy { it.lowercase() }
            )
        } else {
            unique.sortedBy { it.lowercase() }
        }
    }

    private fun extractModelIds(rawJson: String): List<String> {
        val trimmed = rawJson.trim()
        val array: JSONArray? = when {
            trimmed.startsWith("{") -> {
                val obj = JSONObject(trimmed)
                obj.optJSONArray("data") ?: obj.optJSONArray("models")
            }
            trimmed.startsWith("[") -> JSONArray(trimmed)
            else -> null
        }

        if (array == null) return emptyList()

        val result = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            val item = array.opt(i)
            when (item) {
                is String -> if (item.isNotBlank()) result.add(item.trim())
                is JSONObject -> {
                    val id = item.optString("id").takeIf { it.isNotBlank() }
                        ?: item.optString("name").takeIf { it.isNotBlank() }
                        ?: item.optString("model").takeIf { it.isNotBlank() }
                    if (!id.isNullOrBlank()) result.add(id.trim())
                }
            }
        }
        return result
    }

    suspend fun fetchOpenAiModels(
        baseUrl: String,
        apiKey: String = "",
        kind: OpenAiEndpointKind = OpenAiEndpointKind.CHAT,
        timeoutSec: Long = 15L,
        client: OkHttpClient? = null
    ): ModelsFetchResult = withContext(Dispatchers.IO) {
        val ep = normalizeOpenAiUrl(baseUrl, kind)
        if (!ep.valid || ep.modelsUrl.isBlank()) {
            throw IllegalArgumentException("Base URL 无效：${ep.note.ifBlank { baseUrl }}")
        }

        val httpClient = (client ?: OkHttpClient()).newBuilder()
            .connectTimeout(timeoutSec, TimeUnit.SECONDS)
            .readTimeout(timeoutSec, TimeUnit.SECONDS)
            .writeTimeout(timeoutSec, TimeUnit.SECONDS)
            .callTimeout(timeoutSec + 10L, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        val reqBuilder = Request.Builder()
            .url(ep.modelsUrl)
            .header("Accept", "application/json")
            .get()

        val cleanKey = apiKey.trim()
        if (cleanKey.isNotEmpty()) {
            reqBuilder.header("Authorization", "Bearer $cleanKey")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val detail = bodyStr.trim().take(240)
                throw RuntimeException(
                    "获取模型列表失败（HTTP ${resp.code}）[${ep.modelsUrl}]：${detail.ifBlank { resp.message }}"
                )
            }
            val ids = try {
                extractModelIds(bodyStr)
            } catch (e: Exception) {
                throw RuntimeException("模型列表返回了非合法 JSON [${ep.modelsUrl}]：${e.localizedMessage}")
            }
            if (ids.isEmpty()) {
                throw RuntimeException("接口 [${ep.modelsUrl}] 返回成功，但未解析到任何模型 ID。")
            }
            ModelsFetchResult(
                models = sortModelIds(ids, kind),
                modelsUrl = ep.modelsUrl
            )
        }
    }

    private fun extractVoiceIds(rawJson: String): List<String> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return emptyList()

        val candidates = mutableListOf<String>()

        fun parseArray(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val item = arr.opt(i)
                when (item) {
                    is String -> if (item.isNotBlank()) candidates.add(item.trim())
                    is JSONObject -> {
                        val id = listOf("id", "voice_id", "voice", "name", "speaker", "uri", "key")
                            .firstNotNullOfOrNull { key ->
                                item.optString(key, "").takeIf { it.isNotBlank() }
                            }
                        if (!id.isNullOrBlank()) candidates.add(id.trim())
                    }
                }
            }
        }

        when {
            trimmed.startsWith("[") -> parseArray(JSONArray(trimmed))
            trimmed.startsWith("{") -> {
                val obj = JSONObject(trimmed)
                val directKeys = listOf("voices", "data", "items", "list", "speakers", "results", "result")
                for (k in directKeys) {
                    val v = obj.opt(k)
                    when (v) {
                        is JSONArray -> parseArray(v)
                        is JSONObject -> {
                            for (subKey in listOf("voices", "items", "list", "speakers", "data")) {
                                parseArray(v.optJSONArray(subKey))
                            }
                        }
                    }
                    if (candidates.isNotEmpty()) break
                }
            }
        }

        return candidates.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    /**
     * 多路径智能探测 TTS 音色列表：
     * 依次尝试 {base}/audio/voices -> {base}/voices -> {base}/audio/voice/list；
     * 若均返回 404/405/501（如 OpenAI 官方或常规中转站），不抛错，自动回退为 OpenAI 通用音色列表。
     */
    suspend fun fetchOpenAiVoices(
        baseUrl: String,
        apiKey: String = "",
        timeoutSec: Long = 15L,
        client: OkHttpClient? = null
    ): VoicesFetchResult = withContext(Dispatchers.IO) {
        val ep = normalizeOpenAiUrl(baseUrl, OpenAiEndpointKind.TTS)
        if (!ep.valid || ep.sdkBaseUrl.isBlank()) {
            throw IllegalArgumentException("Base URL 无效：${ep.note.ifBlank { baseUrl }}")
        }

        val httpClient = (client ?: OkHttpClient()).newBuilder()
            .connectTimeout(timeoutSec, TimeUnit.SECONDS)
            .readTimeout(timeoutSec, TimeUnit.SECONDS)
            .writeTimeout(timeoutSec, TimeUnit.SECONDS)
            .callTimeout(timeoutSec + 10L, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        val cleanBase = ep.sdkBaseUrl.trimEnd('/')
        val probeUrls = listOf(
            "$cleanBase/audio/voices",
            "$cleanBase/voices",
            "$cleanBase/audio/voice/list"
        )

        val cleanKey = apiKey.trim()
        var allNotFound = true
        var lastHttpError: String? = null

        for (url in probeUrls) {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .get()
            if (cleanKey.isNotEmpty()) {
                reqBuilder.header("Authorization", "Bearer $cleanKey")
            }

            try {
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        val voices = runCatching { extractVoiceIds(bodyStr) }.getOrDefault(emptyList())
                        if (voices.isNotEmpty()) {
                            return@withContext VoicesFetchResult(
                                voices = voices,
                                sourceUrl = url,
                                usedFallback = false,
                                note = "已探测到 ${voices.size} 个可用音色"
                            )
                        }
                        // 200 OK but empty/non-list -> continue probing next path
                    } else if (resp.code == 404 || resp.code == 405 || resp.code == 501) {
                        // Expected on OpenAI official / standard relays -> keep probing
                    } else {
                        allNotFound = false
                        val detail = bodyStr.trim().take(180)
                        lastHttpError = "HTTP ${resp.code} [$url]：${detail.ifBlank { resp.message }}"
                    }
                }
            } catch (e: Exception) {
                throw RuntimeException("探测音色列表网络异常 [$url]：${e.localizedMessage ?: e.javaClass.simpleName}")
            }
        }

        if (allNotFound) {
            return@withContext VoicesFetchResult(
                voices = OPENAI_STANDARD_VOICES,
                sourceUrl = cleanBase,
                usedFallback = true,
                note = "未探测到自定义音色接口，已自动填入 OpenAI 通用音色（也支持手动输入）"
            )
        }

        throw RuntimeException("获取音色失败：${lastHttpError ?: "服务端返回异常状态"}")
    }
}
