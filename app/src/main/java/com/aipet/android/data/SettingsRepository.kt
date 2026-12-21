package com.aipet.android.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aipet.android.monitor.PersistedDailyTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "aipet_settings")

data class AppSettings(
    val isDarkTheme: Boolean = false,
    val language: String = "zh",
    val ttsEnginePackage: String = "",
    val ttsVoiceName: String = "",
    val ttsSpeechRate: Float = 1.0f,
    val ttsVolume: Float = 1.0f,
    val ttsTestText: String = DEFAULT_TEST_TEXT,
    val brain: BrainSettings = BrainSettings(),
    val voice: VoiceSettings = VoiceSettings(),
    val activeSkinId: String = "",
    val petScale: Float = 1.0f,
    val petPosXRatio: Float? = null,
    val petPosYRatio: Float? = null
) {
    companion object {
        const val DEFAULT_TEST_TEXT = "主人你好呀！我是 AIpet 桌宠，双击我可以随时呼叫我哦~"
        const val MIN_PET_SCALE = 0.5f
        const val MAX_PET_SCALE = 4.0f
    }
}

class SettingsRepository(private val context: Context) {

    @Volatile
    var cachedSettings: AppSettings? = null
        private set

    private object Keys {
        // Phase 1
        val IS_DARK_THEME = booleanPreferencesKey("is_dark_theme")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val TTS_ENGINE_PACKAGE = stringPreferencesKey("tts_engine_package")
        val TTS_VOICE_NAME = stringPreferencesKey("tts_voice_name")
        val TTS_SPEECH_RATE = floatPreferencesKey("tts_speech_rate")
        val TTS_VOLUME = floatPreferencesKey("tts_volume")
        val TTS_TEST_TEXT = stringPreferencesKey("tts_test_text")

        // Phase 2A - Brain & Personas
        val BRAIN_ACTIVE_CHANNEL = stringPreferencesKey("brain_active_channel")
        val BRAIN_CHANNELS_JSON = stringPreferencesKey("brain_channels_json")
        val BRAIN_BASE_URL = stringPreferencesKey("brain_base_url")
        val BRAIN_API_KEY = stringPreferencesKey("brain_api_key")
        val BRAIN_MODEL = stringPreferencesKey("brain_model")
        val BRAIN_TEMPERATURE = floatPreferencesKey("brain_temperature")
        val BRAIN_DISABLE_THINKING = booleanPreferencesKey("brain_disable_thinking")
        val BRAIN_REASONING_EFFORT = stringPreferencesKey("brain_reasoning_effort")

        val BRAIN_INTERVAL_SEC = intPreferencesKey("brain_interval_sec")
        val BRAIN_MAX_WIDTH = intPreferencesKey("brain_max_width")
        val BRAIN_JPEG_QUALITY = intPreferencesKey("brain_jpeg_quality")
        val BRAIN_DIFF_THRESHOLD = floatPreferencesKey("brain_diff_threshold")
        val BRAIN_MEMORY_SIZE = intPreferencesKey("brain_memory_size")
        val BRAIN_UNLIMITED_MEMORY = booleanPreferencesKey("brain_unlimited_memory")
        val BRAIN_TIMEOUT_SEC = intPreferencesKey("brain_timeout_sec")
        val BRAIN_MAX_CONSECUTIVE_ERRORS = intPreferencesKey("brain_max_consecutive_errors")

        val BRAIN_APPEND_FORMAT_PROMPT = booleanPreferencesKey("brain_append_format_prompt")
        val BRAIN_FORMAT_PROMPT_TEXT = stringPreferencesKey("brain_format_prompt_text")
        val ACTIVE_PRESET_NAME = stringPreferencesKey("active_preset_name")
        val PRESETS_JSON = stringPreferencesKey("presets_json")

        // Phase 2B - Voice (OpenAI TTS + global switches)
        val TTS_ENABLED = booleanPreferencesKey("tts_enabled")
        val TTS_BACKEND = stringPreferencesKey("tts_backend")
        val TTS_TEST_EMOTION = stringPreferencesKey("tts_test_emotion")
        val TTS_ACTIVE_CHANNEL = stringPreferencesKey("tts_active_channel")
        val TTS_CHANNELS_JSON = stringPreferencesKey("tts_channels_json")
        val TTS_OPENAI_BASE_URL = stringPreferencesKey("tts_openai_base_url")
        val TTS_OPENAI_API_KEY = stringPreferencesKey("tts_openai_api_key")
        val TTS_OPENAI_MODEL = stringPreferencesKey("tts_openai_model")
        val TTS_OPENAI_VOICE = stringPreferencesKey("tts_openai_voice")
        val TTS_OPENAI_SPEED = floatPreferencesKey("tts_openai_speed")
        val TTS_OPENAI_FORMAT = stringPreferencesKey("tts_openai_format")
        val TTS_OPENAI_INSTRUCTIONS = stringPreferencesKey("tts_openai_instructions")
        val TTS_OPENAI_TIMEOUT_SEC = intPreferencesKey("tts_openai_timeout_sec")

        // Phase 2B - Appearance (Skins, Scale & Saved Position)
        val PET_ACTIVE_SKIN_ID = stringPreferencesKey("pet_active_skin_id")
        val PET_SCALE = floatPreferencesKey("pet_scale")
        val PET_POS_X_RATIO = floatPreferencesKey("pet_pos_x_ratio")
        val PET_POS_Y_RATIO = floatPreferencesKey("pet_pos_y_ratio")

        // Phase 2B - Daily Token Stats
        val DAILY_TOKENS_JSON = stringPreferencesKey("daily_tokens_json")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        // Brain channels
        val rawChannels = decodeBrainChannels(prefs[Keys.BRAIN_CHANNELS_JSON])
        val savedBrainTimeout = (prefs[Keys.BRAIN_TIMEOUT_SEC] ?: BrainChannel.DEFAULT_TIMEOUT_SEC)
            .coerceIn(BrainChannel.MIN_TIMEOUT_SEC, BrainChannel.MAX_TIMEOUT_SEC)
        val fallbackChannel = BrainChannel(
            name = BrainChannel.DEFAULT_CHANNEL_NAME,
            baseUrl = prefs[Keys.BRAIN_BASE_URL] ?: BrainChannel.DEFAULT_BASE_URL,
            apiKey = prefs[Keys.BRAIN_API_KEY] ?: "",
            model = prefs[Keys.BRAIN_MODEL] ?: BrainChannel.DEFAULT_MODEL,
            temperature = (prefs[Keys.BRAIN_TEMPERATURE] ?: 0.85f).coerceIn(0f, 2f),
            disableThinking = prefs[Keys.BRAIN_DISABLE_THINKING] ?: true,
            reasoningEffort = normalizeEffort(prefs[Keys.BRAIN_REASONING_EFFORT]),
            timeoutSec = savedBrainTimeout
        )
        val channels = if (rawChannels.isEmpty()) listOf(fallbackChannel) else rawChannels
        val savedActiveChannel = prefs[Keys.BRAIN_ACTIVE_CHANNEL] ?: channels.first().name
        val activeChannel = channels.firstOrNull { it.name == savedActiveChannel } ?: channels.first()

        // Persona presets
        val rawPresets = decodePresets(prefs[Keys.PRESETS_JSON])
        val presets = if (rawPresets.isEmpty()) BrainDefaults.DEFAULT_PRESETS else rawPresets
        val savedActivePreset = prefs[Keys.ACTIVE_PRESET_NAME] ?: presets.first().name
        val activePresetName = if (presets.any { it.name == savedActivePreset }) {
            savedActivePreset
        } else {
            presets.first().name
        }

        val brain = BrainSettings(
            activeChannelName = activeChannel.name,
            channels = channels,
            baseUrl = prefs[Keys.BRAIN_BASE_URL] ?: activeChannel.baseUrl,
            apiKey = prefs[Keys.BRAIN_API_KEY] ?: activeChannel.apiKey,
            model = prefs[Keys.BRAIN_MODEL] ?: activeChannel.model,
            temperature = (prefs[Keys.BRAIN_TEMPERATURE] ?: activeChannel.temperature).coerceIn(0f, 2f),
            disableThinking = prefs[Keys.BRAIN_DISABLE_THINKING] ?: activeChannel.disableThinking,
            reasoningEffort = normalizeEffort(prefs[Keys.BRAIN_REASONING_EFFORT] ?: activeChannel.reasoningEffort),
            intervalSec = (prefs[Keys.BRAIN_INTERVAL_SEC] ?: 15).coerceIn(5, 120),
            maxWidth = (prefs[Keys.BRAIN_MAX_WIDTH] ?: 720).coerceIn(360, 1440),
            jpegQuality = (prefs[Keys.BRAIN_JPEG_QUALITY] ?: 75).coerceIn(40, 95),
            diffThreshold = (prefs[Keys.BRAIN_DIFF_THRESHOLD] ?: 3.0f).coerceIn(0.5f, 30.0f),
            memorySize = (prefs[Keys.BRAIN_MEMORY_SIZE] ?: 8).coerceAtLeast(0),
            unlimitedMemory = prefs[Keys.BRAIN_UNLIMITED_MEMORY] ?: false,
            timeoutSec = (prefs[Keys.BRAIN_TIMEOUT_SEC] ?: activeChannel.timeoutSec)
                .coerceIn(BrainChannel.MIN_TIMEOUT_SEC, BrainChannel.MAX_TIMEOUT_SEC),
            maxConsecutiveErrors = (prefs[Keys.BRAIN_MAX_CONSECUTIVE_ERRORS] ?: 3).coerceIn(1, 10),
            appendFormatPrompt = prefs[Keys.BRAIN_APPEND_FORMAT_PROMPT] ?: true,
            formatPromptText = prefs[Keys.BRAIN_FORMAT_PROMPT_TEXT] ?: BrainDefaults.DEFAULT_FORMAT_PROMPT,
            activePresetName = activePresetName,
            presets = presets
        )

        // Voice / OpenAI TTS channels
        val rawTtsChannels = decodeTtsChannels(prefs[Keys.TTS_CHANNELS_JSON])
        val savedTtsTimeout = (prefs[Keys.TTS_OPENAI_TIMEOUT_SEC] ?: OpenAiTtsChannel.DEFAULT_TIMEOUT_SEC)
            .coerceIn(OpenAiTtsChannel.MIN_TIMEOUT_SEC, OpenAiTtsChannel.MAX_TIMEOUT_SEC)
        val fallbackTtsChannel = OpenAiTtsChannel(
            name = OpenAiTtsChannel.DEFAULT_CHANNEL_NAME,
            baseUrl = prefs[Keys.TTS_OPENAI_BASE_URL] ?: OpenAiTtsChannel.DEFAULT_BASE_URL,
            apiKey = prefs[Keys.TTS_OPENAI_API_KEY] ?: "",
            model = prefs[Keys.TTS_OPENAI_MODEL] ?: OpenAiTtsChannel.DEFAULT_MODEL,
            voice = prefs[Keys.TTS_OPENAI_VOICE] ?: OpenAiTtsChannel.DEFAULT_VOICE,
            speed = (prefs[Keys.TTS_OPENAI_SPEED] ?: 1.0f).coerceIn(0.5f, 2.0f),
            responseFormat = normalizeAudioFormat(prefs[Keys.TTS_OPENAI_FORMAT]),
            instructions = prefs[Keys.TTS_OPENAI_INSTRUCTIONS] ?: "",
            timeoutSec = savedTtsTimeout
        )
        val ttsChannels = if (rawTtsChannels.isEmpty()) listOf(fallbackTtsChannel) else rawTtsChannels
        val savedActiveTtsChannel = prefs[Keys.TTS_ACTIVE_CHANNEL] ?: ttsChannels.first().name
        val activeTtsChannel = ttsChannels.firstOrNull { it.name == savedActiveTtsChannel } ?: ttsChannels.first()

        val ttsEnginePkg = prefs[Keys.TTS_ENGINE_PACKAGE] ?: ""
        val ttsVoiceName = prefs[Keys.TTS_VOICE_NAME] ?: ""
        val ttsSpeechRate = (prefs[Keys.TTS_SPEECH_RATE] ?: 1.0f).coerceIn(0.5f, 2.0f)
        val ttsVolume = (prefs[Keys.TTS_VOLUME] ?: 1.0f).coerceIn(0.0f, 1.0f)
        val ttsTestText = prefs[Keys.TTS_TEST_TEXT] ?: AppSettings.DEFAULT_TEST_TEXT

        val voice = VoiceSettings(
            ttsEnabled = prefs[Keys.TTS_ENABLED] ?: true,
            backend = TtsBackend.fromId(prefs[Keys.TTS_BACKEND]),
            volume = ttsVolume,
            systemEnginePackage = ttsEnginePkg,
            systemVoiceName = ttsVoiceName,
            systemSpeechRate = ttsSpeechRate,
            activeChannelName = activeTtsChannel.name,
            channels = ttsChannels,
            openAiBaseUrl = prefs[Keys.TTS_OPENAI_BASE_URL] ?: activeTtsChannel.baseUrl,
            openAiApiKey = prefs[Keys.TTS_OPENAI_API_KEY] ?: activeTtsChannel.apiKey,
            openAiModel = prefs[Keys.TTS_OPENAI_MODEL] ?: activeTtsChannel.model,
            openAiVoice = prefs[Keys.TTS_OPENAI_VOICE] ?: activeTtsChannel.voice,
            openAiSpeed = (prefs[Keys.TTS_OPENAI_SPEED] ?: activeTtsChannel.speed).coerceIn(0.5f, 2.0f),
            openAiFormat = normalizeAudioFormat(prefs[Keys.TTS_OPENAI_FORMAT] ?: activeTtsChannel.responseFormat),
            openAiInstructions = prefs[Keys.TTS_OPENAI_INSTRUCTIONS] ?: activeTtsChannel.instructions,
            openAiTimeoutSec = (prefs[Keys.TTS_OPENAI_TIMEOUT_SEC] ?: activeTtsChannel.timeoutSec)
                .coerceIn(OpenAiTtsChannel.MIN_TIMEOUT_SEC, OpenAiTtsChannel.MAX_TIMEOUT_SEC),
            testText = ttsTestText,
            testEmotion = prefs[Keys.TTS_TEST_EMOTION] ?: ""
        )

        AppSettings(
            isDarkTheme = prefs[Keys.IS_DARK_THEME] ?: false,
            language = if (prefs[Keys.APP_LANGUAGE].equals("en", ignoreCase = true)) "en" else "zh",
            ttsEnginePackage = ttsEnginePkg,
            ttsVoiceName = ttsVoiceName,
            ttsSpeechRate = ttsSpeechRate,
            ttsVolume = ttsVolume,
            ttsTestText = ttsTestText,
            brain = brain,
            voice = voice,
            activeSkinId = prefs[Keys.PET_ACTIVE_SKIN_ID] ?: "",
            petScale = (prefs[Keys.PET_SCALE] ?: 1.0f).coerceIn(AppSettings.MIN_PET_SCALE, AppSettings.MAX_PET_SCALE),
            petPosXRatio = prefs[Keys.PET_POS_X_RATIO],
            petPosYRatio = prefs[Keys.PET_POS_Y_RATIO]
        ).also {
            cachedSettings = it
        }
    }

    val dailyTokensFlow: Flow<PersistedDailyTokens> = context.dataStore.data.map { prefs ->
        decodeDailyTokens(prefs[Keys.DAILY_TOKENS_JSON])
    }

    suspend fun getSnapshot(): AppSettings = settingsFlow.first().also { cachedSettings = it }

    fun getSnapshotBlocking(): AppSettings {
        cachedSettings?.let { return it }
        return runCatching {
            runBlocking(Dispatchers.IO) { getSnapshot() }
        }.getOrElse { AppSettings() }
    }

    // ---------------- Phase 1 Theme & System TTS ----------------

    suspend fun setDarkTheme(isDark: Boolean) {
        context.dataStore.edit { it[Keys.IS_DARK_THEME] = isDark }
    }

    suspend fun setLanguage(language: String) {
        val normalized = if (language.equals("en", ignoreCase = true)) "en" else "zh"
        context.dataStore.edit { it[Keys.APP_LANGUAGE] = normalized }
    }

    suspend fun setTtsEnginePackage(enginePackage: String) {
        context.dataStore.edit {
            it[Keys.TTS_ENGINE_PACKAGE] = enginePackage
            it[Keys.TTS_VOICE_NAME] = ""
        }
    }

    suspend fun setTtsVoiceName(voiceName: String) {
        context.dataStore.edit { it[Keys.TTS_VOICE_NAME] = voiceName }
    }

    suspend fun setTtsSpeechRate(rate: Float) {
        context.dataStore.edit { it[Keys.TTS_SPEECH_RATE] = rate.coerceIn(0.5f, 2.0f) }
    }

    suspend fun setTtsVolume(volume: Float) {
        context.dataStore.edit { it[Keys.TTS_VOLUME] = volume.coerceIn(0.0f, 1.0f) }
    }

    suspend fun setTtsTestText(text: String) {
        context.dataStore.edit { it[Keys.TTS_TEST_TEXT] = text }
    }

    // ---------------- Phase 2B Voice Global & OpenAI TTS Channels ----------------

    suspend fun setTtsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.TTS_ENABLED] = enabled }
    }

    suspend fun setTtsBackend(backend: TtsBackend) {
        context.dataStore.edit { it[Keys.TTS_BACKEND] = backend.id }
    }

    suspend fun setTtsTestEmotion(emotion: String) {
        context.dataStore.edit { it[Keys.TTS_TEST_EMOTION] = emotion }
    }

    suspend fun saveOpenAiTtsChannel(
        channelName: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        voice: String,
        speed: Float,
        responseFormat: String,
        instructions: String,
        timeoutSec: Int = OpenAiTtsChannel.DEFAULT_TIMEOUT_SEC
    ) {
        val cleanName = channelName.trim()
        require(cleanName.isNotEmpty()) { "渠道名称不能为空" }

        val updated = OpenAiTtsChannel(
            name = cleanName,
            baseUrl = baseUrl.trim(),
            apiKey = apiKey.trim(),
            model = model.trim(),
            voice = voice.trim(),
            speed = speed.coerceIn(0.5f, 2.0f),
            responseFormat = normalizeAudioFormat(responseFormat),
            instructions = instructions.trim(),
            timeoutSec = timeoutSec.coerceIn(OpenAiTtsChannel.MIN_TIMEOUT_SEC, OpenAiTtsChannel.MAX_TIMEOUT_SEC)
        )

        context.dataStore.edit { prefs ->
            val current = decodeTtsChannels(prefs[Keys.TTS_CHANNELS_JSON]).toMutableList()
            if (current.isEmpty()) {
                current.add(updated)
            } else {
                val idx = current.indexOfFirst { it.name == cleanName }
                if (idx >= 0) {
                    current[idx] = updated
                } else {
                    current.add(updated)
                }
            }
            prefs[Keys.TTS_CHANNELS_JSON] = encodeTtsChannels(current)
            prefs[Keys.TTS_ACTIVE_CHANNEL] = cleanName
            writeActiveTtsFields(prefs, updated)
        }
    }

    suspend fun switchOpenAiTtsChannel(channelName: String): OpenAiTtsChannel? {
        var matched: OpenAiTtsChannel? = null
        context.dataStore.edit { prefs ->
            val current = decodeTtsChannels(prefs[Keys.TTS_CHANNELS_JSON])
            val target = current.firstOrNull { it.name == channelName } ?: return@edit
            matched = target
            prefs[Keys.TTS_ACTIVE_CHANNEL] = target.name
            writeActiveTtsFields(prefs, target)
        }
        return matched
    }

    suspend fun renameOpenAiTtsChannel(oldName: String, newName: String): Boolean {
        val oldClean = oldName.trim()
        val newClean = newName.trim()
        if (oldClean.isEmpty() || newClean.isEmpty() || oldClean == newClean) return false

        var renamed = false
        context.dataStore.edit { prefs ->
            val current = decodeTtsChannels(prefs[Keys.TTS_CHANNELS_JSON]).ifEmpty {
                listOf(
                    OpenAiTtsChannel(
                        name = prefs[Keys.TTS_ACTIVE_CHANNEL] ?: OpenAiTtsChannel.DEFAULT_CHANNEL_NAME,
                        baseUrl = prefs[Keys.TTS_OPENAI_BASE_URL] ?: OpenAiTtsChannel.DEFAULT_BASE_URL,
                        apiKey = prefs[Keys.TTS_OPENAI_API_KEY] ?: "",
                        model = prefs[Keys.TTS_OPENAI_MODEL] ?: OpenAiTtsChannel.DEFAULT_MODEL,
                        voice = prefs[Keys.TTS_OPENAI_VOICE] ?: OpenAiTtsChannel.DEFAULT_VOICE,
                        speed = (prefs[Keys.TTS_OPENAI_SPEED] ?: 1.0f).coerceIn(0.5f, 2.0f),
                        responseFormat = normalizeAudioFormat(prefs[Keys.TTS_OPENAI_FORMAT]),
                        instructions = prefs[Keys.TTS_OPENAI_INSTRUCTIONS] ?: "",
                        timeoutSec = (prefs[Keys.TTS_OPENAI_TIMEOUT_SEC] ?: OpenAiTtsChannel.DEFAULT_TIMEOUT_SEC)
                            .coerceIn(OpenAiTtsChannel.MIN_TIMEOUT_SEC, OpenAiTtsChannel.MAX_TIMEOUT_SEC)
                    )
                )
            }
            if (current.none { it.name == oldClean } || current.any { it.name == newClean }) {
                return@edit
            }
            // Keep exact ordering
            val reordered = current.map { ch ->
                if (ch.name == oldClean) ch.copy(name = newClean) else ch
            }
            prefs[Keys.TTS_CHANNELS_JSON] = encodeTtsChannels(reordered)
            if ((prefs[Keys.TTS_ACTIVE_CHANNEL] ?: OpenAiTtsChannel.DEFAULT_CHANNEL_NAME) == oldClean) {
                prefs[Keys.TTS_ACTIVE_CHANNEL] = newClean
            }
            renamed = true
        }
        return renamed
    }

    suspend fun deleteOpenAiTtsChannel(channelName: String): Boolean {
        var deleted = false
        context.dataStore.edit { prefs ->
            val current = decodeTtsChannels(prefs[Keys.TTS_CHANNELS_JSON]).toMutableList()
            if (current.size <= 1) return@edit
            val removed = current.removeAll { it.name == channelName }
            if (!removed) return@edit
            prefs[Keys.TTS_CHANNELS_JSON] = encodeTtsChannels(current)
            if (prefs[Keys.TTS_ACTIVE_CHANNEL] == channelName) {
                val next = current.first()
                prefs[Keys.TTS_ACTIVE_CHANNEL] = next.name
                writeActiveTtsFields(prefs, next)
            }
            deleted = true
        }
        return deleted
    }

    // ---------------- Phase 2B Appearance (Skins & Scale) ----------------

    suspend fun setActiveSkinId(skinId: String) {
        context.dataStore.edit { it[Keys.PET_ACTIVE_SKIN_ID] = skinId }
    }

    suspend fun setPetScale(scale: Float) {
        context.dataStore.edit {
            it[Keys.PET_SCALE] = scale.coerceIn(AppSettings.MIN_PET_SCALE, AppSettings.MAX_PET_SCALE)
        }
    }

    suspend fun setPetPositionRatio(xRatio: Float, yRatio: Float) {
        if (!xRatio.isFinite() || !yRatio.isFinite()) return
        context.dataStore.edit {
            it[Keys.PET_POS_X_RATIO] = xRatio.coerceIn(-0.8f, 1.8f)
            it[Keys.PET_POS_Y_RATIO] = yRatio.coerceIn(-0.5f, 1.8f)
        }
    }

    suspend fun resetPetPosition() {
        context.dataStore.edit {
            it.remove(Keys.PET_POS_X_RATIO)
            it.remove(Keys.PET_POS_Y_RATIO)
        }
    }

    // ---------------- Phase 2B Daily Tokens Persistence ----------------

    suspend fun saveDailyTokens(tokens: PersistedDailyTokens) {
        val obj = JSONObject().apply {
            put("date", tokens.date)
            put("promptTokens", tokens.promptTokens)
            put("completionTokens", tokens.completionTokens)
            put("totalTokens", tokens.totalTokens)
            put("cacheHitTokens", tokens.cacheHitTokens)
            put("reasoningTokens", tokens.reasoningTokens)
            put("requests", tokens.requests)
        }
        context.dataStore.edit { it[Keys.DAILY_TOKENS_JSON] = obj.toString() }
    }

    // ---------------- Phase 2A Brain Channel Management ----------------

    suspend fun saveBrainChannel(
        channelName: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        temperature: Float,
        disableThinking: Boolean,
        reasoningEffort: String,
        timeoutSec: Int = BrainChannel.DEFAULT_TIMEOUT_SEC
    ) {
        val cleanName = channelName.trim()
        require(cleanName.isNotEmpty()) { "渠道名称不能为空" }

        val updatedChannel = BrainChannel(
            name = cleanName,
            baseUrl = baseUrl.trim(),
            apiKey = apiKey.trim(),
            model = model.trim(),
            temperature = temperature.coerceIn(0f, 2f),
            disableThinking = disableThinking,
            reasoningEffort = normalizeEffort(reasoningEffort),
            timeoutSec = timeoutSec.coerceIn(BrainChannel.MIN_TIMEOUT_SEC, BrainChannel.MAX_TIMEOUT_SEC)
        )

        context.dataStore.edit { prefs ->
            val current = decodeBrainChannels(prefs[Keys.BRAIN_CHANNELS_JSON]).toMutableList()
            if (current.isEmpty()) {
                current.add(updatedChannel)
            } else {
                val idx = current.indexOfFirst { it.name == cleanName }
                if (idx >= 0) {
                    current[idx] = updatedChannel
                } else {
                    current.add(updatedChannel)
                }
            }
            prefs[Keys.BRAIN_CHANNELS_JSON] = encodeBrainChannels(current)
            prefs[Keys.BRAIN_ACTIVE_CHANNEL] = cleanName
            writeActiveBrainFields(prefs, updatedChannel)
        }
    }

    suspend fun switchBrainChannel(channelName: String): BrainChannel? {
        var matched: BrainChannel? = null
        context.dataStore.edit { prefs ->
            val current = decodeBrainChannels(prefs[Keys.BRAIN_CHANNELS_JSON])
            val target = current.firstOrNull { it.name == channelName } ?: return@edit
            matched = target
            prefs[Keys.BRAIN_ACTIVE_CHANNEL] = target.name
            writeActiveBrainFields(prefs, target)
        }
        return matched
    }

    suspend fun renameBrainChannel(oldName: String, newName: String): Boolean {
        val oldClean = oldName.trim()
        val newClean = newName.trim()
        if (oldClean.isEmpty() || newClean.isEmpty() || oldClean == newClean) return false

        var renamed = false
        context.dataStore.edit { prefs ->
            val current = decodeBrainChannels(prefs[Keys.BRAIN_CHANNELS_JSON]).ifEmpty {
                listOf(
                    BrainChannel(
                        name = prefs[Keys.BRAIN_ACTIVE_CHANNEL] ?: BrainChannel.DEFAULT_CHANNEL_NAME,
                        baseUrl = prefs[Keys.BRAIN_BASE_URL] ?: BrainChannel.DEFAULT_BASE_URL,
                        apiKey = prefs[Keys.BRAIN_API_KEY] ?: "",
                        model = prefs[Keys.BRAIN_MODEL] ?: BrainChannel.DEFAULT_MODEL,
                        temperature = prefs[Keys.BRAIN_TEMPERATURE] ?: 0.85f,
                        disableThinking = prefs[Keys.BRAIN_DISABLE_THINKING] ?: true,
                        reasoningEffort = normalizeEffort(prefs[Keys.BRAIN_REASONING_EFFORT]),
                        timeoutSec = (prefs[Keys.BRAIN_TIMEOUT_SEC] ?: BrainChannel.DEFAULT_TIMEOUT_SEC)
                            .coerceIn(BrainChannel.MIN_TIMEOUT_SEC, BrainChannel.MAX_TIMEOUT_SEC)
                    )
                )
            }
            if (current.none { it.name == oldClean } || current.any { it.name == newClean }) {
                return@edit
            }
            // Keep exact ordering
            val reordered = current.map { ch ->
                if (ch.name == oldClean) ch.copy(name = newClean) else ch
            }
            prefs[Keys.BRAIN_CHANNELS_JSON] = encodeBrainChannels(reordered)
            if ((prefs[Keys.BRAIN_ACTIVE_CHANNEL] ?: BrainChannel.DEFAULT_CHANNEL_NAME) == oldClean) {
                prefs[Keys.BRAIN_ACTIVE_CHANNEL] = newClean
            }
            renamed = true
        }
        return renamed
    }

    suspend fun deleteBrainChannel(channelName: String): Boolean {
        var deleted = false
        context.dataStore.edit { prefs ->
            val current = decodeBrainChannels(prefs[Keys.BRAIN_CHANNELS_JSON]).toMutableList()
            if (current.size <= 1) return@edit
            val removed = current.removeAll { it.name == channelName }
            if (!removed) return@edit
            prefs[Keys.BRAIN_CHANNELS_JSON] = encodeBrainChannels(current)
            if (prefs[Keys.BRAIN_ACTIVE_CHANNEL] == channelName) {
                val next = current.first()
                prefs[Keys.BRAIN_ACTIVE_CHANNEL] = next.name
                writeActiveBrainFields(prefs, next)
            }
            deleted = true
        }
        return deleted
    }

    // ---------------- Phase 2A Watch Loop Settings ----------------

    suspend fun updateWatchSettings(
        intervalSec: Int? = null,
        maxWidth: Int? = null,
        jpegQuality: Int? = null,
        diffThreshold: Float? = null,
        memorySize: Int? = null,
        unlimitedMemory: Boolean? = null
    ) {
        context.dataStore.edit { prefs ->
            intervalSec?.let { prefs[Keys.BRAIN_INTERVAL_SEC] = it.coerceIn(5, 120) }
            maxWidth?.let { prefs[Keys.BRAIN_MAX_WIDTH] = it.coerceIn(360, 1440) }
            jpegQuality?.let { prefs[Keys.BRAIN_JPEG_QUALITY] = it.coerceIn(40, 95) }
            diffThreshold?.let { prefs[Keys.BRAIN_DIFF_THRESHOLD] = it.coerceIn(0.5f, 30.0f) }
            memorySize?.let { prefs[Keys.BRAIN_MEMORY_SIZE] = it.coerceAtLeast(0) }
            unlimitedMemory?.let { prefs[Keys.BRAIN_UNLIMITED_MEMORY] = it }
        }
    }

    // ---------------- Phase 2A Personas & Format Prompt ----------------

    suspend fun setActivePreset(name: String) {
        context.dataStore.edit { prefs ->
            val presets = decodePresets(prefs[Keys.PRESETS_JSON]).ifEmpty { BrainDefaults.DEFAULT_PRESETS }
            if (presets.any { it.name == name }) {
                prefs[Keys.ACTIVE_PRESET_NAME] = name
            }
        }
    }

    suspend fun savePreset(name: String, prompt: String, setActive: Boolean = true) {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "人设名称不能为空" }
        context.dataStore.edit { prefs ->
            val current = decodePresets(prefs[Keys.PRESETS_JSON])
                .ifEmpty { BrainDefaults.DEFAULT_PRESETS }
                .toMutableList()
            val idx = current.indexOfFirst { it.name == cleanName }
            val updated = PersonaPreset(name = cleanName, prompt = prompt)
            if (idx >= 0) {
                current[idx] = updated
            } else {
                current.add(updated)
            }
            prefs[Keys.PRESETS_JSON] = encodePresets(current)
            if (setActive) {
                prefs[Keys.ACTIVE_PRESET_NAME] = cleanName
            }
        }
    }

    suspend fun renamePreset(oldName: String, newName: String): Boolean {
        val oldClean = oldName.trim()
        val newClean = newName.trim()
        if (oldClean.isEmpty() || newClean.isEmpty() || oldClean == newClean) return false

        var renamed = false
        context.dataStore.edit { prefs ->
            val current = decodePresets(prefs[Keys.PRESETS_JSON]).ifEmpty { BrainDefaults.DEFAULT_PRESETS }
            if (current.none { it.name == oldClean } || current.any { it.name == newClean }) {
                return@edit
            }
            val reordered = current.map { p ->
                if (p.name == oldClean) p.copy(name = newClean) else p
            }
            prefs[Keys.PRESETS_JSON] = encodePresets(reordered)
            if ((prefs[Keys.ACTIVE_PRESET_NAME] ?: BrainDefaults.DEFAULT_PRESET_NAME) == oldClean) {
                prefs[Keys.ACTIVE_PRESET_NAME] = newClean
            }
            renamed = true
        }
        return renamed
    }

    suspend fun deletePreset(name: String): Boolean {
        var deleted = false
        context.dataStore.edit { prefs ->
            val current = decodePresets(prefs[Keys.PRESETS_JSON])
                .ifEmpty { BrainDefaults.DEFAULT_PRESETS }
                .toMutableList()
            if (current.size <= 1) return@edit
            val removed = current.removeAll { it.name == name }
            if (!removed) return@edit
            prefs[Keys.PRESETS_JSON] = encodePresets(current)
            if ((prefs[Keys.ACTIVE_PRESET_NAME] ?: "") == name) {
                prefs[Keys.ACTIVE_PRESET_NAME] = current.first().name
            }
            deleted = true
        }
        return deleted
    }

    suspend fun setAppendFormatPrompt(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BRAIN_APPEND_FORMAT_PROMPT] = enabled }
    }

    suspend fun setFormatPromptText(text: String) {
        context.dataStore.edit { it[Keys.BRAIN_FORMAT_PROMPT_TEXT] = text }
    }

    suspend fun resetFormatPromptText() {
        context.dataStore.edit { it[Keys.BRAIN_FORMAT_PROMPT_TEXT] = BrainDefaults.DEFAULT_FORMAT_PROMPT }
    }

    // ---------------- Helpers ----------------

    private fun writeActiveBrainFields(prefs: MutablePreferences, ch: BrainChannel) {
        prefs[Keys.BRAIN_BASE_URL] = ch.baseUrl
        prefs[Keys.BRAIN_API_KEY] = ch.apiKey
        prefs[Keys.BRAIN_MODEL] = ch.model
        prefs[Keys.BRAIN_TEMPERATURE] = ch.temperature
        prefs[Keys.BRAIN_DISABLE_THINKING] = ch.disableThinking
        prefs[Keys.BRAIN_REASONING_EFFORT] = ch.reasoningEffort
        prefs[Keys.BRAIN_TIMEOUT_SEC] = ch.timeoutSec.coerceIn(BrainChannel.MIN_TIMEOUT_SEC, BrainChannel.MAX_TIMEOUT_SEC)
    }

    private fun writeActiveTtsFields(prefs: MutablePreferences, ch: OpenAiTtsChannel) {
        prefs[Keys.TTS_OPENAI_BASE_URL] = ch.baseUrl
        prefs[Keys.TTS_OPENAI_API_KEY] = ch.apiKey
        prefs[Keys.TTS_OPENAI_MODEL] = ch.model
        prefs[Keys.TTS_OPENAI_VOICE] = ch.voice
        prefs[Keys.TTS_OPENAI_SPEED] = ch.speed
        prefs[Keys.TTS_OPENAI_FORMAT] = ch.responseFormat
        prefs[Keys.TTS_OPENAI_INSTRUCTIONS] = ch.instructions
        prefs[Keys.TTS_OPENAI_TIMEOUT_SEC] = ch.timeoutSec.coerceIn(
            OpenAiTtsChannel.MIN_TIMEOUT_SEC,
            OpenAiTtsChannel.MAX_TIMEOUT_SEC
        )
    }

    private fun normalizeEffort(raw: String?): String {
        val low = raw?.trim()?.lowercase().orEmpty()
        return if (low in BrainChannel.VALID_REASONING_EFFORTS) low else "low"
    }

    private fun normalizeAudioFormat(raw: String?): String {
        val low = raw?.trim()?.lowercase().orEmpty()
        return if (low in OpenAiTtsChannel.VALID_FORMATS) low else OpenAiTtsChannel.DEFAULT_FORMAT
    }

    private fun encodeBrainChannels(channels: List<BrainChannel>): String {
        val arr = JSONArray()
        channels.forEach { ch ->
            arr.put(
                JSONObject().apply {
                    put("name", ch.name)
                    put("baseUrl", ch.baseUrl)
                    put("apiKey", ch.apiKey)
                    put("model", ch.model)
                    put("temperature", ch.temperature.toDouble())
                    put("disableThinking", ch.disableThinking)
                    put("reasoningEffort", ch.reasoningEffort)
                    put("timeoutSec", ch.timeoutSec)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeBrainChannels(jsonStr: String?): List<BrainChannel> {
        if (jsonStr.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(jsonStr)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    if (name.isEmpty()) continue
                    add(
                        BrainChannel(
                            name = name,
                            baseUrl = obj.optString("baseUrl", BrainChannel.DEFAULT_BASE_URL),
                            apiKey = obj.optString("apiKey", ""),
                            model = obj.optString("model", BrainChannel.DEFAULT_MODEL),
                            temperature = obj.optDouble("temperature", 0.85).toFloat().coerceIn(0f, 2f),
                            disableThinking = obj.optBoolean("disableThinking", true),
                            reasoningEffort = normalizeEffort(obj.optString("reasoningEffort", "low")),
                            timeoutSec = obj.optInt("timeoutSec", BrainChannel.DEFAULT_TIMEOUT_SEC)
                                .coerceIn(BrainChannel.MIN_TIMEOUT_SEC, BrainChannel.MAX_TIMEOUT_SEC)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeTtsChannels(channels: List<OpenAiTtsChannel>): String {
        val arr = JSONArray()
        channels.forEach { ch ->
            arr.put(
                JSONObject().apply {
                    put("name", ch.name)
                    put("baseUrl", ch.baseUrl)
                    put("apiKey", ch.apiKey)
                    put("model", ch.model)
                    put("voice", ch.voice)
                    put("speed", ch.speed.toDouble())
                    put("responseFormat", ch.responseFormat)
                    put("instructions", ch.instructions)
                    put("timeoutSec", ch.timeoutSec)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeTtsChannels(jsonStr: String?): List<OpenAiTtsChannel> {
        if (jsonStr.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(jsonStr)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    if (name.isEmpty()) continue
                    add(
                        OpenAiTtsChannel(
                            name = name,
                            baseUrl = obj.optString("baseUrl", OpenAiTtsChannel.DEFAULT_BASE_URL),
                            apiKey = obj.optString("apiKey", ""),
                            model = obj.optString("model", OpenAiTtsChannel.DEFAULT_MODEL),
                            voice = obj.optString("voice", OpenAiTtsChannel.DEFAULT_VOICE),
                            speed = obj.optDouble("speed", 1.0).toFloat().coerceIn(0.5f, 2.0f),
                            responseFormat = normalizeAudioFormat(obj.optString("responseFormat", OpenAiTtsChannel.DEFAULT_FORMAT)),
                            instructions = obj.optString("instructions", ""),
                            timeoutSec = obj.optInt("timeoutSec", OpenAiTtsChannel.DEFAULT_TIMEOUT_SEC)
                                .coerceIn(OpenAiTtsChannel.MIN_TIMEOUT_SEC, OpenAiTtsChannel.MAX_TIMEOUT_SEC)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodePresets(presets: List<PersonaPreset>): String {
        val arr = JSONArray()
        presets.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("name", p.name)
                    put("prompt", p.prompt)
                }
            )
        }
        return arr.toString()
    }

    private fun decodePresets(jsonStr: String?): List<PersonaPreset> {
        if (jsonStr.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(jsonStr)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    if (name.isEmpty()) continue
                    add(PersonaPreset(name = name, prompt = obj.optString("prompt", "")))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun decodeDailyTokens(jsonStr: String?): PersistedDailyTokens {
        if (jsonStr.isNullOrBlank()) return PersistedDailyTokens()
        return runCatching {
            val obj = JSONObject(jsonStr)
            PersistedDailyTokens(
                date = obj.optString("date", ""),
                promptTokens = obj.optLong("promptTokens", 0L).coerceAtLeast(0L),
                completionTokens = obj.optLong("completionTokens", 0L).coerceAtLeast(0L),
                totalTokens = obj.optLong("totalTokens", 0L).coerceAtLeast(0L),
                cacheHitTokens = obj.optLong("cacheHitTokens", 0L).coerceAtLeast(0L),
                reasoningTokens = obj.optLong("reasoningTokens", 0L).coerceAtLeast(0L),
                requests = obj.optInt("requests", 0).coerceAtLeast(0)
            )
        }.getOrDefault(PersistedDailyTokens())
    }
}
