package com.aipet.android.tts

import android.content.Context
import com.aipet.android.data.OpenAiTtsChannel
import com.aipet.android.monitor.AppLogger
import com.aipet.android.network.OpenAiEndpointKind
import com.aipet.android.network.UrlUtils
import kotlinx.coroutines.CancellationException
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
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OpenAiTtsRequestConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val voice: String,
    val speed: Float = 1.0f,
    val responseFormat: String = OpenAiTtsChannel.DEFAULT_FORMAT,
    val instructionsTemplate: String = "",
    val readTimeoutSec: Long = 120L
)

data class OpenAiTtsSynthesisResult(
    val audioFile: File,
    val elapsedSec: Double,
    val byteSize: Long,
    val droppedInstructionsOnRetry: Boolean = false
)

/**
 * OpenAI 兼容 /audio/speech 合成客户端：
 * - 复用 UrlUtils 智能补全与 # 原样直连规则；
 * - API Key 为空时不带 Authorization 头（兼容局域网免密 CosyVoice 3 API）；
 * - 读取超时 >= 120 秒（适配本地微调模型首次切换加载耗时）；
 * - instructions 模板支持 {emotion} 替换；遇 400/422 自动移除 instructions 重试一次并记 WARN 日志；
 * - 协程取消时立即取消底层 OkHttp Call 并清理残留临时文件。
 */
class OpenAiTtsClient(
    private val baseHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(135, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {

    companion object {
        const val TEMP_FILE_PREFIX = "aipet_tts_"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun resolveInstructions(template: String, emotion: String): String {
            val cleanTpl = template.trim()
            if (cleanTpl.isEmpty()) return ""
            val cleanEmotion = emotion.trim()
            return if (cleanTpl.contains("{emotion}")) {
                if (cleanEmotion.isEmpty()) "" else cleanTpl.replace("{emotion}", cleanEmotion).trim()
            } else {
                cleanTpl
            }
        }
    }

    suspend fun synthesizeToTempFile(
        context: Context,
        text: String,
        emotion: String,
        config: OpenAiTtsRequestConfig
    ): OpenAiTtsSynthesisResult = withContext(Dispatchers.IO) {
        val cleanText = text.trim()
        require(cleanText.isNotEmpty()) { "合成文本不能为空" }

        val ep = UrlUtils.normalizeOpenAiUrl(config.baseUrl, OpenAiEndpointKind.TTS)
        if (!ep.valid || ep.finalEndpoint.isBlank()) {
            throw IllegalArgumentException("TTS Base URL 格式无效：${ep.note.ifBlank { config.baseUrl }}")
        }

        val cleanModel = config.model.trim().ifEmpty { OpenAiTtsChannel.DEFAULT_MODEL }
        val cleanVoice = config.voice.trim().ifEmpty { OpenAiTtsChannel.DEFAULT_VOICE }
        val cleanFormat = config.responseFormat.trim().lowercase(Locale.ROOT).let {
            if (it in OpenAiTtsChannel.VALID_FORMATS) it else OpenAiTtsChannel.DEFAULT_FORMAT
        }
        val cleanSpeed = config.speed.coerceIn(0.5f, 2.0f)
        val resolvedInstructions = resolveInstructions(config.instructionsTemplate, emotion)

        val effectiveReadTimeout = config.readTimeoutSec.coerceIn(30L, 120L)
        val effectiveCallTimeout = (effectiveReadTimeout + 15L).coerceAtMost(135L)
        val client = baseHttpClient.newBuilder()
            .connectTimeout(20L, TimeUnit.SECONDS)
            .readTimeout(effectiveReadTimeout, TimeUnit.SECONDS)
            .writeTimeout(30L, TimeUnit.SECONDS)
            .callTimeout(effectiveCallTimeout, TimeUnit.SECONDS)
            .build()

        val payload = JSONObject().apply {
            put("model", cleanModel)
            put("input", cleanText)
            put("voice", cleanVoice)
            put("response_format", cleanFormat)
            put("speed", cleanSpeed.toDouble())
            if (resolvedInstructions.isNotEmpty()) {
                put("instructions", resolvedInstructions)
            }
        }

        val startNs = System.nanoTime()
        var droppedInstructions = false

        for (attempt in 0 until 2) {
            val reqBuilder = Request.Builder()
                .url(ep.finalEndpoint)
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))

            val cleanKey = config.apiKey.trim()
            if (cleanKey.isNotEmpty()) {
                reqBuilder.header("Authorization", "Bearer $cleanKey")
            }

            val call = client.newCall(reqBuilder.build())
            val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause != null) {
                    runCatching { call.cancel() }
                }
            }
            try {
                val response = call.awaitResponse()

                response.use { resp ->
                    if ((resp.code == 400 || resp.code == 422) && payload.has("instructions") && attempt == 0) {
                        val errSnippet = runCatching { resp.body?.string().orEmpty().trim().take(200) }.getOrDefault("")
                        payload.remove("instructions")
                        droppedInstructions = true
                        AppLogger.w(
                            "OpenAI TTS 接口返回 HTTP ${resp.code}，已自动去掉 instructions 参数重试一次" +
                                if (errSnippet.isNotEmpty()) "（原因：$errSnippet）" else ""
                        )
                        return@use
                    }

                    if (!resp.isSuccessful) {
                        val errText = runCatching { resp.body?.string().orEmpty().trim().take(320) }.getOrDefault("")
                        throw RuntimeException(
                            "OpenAI TTS 合成失败（HTTP ${resp.code}）[${ep.finalEndpoint}]：${errText.ifBlank { resp.message }}"
                        )
                    }

                    val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                    val body = resp.body ?: throw RuntimeException("OpenAI TTS 返回了空响应体")

                    if ("application/json" in contentType || "text/html" in contentType) {
                        val errPreview = runCatching { body.string().trim().take(240) }.getOrDefault("")
                        throw RuntimeException("OpenAI TTS 返回了非音频内容（$contentType）：$errPreview")
                    }

                    val ext = when {
                        "mpeg" in contentType || "mp3" in contentType -> "mp3"
                        "wav" in contentType -> "wav"
                        else -> cleanFormat
                    }
                    val tempFile = File(
                        context.cacheDir,
                        "$TEMP_FILE_PREFIX${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.$ext"
                    )

                    try {
                        var written = 0L
                        val jobContext = currentCoroutineContext()
                        body.byteStream().use { input ->
                            FileOutputStream(tempFile).use { output ->
                                val buffer = ByteArray(8192)
                                while (true) {
                                    jobContext.ensureActive()
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    output.write(buffer, 0, read)
                                    written += read
                                }
                                output.flush()
                            }
                        }

                        if (written <= 0L) {
                            tempFile.delete()
                            throw RuntimeException("OpenAI TTS 返回了 0 字节空音频文件")
                        }

                        val elapsedSec = (System.nanoTime() - startNs) / 1_000_000_000.0
                        return@withContext OpenAiTtsSynthesisResult(
                            audioFile = tempFile,
                            elapsedSec = elapsedSec,
                            byteSize = written,
                            droppedInstructionsOnRetry = droppedInstructions
                        )
                    } catch (e: CancellationException) {
                        tempFile.delete()
                        throw e
                    } catch (e: Exception) {
                        tempFile.delete()
                        throw e
                    }
                }
            } finally {
                cancelHandle?.dispose()
            }
        }

        throw RuntimeException("OpenAI TTS 降级重试后仍未成功返回音频")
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
