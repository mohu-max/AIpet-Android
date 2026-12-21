package com.aipet.android.data

enum class TtsBackend(val id: String, val displayLabel: String) {
    SYSTEM("system", "系统原生离线"),
    OPENAI("openai", "OpenAI 兼容 API");

    companion object {
        fun fromId(raw: String?): TtsBackend {
            return entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: SYSTEM
        }
    }
}

data class OpenAiTtsChannel(
    val name: String,
    val baseUrl: String = DEFAULT_BASE_URL,
    val apiKey: String = "",
    val model: String = DEFAULT_MODEL,
    val voice: String = DEFAULT_VOICE,
    val speed: Float = 1.0f,
    val responseFormat: String = DEFAULT_FORMAT,
    val instructions: String = "",
    val timeoutSec: Int = DEFAULT_TIMEOUT_SEC
) {
    companion object {
        const val DEFAULT_CHANNEL_NAME = "默认语音渠道"
        const val DEFAULT_BASE_URL = "https://api.openai.com"
        const val DEFAULT_MODEL = "gpt-4o-mini-tts"
        const val DEFAULT_VOICE = "alloy"
        const val DEFAULT_FORMAT = "mp3"
        const val DEFAULT_TIMEOUT_SEC = 180
        const val MIN_TIMEOUT_SEC = 10
        const val MAX_TIMEOUT_SEC = 600
        val VALID_FORMATS = listOf("mp3", "wav")
    }
}

data class VoiceSettings(
    val ttsEnabled: Boolean = true,
    val backend: TtsBackend = TtsBackend.SYSTEM,
    val volume: Float = 1.0f,
    // System native offline TTS
    val systemEnginePackage: String = "",
    val systemVoiceName: String = "",
    val systemSpeechRate: Float = 1.0f,
    // OpenAI-compatible TTS channels & active fields
    val activeChannelName: String = OpenAiTtsChannel.DEFAULT_CHANNEL_NAME,
    val channels: List<OpenAiTtsChannel> = listOf(OpenAiTtsChannel(name = OpenAiTtsChannel.DEFAULT_CHANNEL_NAME)),
    val openAiBaseUrl: String = OpenAiTtsChannel.DEFAULT_BASE_URL,
    val openAiApiKey: String = "",
    val openAiModel: String = OpenAiTtsChannel.DEFAULT_MODEL,
    val openAiVoice: String = OpenAiTtsChannel.DEFAULT_VOICE,
    val openAiSpeed: Float = 1.0f,
    val openAiFormat: String = OpenAiTtsChannel.DEFAULT_FORMAT,
    val openAiInstructions: String = "",
    val openAiTimeoutSec: Int = OpenAiTtsChannel.DEFAULT_TIMEOUT_SEC,
    // Common test bar
    val testText: String = AppSettings.DEFAULT_TEST_TEXT,
    val testEmotion: String = ""
)
