package com.aipet.android.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aipet.android.AiPetApplication
import com.aipet.android.data.AppSettings
import com.aipet.android.data.BrainSettings
import com.aipet.android.data.TtsBackend
import com.aipet.android.data.VoiceSettings
import com.aipet.android.monitor.AppLogger
import com.aipet.android.monitor.LogEntry
import com.aipet.android.monitor.TokenStatsSnapshot
import com.aipet.android.network.OpenAiEndpointKind
import com.aipet.android.network.UpdateCheckOutcome
import com.aipet.android.network.UpdateCheckState
import com.aipet.android.network.UrlUtils
import com.aipet.android.pet.PetUiRuntimeState
import com.aipet.android.skin.PetSkinItem
import com.aipet.android.tts.TtsUiState
import com.aipet.android.ui.i18n.AppI18n
import com.aipet.android.util.PermissionHelper
import com.aipet.android.util.PermissionStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ModelFetchUiState(
    val isFetching: Boolean = false,
    val models: List<String> = emptyList(),
    val statusMessage: String = "",
    val isError: Boolean = false
)

data class VoiceFetchUiState(
    val isFetching: Boolean = false,
    val voices: List<String> = emptyList(),
    val statusMessage: String = "",
    val isError: Boolean = false,
    val usedFallback: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as AiPetApplication
    private val settingsRepository = app.settingsRepository
    private val petRuntimeState = app.petRuntimeState
    private val ttsManager = app.ttsManager
    private val watchCoordinator = app.watchCoordinator
    private val skinManager = app.skinManager
    private val tokenTracker = app.tokenTracker
    private val updateChecker = app.updateChecker

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppSettings()
    )

    val petState: StateFlow<PetUiRuntimeState> = petRuntimeState.state
    val ttsState: StateFlow<TtsUiState> = ttsManager.state
    val skins: StateFlow<List<PetSkinItem>> = skinManager.skins
    val tokenStats: StateFlow<TokenStatsSnapshot> = tokenTracker.stats
    val logs: StateFlow<List<LogEntry>> = AppLogger.logs
    val updateState: StateFlow<UpdateCheckState> = updateChecker.state

    private val _permissions = MutableStateFlow(PermissionHelper.checkAll(application))
    val permissions: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    // In-memory model & voice caches keyed by normalized endpoint URL
    private val brainModelsCache = mutableMapOf<String, List<String>>()
    private val ttsModelsCache = mutableMapOf<String, List<String>>()
    private val ttsVoicesCache = mutableMapOf<String, List<String>>()

    private val _modelFetchState = MutableStateFlow(ModelFetchUiState())
    val modelFetchState: StateFlow<ModelFetchUiState> = _modelFetchState.asStateFlow()

    private val _ttsModelFetchState = MutableStateFlow(ModelFetchUiState())
    val ttsModelFetchState: StateFlow<ModelFetchUiState> = _ttsModelFetchState.asStateFlow()

    private val _ttsVoiceFetchState = MutableStateFlow(VoiceFetchUiState())
    val ttsVoiceFetchState: StateFlow<VoiceFetchUiState> = _ttsVoiceFetchState.asStateFlow()

    fun refreshPermissions() {
        _permissions.value = PermissionHelper.checkAll(app)
    }

    fun toggleDarkTheme() {
        val next = !settings.value.isDarkTheme
        viewModelScope.launch {
            settingsRepository.setDarkTheme(next)
        }
    }

    fun toggleLanguage() {
        val nextLang = if (settings.value.language.equals("en", ignoreCase = true)) "zh" else "en"
        AppI18n.updateLanguage(nextLang)
        watchCoordinator.refreshLocalizedState()
        viewModelScope.launch {
            settingsRepository.setLanguage(nextLang)
        }
    }

    fun checkForUpdateManual(onMessage: (String) -> Unit) {
        viewModelScope.launch {
            val result = updateChecker.checkForUpdate(isManual = true)
            val s = AppI18n.current
            when (result.outcome) {
                UpdateCheckOutcome.UPDATE_AVAILABLE -> onMessage(s.updateManualFoundFmt(result.latestVersion))
                UpdateCheckOutcome.UP_TO_DATE -> onMessage(s.updateManualUpToDate)
                UpdateCheckOutcome.FAILED -> onMessage(s.updateManualFailed)
                UpdateCheckOutcome.SKIPPED_BUSY -> Unit
            }
        }
    }

    // ---------------- Floating Pet & Watch Controls ----------------

    fun startFloatingPet(context: Context): Boolean {
        refreshPermissions()
        if (!_permissions.value.overlayGranted) {
            return false
        }
        AppLogger.i("用户点击启动悬浮桌宠服务")
        petRuntimeState.startFloatingPet(context)
        return true
    }

    fun stopFloatingPet(context: Context) {
        petRuntimeState.stopFloatingPet(context)
    }

    fun togglePetVisibility(context: Context) {
        petRuntimeState.togglePetVisibility(context)
    }

    fun setAutoWatch(context: Context, enable: Boolean) {
        if (enable && settings.value.brain.apiKey.isBlank()) {
            petRuntimeState.postNotice(AppI18n.current.noticeFillApiKeyForAuto)
            return
        }
        petRuntimeState.requestAutoWatchToggle(context, enable)
    }

    fun triggerManualRoast(context: Context) {
        if (settings.value.brain.apiKey.isBlank()) {
            petRuntimeState.postNotice(AppI18n.current.noticeFillApiKeyInBrain)
            return
        }
        petRuntimeState.requestManualRoast(context)
    }

    fun runTestVision(context: Context, draftBrain: BrainSettings) {
        if (draftBrain.apiKey.isBlank()) {
            petRuntimeState.postNotice(AppI18n.current.noticeFillApiKeyForVision)
            return
        }
        watchCoordinator.setPendingVisionDraft(draftBrain)
        petRuntimeState.requestTestVision(context)
    }

    fun clearMemory() {
        watchCoordinator.clearMemory()
    }

    // ---------------- Brain Channels & Models ----------------

    fun saveBrainChannel(
        channelName: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        temperature: Float,
        disableThinking: Boolean,
        reasoningEffort: String,
        timeoutSec: Int,
        onResult: (String) -> Unit,
        onSaved: (() -> Unit)? = null
    ) {
        val clean = channelName.trim()
        if (clean.isEmpty()) {
            onResult(AppI18n.current.noticeChannelNameEmpty)
            return
        }
        viewModelScope.launch {
            settingsRepository.saveBrainChannel(
                channelName = clean,
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = model,
                temperature = temperature,
                disableThinking = disableThinking,
                reasoningEffort = reasoningEffort,
                timeoutSec = timeoutSec
            )
            AppLogger.i("已保存大脑渠道「$clean」（model=${model.trim()}, timeout=${timeoutSec}s）")
            onResult(AppI18n.current.noticeChannelSavedFmt(clean))
            onSaved?.invoke()
        }
    }

    fun switchBrainChannel(channelName: String, onSwitched: (String) -> Unit) {
        viewModelScope.launch {
            val ch = settingsRepository.switchBrainChannel(channelName)
            if (ch != null) {
                loadCachedBrainModelsForUrl(ch.baseUrl)
                AppLogger.i("已切换大脑渠道 -> 「${ch.name}」")
                onSwitched(AppI18n.current.noticeChannelSwitchedFmt(ch.name))
            }
        }
    }

    fun renameBrainChannel(oldName: String, newName: String, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val ok = settingsRepository.renameBrainChannel(oldName, newName)
            val s = AppI18n.current
            onResult(if (ok) s.noticeRenamedFmt(newName.trim()) else s.noticeRenameFailed)
        }
    }

    fun deleteBrainChannel(channelName: String, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val ok = settingsRepository.deleteBrainChannel(channelName)
            val s = AppI18n.current
            onResult(if (ok) s.noticeChannelDeletedFmt(channelName) else s.noticeKeepAtLeastOneChannel)
        }
    }

    private fun loadCachedBrainModelsForUrl(baseUrl: String) {
        val ep = UrlUtils.normalizeOpenAiUrl(baseUrl, OpenAiEndpointKind.CHAT)
        val cached = if (ep.valid) brainModelsCache[ep.modelsUrl] else null
        if (!cached.isNullOrEmpty()) {
            _modelFetchState.update {
                it.copy(
                    isFetching = false,
                    models = cached,
                    statusMessage = AppI18n.current.statusModelsCachedFmt(cached.size),
                    isError = false
                )
            }
        }
    }

    fun fetchModels(baseUrl: String, apiKey: String) {
        if (_modelFetchState.value.isFetching) return
        viewModelScope.launch {
            _modelFetchState.update {
                it.copy(isFetching = true, statusMessage = AppI18n.current.statusFetchingModels, isError = false)
            }
            try {
                val res = UrlUtils.fetchOpenAiModels(
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    kind = OpenAiEndpointKind.CHAT,
                    timeoutSec = 15L
                )
                brainModelsCache[res.modelsUrl] = res.models
                AppLogger.vlm("已拉取大脑模型列表（${res.models.size} 个）[${res.modelsUrl}]")
                _modelFetchState.update {
                    it.copy(
                        isFetching = false,
                        models = res.models,
                        statusMessage = AppI18n.current.statusModelsFetchedFmt(res.models.size),
                        isError = false
                    )
                }
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: AppI18n.current.statusFetchModelsFailed
                AppLogger.e("拉取大脑模型失败：$msg")
                _modelFetchState.update {
                    it.copy(
                        isFetching = false,
                        statusMessage = msg,
                        isError = true
                    )
                }
            }
        }
    }

    // ---------------- Watch Loop Settings ----------------

    fun updateWatchSettings(
        intervalSec: Int? = null,
        maxWidth: Int? = null,
        diffThreshold: Float? = null,
        memorySize: Int? = null,
        unlimitedMemory: Boolean? = null
    ) {
        viewModelScope.launch {
            settingsRepository.updateWatchSettings(
                intervalSec = intervalSec,
                maxWidth = maxWidth,
                diffThreshold = diffThreshold,
                memorySize = memorySize,
                unlimitedMemory = unlimitedMemory
            )
        }
    }

    // ---------------- Persona Presets & Format Prompt ----------------

    fun selectPreset(name: String) {
        viewModelScope.launch {
            settingsRepository.setActivePreset(name)
            AppLogger.i("已切换人设预设 -> 「$name」")
        }
    }

    fun savePreset(name: String, prompt: String, onResult: (String) -> Unit, onSaved: (() -> Unit)? = null) {
        val clean = name.trim()
        if (clean.isEmpty()) {
            onResult(AppI18n.current.noticePresetNameEmpty)
            return
        }
        viewModelScope.launch {
            settingsRepository.savePreset(clean, prompt, setActive = true)
            onResult(AppI18n.current.noticePresetSavedFmt(clean))
            onSaved?.invoke()
        }
    }

    fun renamePreset(oldName: String, newName: String, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val ok = settingsRepository.renamePreset(oldName, newName)
            val s = AppI18n.current
            onResult(if (ok) s.noticePresetRenamedFmt(newName.trim()) else s.noticeRenameFailed)
        }
    }

    fun deletePreset(name: String, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val ok = settingsRepository.deletePreset(name)
            val s = AppI18n.current
            onResult(if (ok) s.noticePresetDeletedFmt(name) else s.noticeKeepAtLeastOnePreset)
        }
    }

    fun setAppendFormatPrompt(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAppendFormatPrompt(enabled)
        }
    }

    fun saveFormatPromptText(text: String, onResult: (String) -> Unit) {
        viewModelScope.launch {
            settingsRepository.setFormatPromptText(text)
            onResult(AppI18n.current.noticeFormatTemplateSaved)
        }
    }

    fun resetFormatPromptText(onResult: (String) -> Unit) {
        viewModelScope.launch {
            settingsRepository.resetFormatPromptText()
            onResult(AppI18n.current.noticeFormatTemplateReset)
        }
    }

    // ---------------- Phase 1 + 2B Unified TTS Controls ----------------

    fun setTtsEnabled(enabled: Boolean) {
        if (!enabled) {
            ttsManager.stopSpeaking()
        }
        AppLogger.tts(if (enabled) "已启用语音合成" else "已切换为静音模式（跳过语音合成，仅弹气泡）")
        viewModelScope.launch {
            settingsRepository.setTtsEnabled(enabled)
        }
    }

    fun setTtsBackend(backend: TtsBackend) {
        ttsManager.stopSpeaking()
        AppLogger.tts("切换语音引擎 -> ${backend.displayLabel}")
        viewModelScope.launch {
            settingsRepository.setTtsBackend(backend)
        }
    }

    fun selectTtsEngine(enginePackage: String) {
        viewModelScope.launch {
            settingsRepository.setTtsEnginePackage(enginePackage)
        }
        ttsManager.switchEngine(enginePackage)
    }

    fun selectTtsVoice(voiceName: String) {
        viewModelScope.launch {
            settingsRepository.setTtsVoiceName(voiceName)
        }
        ttsManager.selectVoice(voiceName)
    }

    fun updateSpeechRate(rate: Float) {
        ttsManager.setSpeechRate(rate)
        viewModelScope.launch {
            settingsRepository.setTtsSpeechRate(rate)
        }
    }

    fun updateVolume(volume: Float) {
        ttsManager.setVolume(volume)
        viewModelScope.launch {
            settingsRepository.setTtsVolume(volume)
        }
    }

    fun updateTestText(text: String) {
        viewModelScope.launch {
            settingsRepository.setTtsTestText(text)
        }
    }

    fun updateTestEmotion(emotion: String) {
        viewModelScope.launch {
            settingsRepository.setTtsTestEmotion(emotion)
        }
    }

    fun refreshTts() {
        ttsManager.refresh()
    }

    fun stopSpeaking() {
        ttsManager.stopSpeaking()
    }

    fun saveOpenAiTtsChannel(
        channelName: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        voice: String,
        speed: Float,
        responseFormat: String,
        instructions: String,
        timeoutSec: Int,
        onResult: (String) -> Unit,
        onSaved: (() -> Unit)? = null
    ) {
        val clean = channelName.trim()
        if (clean.isEmpty()) {
            onResult(AppI18n.current.noticeVoiceChannelNameEmpty)
            return
        }
        viewModelScope.launch {
            settingsRepository.saveOpenAiTtsChannel(
                channelName = clean,
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = model,
                voice = voice,
                speed = speed,
                responseFormat = responseFormat,
                instructions = instructions,
                timeoutSec = timeoutSec
            )
            AppLogger.tts("已保存 OpenAI TTS 渠道「$clean」（model=${model.trim()}, voice=${voice.trim()}, timeout=${timeoutSec}s）")
            onResult(AppI18n.current.noticeVoiceChannelSavedFmt(clean))
            onSaved?.invoke()
        }
    }

    fun switchOpenAiTtsChannel(channelName: String, onSwitched: (String) -> Unit) {
        viewModelScope.launch {
            val ch = settingsRepository.switchOpenAiTtsChannel(channelName)
            if (ch != null) {
                loadCachedTtsMetaForUrl(ch.baseUrl)
                AppLogger.tts("已切换 OpenAI TTS 渠道 -> 「${ch.name}」")
                onSwitched(AppI18n.current.noticeVoiceChannelSwitchedFmt(ch.name))
            }
        }
    }

    fun renameOpenAiTtsChannel(oldName: String, newName: String, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val ok = settingsRepository.renameOpenAiTtsChannel(oldName, newName)
            val s = AppI18n.current
            onResult(if (ok) s.noticeVoiceChannelRenamedFmt(newName.trim()) else s.noticeRenameFailed)
        }
    }

    fun deleteOpenAiTtsChannel(channelName: String, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val ok = settingsRepository.deleteOpenAiTtsChannel(channelName)
            val s = AppI18n.current
            onResult(if (ok) s.noticeVoiceChannelDeletedFmt(channelName) else s.noticeKeepAtLeastOneVoiceChannel)
        }
    }

    private fun loadCachedTtsMetaForUrl(baseUrl: String) {
        val ep = UrlUtils.normalizeOpenAiUrl(baseUrl, OpenAiEndpointKind.TTS)
        if (!ep.valid) return
        val s = AppI18n.current
        ttsModelsCache[ep.modelsUrl]?.let { cached ->
            _ttsModelFetchState.update {
                it.copy(
                    isFetching = false,
                    models = cached,
                    statusMessage = s.statusModelsCachedFmt(cached.size),
                    isError = false
                )
            }
        }
        ttsVoicesCache[ep.sdkBaseUrl]?.let { cached ->
            _ttsVoiceFetchState.update {
                it.copy(
                    isFetching = false,
                    voices = cached,
                    statusMessage = s.statusVoicesCachedFmt(cached.size),
                    isError = false
                )
            }
        }
    }

    fun fetchTtsModels(baseUrl: String, apiKey: String) {
        if (_ttsModelFetchState.value.isFetching) return
        viewModelScope.launch {
            _ttsModelFetchState.update {
                it.copy(isFetching = true, statusMessage = AppI18n.current.statusFetchingTtsModels, isError = false)
            }
            try {
                val res = UrlUtils.fetchOpenAiModels(
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    kind = OpenAiEndpointKind.TTS,
                    timeoutSec = 15L
                )
                ttsModelsCache[res.modelsUrl] = res.models
                AppLogger.tts("已拉取 TTS 模型列表（${res.models.size} 个，音频/语音模型已置顶）[${res.modelsUrl}]")
                _ttsModelFetchState.update {
                    it.copy(
                        isFetching = false,
                        models = res.models,
                        statusMessage = AppI18n.current.statusTtsModelsFetchedFmt(res.models.size),
                        isError = false
                    )
                }
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: AppI18n.current.statusFetchTtsModelsFailed
                AppLogger.e("拉取 TTS 模型失败：$msg")
                _ttsModelFetchState.update {
                    it.copy(
                        isFetching = false,
                        statusMessage = msg,
                        isError = true
                    )
                }
            }
        }
    }

    fun fetchTtsVoices(baseUrl: String, apiKey: String, onFallbackHint: (String) -> Unit) {
        if (_ttsVoiceFetchState.value.isFetching) return
        viewModelScope.launch {
            _ttsVoiceFetchState.update {
                it.copy(isFetching = true, statusMessage = AppI18n.current.statusProbingVoices, isError = false)
            }
            try {
                val res = UrlUtils.fetchOpenAiVoices(
                    baseUrl = baseUrl,
                    apiKey = apiKey,
                    timeoutSec = 15L
                )
                val ep = UrlUtils.normalizeOpenAiUrl(baseUrl, OpenAiEndpointKind.TTS)
                if (ep.valid) {
                    ttsVoicesCache[ep.sdkBaseUrl] = res.voices
                }
                val s = AppI18n.current
                val localizedNote = if (res.usedFallback) {
                    s.statusVoicesFallbackNote
                } else {
                    s.statusVoicesProbedFmt(res.voices.size)
                }
                if (res.usedFallback) {
                    AppLogger.tts("音色探测全部返回 404，已自动回退填入 OpenAI 通用音色（${res.voices.size} 个）")
                    onFallbackHint(localizedNote)
                } else {
                    AppLogger.tts("音色探测成功：${res.voices.size} 个 [${res.sourceUrl}]")
                }
                _ttsVoiceFetchState.update {
                    it.copy(
                        isFetching = false,
                        voices = res.voices,
                        statusMessage = localizedNote,
                        isError = false,
                        usedFallback = res.usedFallback
                    )
                }
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: AppI18n.current.statusProbeVoicesFailed
                AppLogger.e("探测 TTS 音色失败：$msg")
                _ttsVoiceFetchState.update {
                    it.copy(
                        isFetching = false,
                        statusMessage = msg,
                        isError = true,
                        usedFallback = false
                    )
                }
            }
        }
    }

    fun testSpeakAndBubble(
        context: Context,
        text: String,
        emotion: String = "",
        draftVoice: VoiceSettings? = null
    ): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        val runtime = petState.value
        return if (runtime.isServiceRunning && runtime.isPetVisible) {
            ttsManager.setPendingTestDraft(draftVoice)
            petRuntimeState.speakAndBubble(context, clean, emotion.trim())
            true
        } else {
            ttsManager.speak(
                text = clean,
                emotion = emotion.trim(),
                voiceConfigOverride = draftVoice,
                onError = { err ->
                    petRuntimeState.postNotice(AppI18n.current.noticeTtsTestErrorFmt(err.take(70)))
                }
            )
            false
        }
    }

    // ---------------- Phase 2B Appearance / Skins ----------------

    fun selectSkin(skinId: String, displayName: String) {
        viewModelScope.launch {
            settingsRepository.setActiveSkinId(skinId)
            AppLogger.i("已切换桌宠立绘 -> 「$displayName」")
        }
    }

    fun importSkin(uri: Uri, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val result = skinManager.importSkin(uri)
            val s = AppI18n.current
            result.onSuccess { item ->
                settingsRepository.setActiveSkinId(item.id)
                onResult(s.noticeSkinImportedFmt(s.skinDisplayName(item), s.skinFormatTag(item)))
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Error"
                AppLogger.e("导入立绘失败：$msg")
                onResult(s.noticeSkinImportFailedFmt(msg))
            }
        }
    }

    fun deleteSkin(skin: PetSkinItem, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val wasActive = settings.value.activeSkinId == skin.id
            val ok = skinManager.deleteSkin(skin.id)
            if (ok && wasActive) {
                settingsRepository.setActiveSkinId(PetSkinItem.BUILT_IN_ID)
            }
            val s = AppI18n.current
            onResult(if (ok) s.noticeSkinDeletedFmt(s.skinDisplayName(skin)) else s.noticeSkinDeleteFailed)
        }
    }

    fun updatePetScale(scale: Float) {
        val clamped = scale.coerceIn(AppSettings.MIN_PET_SCALE, AppSettings.MAX_PET_SCALE)
        viewModelScope.launch {
            settingsRepository.setPetScale(clamped)
        }
    }

    fun resetPetPosition(context: Context, onResult: (String) -> Unit) {
        viewModelScope.launch {
            settingsRepository.resetPetPosition()
            petRuntimeState.resetPetPosition(context)
            onResult(AppI18n.current.noticeResetPositionDone)
        }
    }

    // ---------------- Phase 2B Logs & Token Stats ----------------

    fun ensureTokenDateFresh() {
        tokenTracker.ensureDateFresh()
    }

    fun resetTokenStats() {
        tokenTracker.resetAll()
    }

    fun clearLogs() {
        AppLogger.clear()
    }

    fun exportLogsText(onlyWarnError: Boolean): String {
        return AppLogger.exportText(onlyWarnError)
    }
}
