package com.aipet.android.ui.i18n

import androidx.compose.runtime.staticCompositionLocalOf
import com.aipet.android.data.TtsBackend
import com.aipet.android.data.WatchPhase
import com.aipet.android.skin.PetSkinItem

enum class AppLanguage(val code: String) {
    ZH("zh"),
    EN("en");

    val isEnglish: Boolean get() = this == EN

    companion object {
        fun fromCode(code: String?): AppLanguage {
            return if (code.equals("en", ignoreCase = true)) EN else ZH
        }
    }
}

interface AppStrings {
    // Common
    val cancel: String
    val confirm: String
    val save: String
    val delete: String
    val close: String
    val rename: String
    val create: String
    val saveChanges: String
    val saveCurrent: String
    val saveAs: String
    val savedBadge: String
    val unsavedBadge: String

    // TopBar & Navigation
    val switchToLightTheme: String
    val switchToDarkTheme: String
    val switchLanguageDesc: String
    val navHome: String
    val navBrain: String
    val navVoice: String
    val navAppearance: String
    val navLogs: String

    // Unsaved Changes Dialog
    val unsavedDialogTitle: String
    val unsavedDialogBodyFmt: (String) -> String
    val unsavedSaveAndSwitch: String
    val unsavedDiscard: String

    // WatchPhase & TtsBackend
    val watchPhaseIdle: String
    val watchPhaseWatching: String
    val watchPhaseCapturing: String
    val watchPhaseThinking: String
    val watchPhaseSpeaking: String
    val watchPhasePaused: String
    val watchPhaseCircuitBroken: String
    val ttsBackendSystem: String
    val ttsBackendOpenAi: String

    // Home Screen
    val heroTitle: String
    val heroStatusRunning: String
    val heroStatusHidden: String
    val heroStatusStopped: String
    val heroBadgeOnline: String
    val heroBadgeSleep: String
    val btnStopPet: String
    val btnStartPet: String
    val btnGrantAndStartPet: String
    val btnHidePetToNotif: String
    val btnShowPetOnScreen: String
    val autoWatchTitle: String
    val circuitBreakerBanner: String
    val screenPermGranted: String
    val screenPermPending: String
    val personaChipFmt: (String) -> String
    val memoryChipUnlimitedFmt: (Int) -> String
    val memoryChipLimitedFmt: (Int, Int) -> String
    val missingApiKeyChip: String
    val voiceRoastTitle: String
    val silentBubbleTitle: String
    val voiceRoastSubtitleFmt: (String) -> String
    val silentBubbleSubtitle: String
    val btnRoastNow: String
    val permCardTitle: String
    val permAllReady: String
    val permTapRedHint: String
    val permOverlayTitle: String
    val permOverlayDesc: String
    val permNotifTitle: String
    val permNotifDesc: String
    val permBatteryTitle: String
    val permBatteryDesc: String
    val permStatusGranted: String
    val permStatusEnable: String
    val guideTitle: String
    val guideDragTitle: String
    val guideDragDesc: String
    val guideTapTitle: String
    val guideTapDesc: String
    val guideDoubleTapTitle: String
    val guideDoubleTapDesc: String
    val guideChatTitle: String
    val guideChatDesc: String

    // Brain Screen
    val brainSubTabModel: String
    val brainSubTabPersona: String
    val brainApiGuardName: String
    val brainChannelGuardFmt: (String) -> String
    val brainPersonaGuardFmt: (String) -> String
    val apiChannelTitle: String
    val currentChannelCountFmt: (Int) -> String
    val noModelSet: String
    val vlmConfigTitle: String
    val brainBaseUrlLabel: String
    val brainBaseUrlPlaceholder: String
    val apiKeyLabel: String
    val hideKeyDesc: String
    val showKeyDesc: String
    val modelIdLabel: String
    val modelIdPlaceholder: String
    val fetching: String
    val fetchModels: String
    val selectModelCountFmt: (Int) -> String
    val temperatureLabel: String
    val disableThinkingTitle: String
    val disableThinkingOnDesc: String
    val disableThinkingOffDesc: String
    val reasoningEffortLabel: String
    val effortLow: String
    val effortMedium: String
    val effortHigh: String
    val brainTimeoutLabel: String
    val brainTimeoutSupporting: String
    val watchLoopTitle: String
    val watchLoopSummaryFmt: (Int, String, String) -> String
    val memSummaryUnlimitedFmt: (Int) -> String
    val memSummaryLimitedFmt: (Int, Int) -> String
    val collapseDesc: String
    val expandDesc: String
    val watchIntervalLabel: String
    val secondsFmt: (Int) -> String
    val compressWidthLabel: String
    val diffThresholdLabel: String
    val unlimitedMemoryTitle: String
    val unlimitedMemoryOnDescFmt: (Int) -> String
    val unlimitedMemoryOffDescFmt: (Int, Int) -> String
    val unlimitedMemoryTip: String
    val decreaseRoundsDesc: String
    val increaseRoundsDesc: String
    val memoryRoundsLabel: String
    val clearMemoryBtn: String
    val testingVision: String
    val testVisionBtn: String
    val saveAsNewChannelTitle: String
    val newChannelNameLabel: String
    val renameChannelTitle: String
    val newNameLabel: String
    val deleteChannelTitle: String
    val deleteChannelConfirmFmt: (String) -> String
    val chooseModelTitleFmt: (Int) -> String
    val searchModelPlaceholder: String
    val noMatchingModelHint: String
    val personaLibraryTitle: String
    val personaPromptLabel: String
    val savePersonaBtn: String
    val newBtn: String
    val autoAppendFormatTitle: String
    val autoAppendFormatOnDesc: String
    val autoAppendFormatOffDesc: String
    val collapseFormatTemplate: String
    val expandFormatTemplate: String
    val customFormatTemplateLabel: String
    val saveTemplateBtn: String
    val resetDefaultBtn: String
    val newPersonaDialogTitle: String
    val personaNameLabel: String
    val renamePersonaDialogTitle: String
    val deletePersonaDialogTitle: String
    val deletePersonaConfirmFmt: (String) -> String

    // Voice Screen
    val voiceChannelGuardFmt: (String) -> String
    val enableTtsTitle: String
    val currentEngineFmt: (String) -> String
    val silentModeDesc: String
    val globalVolumeLabel: String
    val systemTtsTitle: String
    val refreshTtsDesc: String
    val systemEngineVoiceTitle: String
    val voiceEngineCountFmt: (Int) -> String
    val systemDefaultTagFmt: (String) -> String
    val systemDefaultEngineFallback: String
    val availableVoicesCountFmt: (Int) -> String
    val useEngineDefaultVoice: String
    val selectVoiceHint: String
    val speechRateLabel: String
    val openAiTtsChannelsTitle: String
    val openAiTtsConfigTitle: String
    val ttsBaseUrlLabel: String
    val ttsBaseUrlPlaceholder: String
    val ttsApiKeyLabel: String
    val ttsApiKeyPlaceholder: String
    val ttsModelIdLabel: String
    val ttsModelIdPlaceholder: String
    val ttsVoiceLabel: String
    val ttsVoicePlaceholder: String
    val probingVoices: String
    val fetchVoices: String
    val selectVoiceCountFmt: (Int) -> String
    val presetVoicesCountFmt: (Int) -> String
    val ttsSpeedLabel: String
    val audioFormatLabel: String
    val wavFormatLabel: String
    val mp3FormatLabel: String
    val instructionsLabel: String
    val instructionsPlaceholder: String
    val instructionsSupporting: String
    val ttsTimeoutLabel: String
    val ttsTimeoutSupporting: String
    val voiceTestTitle: String
    val statusSynthesizing: String
    val statusSpeaking: String
    val statusPetLinked: String
    val statusLocalOnly: String
    val testTextLabel: String
    val testTextPlaceholder: String
    val testEmotionLabel: String
    val testEmotionPlaceholder: String
    val synthesizingAudioBtn: String
    val testSpeakAndBubbleBtn: String
    val stopSpeakingDesc: String
    val saveAsNewVoiceChannelTitle: String
    val renameVoiceChannelTitle: String
    val deleteVoiceChannelTitle: String
    val deleteVoiceChannelConfirmFmt: (String) -> String
    val chooseTtsModelTitle: String
    val searchTtsModelPlaceholder: String
    val chooseTtsVoiceTitle: String
    val searchTtsVoicePlaceholder: String
    val pickerCountTitleFmt: (String, Int) -> String
    val noMatchingItemHint: String

    // Appearance Screen
    val petScaleTitle: String
    val petScaleRunningDesc: String
    val petScaleStoppedDesc: String
    val petScaleHint: String
    val resetScale100: String
    val resetPetPos: String
    val skinWallTitleFmt: (Int) -> String
    val skinWallSubtitle: String
    val importSkinBtn: String
    val importSkinToast: String
    val importSkinFormatHint: String
    val skinTipFooter: String
    val deleteSkinTitle: String
    val deleteSkinConfirmFmt: (String) -> String
    val confirmDelete: String
    val skinInUse: String
    val deleteSkinDesc: String
    val builtInDefaultPetName: String
    val skinTagBuiltIn: String
    val skinTagBuiltInWebp: String
    val skinTagGifAnimated: String
    val skinTagWebpAnimated: String

    // Logs Screen & Update Notice Bar
    val tokenStatsTitle: String
    val resetStatsBtn: String
    val sessionCardTitle: String
    val sessionCardSubtitle: String
    val todayCardTitle: String
    val requestsCountFmt: (Int) -> String
    val tokenPrompt: String
    val tokenCompletion: String
    val tokenCache: String
    val tokenReasoning: String
    val realtimeLogsTitle: String
    val autoScrollOn: String
    val autoScrollOff: String
    val copyAllDesc: String
    val clearLogsDesc: String
    val filterAllFmt: (Int) -> String
    val filterWarnErrorFmt: (Int) -> String
    val emptyWarnErrorLogs: String
    val emptyAllLogs: String
    val jumpToLatest: String
    val resetStatsDialogTitle: String
    val resetStatsDialogBody: String
    val confirmReset: String
    val resetStatsDoneMsg: String
    val noLogsToCopy: String
    val copiedLogsCountFmt: (Int) -> String
    val clearedLogsMsg: String
    val updateFoundTitleFmt: (String) -> String
    val updateDownloadBtn: String
    val updateUpToDateFmt: (String) -> String
    val updateCheckingFmt: (String) -> String
    val updateCheckBtn: String
    val updateManualUpToDate: String
    val updateManualFoundFmt: (String) -> String
    val updateManualFailed: String
    val updateOpenLinkFailed: String

    // QuickChatActivity
    val quickChatTitle: String
    val quickChatPlaceholder: String
    val quickChatAttachScreen: String
    val quickChatAttachGrantedDesc: String
    val quickChatAttachMissingDesc: String
    val quickChatSendBtn: String

    // FloatingPetService (Menu & Notifications)
    val menuChat: String
    val menuRoast: String
    val menuPauseWatch: String
    val menuStopBusy: String
    val menuStartWatch: String
    val menuVoiceOn: String
    val menuBubbleOnly: String
    val menuOpenApp: String
    val menuHideToNotif: String
    val notifTitle: String
    val notifHiddenText: String
    val notifHiddenWatchingText: String
    val notifHiddenWatchingWithErrorFmt: (String) -> String
    val notifHiddenTtsErrorFmt: (String) -> String
    val notifReadyText: String
    val notifActionHide: String
    val notifActionShow: String
    val notifActionPauseWatch: String
    val notifActionResumeWatch: String
    val notifActionStop: String
    val notifCircuitBreakerTitle: String
    val modeVoiceOnNotice: String
    val modeBubbleOnlyNotice: String
    val noticeHiddenSilentPaused: String
    val noticeHiddenVoiceStealth: String

    // WatchCoordinator & Runtime Notices
    val watchDetailWatchingFmt: (Int) -> String
    val watchDetailCapturing: String
    val watchDetailThinking: String
    val watchDetailSpeaking: String
    val watchDetailCircuitBrokenFmt: (Int) -> String
    val watchDetailPausedScreenOff: String
    val watchDetailPausedInteractive: String
    val watchDetailPaused: String
    val watchDetailIdleRunning: String
    val watchDetailIdleStopped: String
    val watchDetailNoApiKey: String
    val watchDetailProjectionStopped: String
    val watchDetailCapturingRoast: String
    val watchDetailCheckingDiff: String
    val watchDetailAttachingScreenshot: String
    val watchDetailThinkingReply: String
    val watchDetailSilentBubble: String
    val watchDetailSynthesizing: String
    val busyTipMessage: String
    val noticeNoActiveTask: String
    val noticeTaskCancelled: String
    val noticeProjectionStopped: String
    val noticeNoScreenPermForAuto: String
    val noticeFillApiKeyForAuto: String
    val noticeAutoWatchStartedFmt: (Int) -> String
    val noticeAutoWatchPaused: String
    val noticeNoScreenPermForRoast: String
    val tipGrantScreenFirst: String
    val noticeFillApiKey: String
    val tipFillApiKey: String
    val noticeFillApiKeyForChat: String
    val noticeChatQueuedFmt: (Int) -> String
    val noticeMemoryCleared: String
    val noticeTtsFallbackFmt: (String) -> String
    val noticeTtsTimeout: String
    val noticeAutoWatchErrorFmt: (Int, Int, String) -> String
    val noticeCircuitBreakerFmt: (Int, String) -> String
    val bubbleCircuitBreakerFmt: (Int) -> String
    val bubbleRoastTimeoutFmt: (String) -> String
    val bubbleRoastFailFmt: (String) -> String
    val bubbleChatTimeoutFmt: (String) -> String
    val bubbleChatFailFmt: (String) -> String
    val noticeRoastTimeoutFmt: (String) -> String
    val noticeRoastFailFmt: (String) -> String
    val noticeChatTimeoutFmt: (String) -> String
    val noticeChatFailFmt: (String) -> String
    val noticeProjectionDenied: String
    val noticeFgsUpgradeFailed: String
    val noticeProjectionHandleFailed: String
    val noticeCaptureStartFailedFmt: (String) -> String
    val noticeTtsTestErrorFmt: (String) -> String
    val noticeTtsTestFallbackFmt: (String) -> String

    // MainViewModel & AiPetApp Snackbar Notices
    val noticeOverlayPermRequired: String
    val noticePetStarted: String
    val noticePetStopped: String
    val noticeHomeVoiceOn: String
    val noticeHomeBubbleOnly: String
    val noticeFillApiKeyInBrain: String
    val noticeFillApiKeyForVision: String
    val noticeChannelNameEmpty: String
    val noticeChannelSavedFmt: (String) -> String
    val noticeChannelSwitchedFmt: (String) -> String
    val noticeRenamedFmt: (String) -> String
    val noticeRenameFailed: String
    val noticeChannelDeletedFmt: (String) -> String
    val noticeKeepAtLeastOneChannel: String
    val noticePresetNameEmpty: String
    val noticePresetSavedFmt: (String) -> String
    val noticePresetRenamedFmt: (String) -> String
    val noticePresetDeletedFmt: (String) -> String
    val noticeKeepAtLeastOnePreset: String
    val noticeFormatTemplateSaved: String
    val noticeFormatTemplateReset: String
    val noticeVoiceChannelNameEmpty: String
    val noticeVoiceChannelSavedFmt: (String) -> String
    val noticeVoiceChannelSwitchedFmt: (String) -> String
    val noticeVoiceChannelRenamedFmt: (String) -> String
    val noticeVoiceChannelDeletedFmt: (String) -> String
    val noticeKeepAtLeastOneVoiceChannel: String
    val noticeVoiceTestLocalStarted: String
    val noticeSwitchedSkinFmt: (String) -> String
    val noticeSkinImportedFmt: (String, String) -> String
    val noticeSkinImportFailedFmt: (String) -> String
    val noticeSkinDeletedFmt: (String) -> String
    val noticeSkinDeleteFailed: String
    val noticeResetPositionDone: String

    // Fetch & Vision Test Statuses
    val statusModelsCachedFmt: (Int) -> String
    val statusFetchingModels: String
    val statusModelsFetchedFmt: (Int) -> String
    val statusFetchModelsFailed: String
    val statusFetchingTtsModels: String
    val statusTtsModelsFetchedFmt: (Int) -> String
    val statusFetchTtsModelsFailed: String
    val statusVoicesCachedFmt: (Int) -> String
    val statusProbingVoices: String
    val statusVoicesProbedFmt: (Int) -> String
    val statusVoicesFallbackNote: String
    val statusProbeVoicesFailed: String
    val systemTtsInitializing: String
    val systemTtsReadyFmt: (String, Int) -> String
    val systemTtsUnavailable: String
    val visionTestNoPerm: String
    val visionTestRunning: String
    val visionTestNeedKey: String
    val visionTestTimeoutFmt: (String) -> String
    val visionTestFailFmt: (String) -> String

    // Endpoint Preview
    val endpointPrefix: String
    val endpointRawSuffix: String
    val endpointInvalid: String
    val endpointEnterBaseUrl: String
    val endpointEnterValidBeforeHash: String
    val endpointStartWithHttp: String
    fun watchPhaseLabel(phase: WatchPhase): String = when (phase) {
        WatchPhase.IDLE -> watchPhaseIdle
        WatchPhase.WATCHING -> watchPhaseWatching
        WatchPhase.CAPTURING -> watchPhaseCapturing
        WatchPhase.THINKING -> watchPhaseThinking
        WatchPhase.SPEAKING -> watchPhaseSpeaking
        WatchPhase.PAUSED -> watchPhasePaused
        WatchPhase.CIRCUIT_BROKEN -> watchPhaseCircuitBroken
    }

    fun ttsBackendLabel(backend: TtsBackend): String = when (backend) {
        TtsBackend.SYSTEM -> ttsBackendSystem
        TtsBackend.OPENAI -> ttsBackendOpenAi
    }

    fun skinDisplayName(skin: PetSkinItem): String {
        return if (skin.usesBuiltInCanvas) builtInDefaultPetName else skin.displayName
    }

    fun skinFormatTag(skin: PetSkinItem): String = when {
        skin.usesBuiltInCanvas -> skinTagBuiltIn
        skin.id == PetSkinItem.BUILT_IN_MISS_ID -> skinTagBuiltInWebp
        skin.formatTag == "GIF 动图" -> skinTagGifAnimated
        skin.formatTag == "WEBP 动图" -> skinTagWebpAnimated
        else -> skin.formatTag
    }
}

object ZhStrings : AppStrings {
    // Common
    override val cancel = "取消"
    override val confirm = "确定"
    override val save = "保存"
    override val delete = "删除"
    override val close = "关闭"
    override val rename = "重命名"
    override val create = "创建"
    override val saveChanges = "保存修改"
    override val saveCurrent = "保存当前"
    override val saveAs = "另存为"
    override val savedBadge = "已保存"
    override val unsavedBadge = "未保存"

    // TopBar & Navigation
    override val switchToLightTheme = "切换浅色主题"
    override val switchToDarkTheme = "切换深色主题"
    override val switchLanguageDesc = "切换中英文界面"
    override val navHome = "首页"
    override val navBrain = "大脑"
    override val navVoice = "语音"
    override val navAppearance = "外观"
    override val navLogs = "日志"

    // Unsaved Changes Dialog
    override val unsavedDialogTitle = "存在未保存的修改"
    override val unsavedDialogBodyFmt: (String) -> String = { section -> "「$section」中有尚未保存的更改，切换前是否保存？" }
    override val unsavedSaveAndSwitch = "保存并切换"
    override val unsavedDiscard = "放弃修改"

    // WatchPhase & TtsBackend
    override val watchPhaseIdle = "待机"
    override val watchPhaseWatching = "自动看屏中"
    override val watchPhaseCapturing = "截屏检测中"
    override val watchPhaseThinking = "大脑思考中"
    override val watchPhaseSpeaking = "语音播报中"
    override val watchPhasePaused = "已暂停"
    override val watchPhaseCircuitBroken = "连错熔断暂停"
    override val ttsBackendSystem = "系统原生离线"
    override val ttsBackendOpenAi = "OpenAI 兼容 API"

    // Home Screen
    override val heroTitle = "悬浮桌宠控制台"
    override val heroStatusRunning = "状态：运行中 · 桌宠正在屏幕陪伴你"
    override val heroStatusHidden = "状态：后台常驻 · 小人已隐藏进通知栏"
    override val heroStatusStopped = "状态：未启动 · 点击下方按钮召唤桌宠"
    override val heroBadgeOnline = "在线"
    override val heroBadgeSleep = "休眠"
    override val btnStopPet = "关闭悬浮桌宠"
    override val btnStartPet = "启动悬浮桌宠"
    override val btnGrantAndStartPet = "开启悬浮窗权限并启动"
    override val btnHidePetToNotif = "暂时隐藏小人进通知栏"
    override val btnShowPetOnScreen = "立即在屏幕上显示小人"
    override val autoWatchTitle = "自动看屏吐槽"
    override val circuitBreakerBanner = "连续报错触发防风控熔断，已自动暂停看屏。检查网络或 API Key 后可重新打开开关恢复。"
    override val screenPermGranted = "录屏已授权"
    override val screenPermPending = "录屏待授权"
    override val personaChipFmt: (String) -> String = { name -> "人设：$name" }
    override val memoryChipUnlimitedFmt: (Int) -> String = { count -> "记忆 $count 轮 (∞)" }
    override val memoryChipLimitedFmt: (Int, Int) -> String = { count, limit -> "记忆 $count/$limit 轮" }
    override val missingApiKeyChip = "未填 Key"
    override val voiceRoastTitle = "连接语音模型吐槽"
    override val silentBubbleTitle = "仅气泡静音吐槽"
    override val voiceRoastSubtitleFmt: (String) -> String = { backend -> "当前引擎：$backend · 与气泡同步发声" }
    override val silentBubbleSubtitle = "跳过 TTS 合成，拿到回复零延迟弹出头顶气泡"
    override val btnRoastNow = "立刻看屏吐槽一次"
    override val permCardTitle = "权限体检卡片"
    override val permAllReady = "全部 3 项关键权限均已就绪"
    override val permTapRedHint = "点击红灯项直达系统设置页开启"
    override val permOverlayTitle = "悬浮窗权限"
    override val permOverlayDesc = "允许桌宠显示在其他应用与桌面之上"
    override val permNotifTitle = "通知权限"
    override val permNotifDesc = "Android 13+ 前台服务保活与快捷按钮必需"
    override val permBatteryTitle = "忽略电池优化"
    override val permBatteryDesc = "防止国产手机系统后台查杀桌宠进程"
    override val permStatusGranted = "已开启"
    override val permStatusEnable = "去开启"
    override val guideTitle = "桌宠交互指南"
    override val guideDragTitle = "自由拖拽"
    override val guideDragDesc = "按住小人带微震动与轻柔左右摇晃反馈，拖动至屏幕任意位置松手回弹，自动遮罩不触发误看屏。"
    override val guideTapTitle = "单击小人"
    override val guideTapDesc = "在身旁弹出迷你胶囊菜单（💬 对话 / 👀 吐槽 / ⏸️ 暂停看屏 / 🔊 语音·🔇 仅气泡 / ⚙️ 打开后台 / 🙈 隐藏进通知栏），弹出期间自动临时挂起看屏。"
    override val guideDoubleTapTitle = "双击小人"
    override val guideDoubleTapDesc = "跳过变化阈值，立刻截取当前屏幕交由多模态大脑实时吐槽并语音播报。"
    override val guideChatTitle = "悬浮主动对话"
    override val guideChatDesc = "点胶囊菜单 💬 对话拉起无缝软键盘弹窗，支持附带当前截图或纯文字速聊。"

    // Brain Screen
    override val brainSubTabModel = "模型与看屏"
    override val brainSubTabPersona = "人设预设"
    override val brainApiGuardName = "大脑 API 配置"
    override val brainChannelGuardFmt: (String) -> String = { name -> "大脑渠道「$name」" }
    override val brainPersonaGuardFmt: (String) -> String = { name -> "人设「$name」" }
    override val apiChannelTitle = "API 渠道管理"
    override val currentChannelCountFmt: (Int) -> String = { n -> "当前渠道（共 $n 套）" }
    override val noModelSet = "未设模型"
    override val vlmConfigTitle = "多模态大模型配置"
    override val brainBaseUrlLabel = "Base URL（支持智能补全，末尾加 # 直连）"
    override val brainBaseUrlPlaceholder = "例如 https://api.deepseek.com 或 .../api/v3"
    override val apiKeyLabel = "API Key"
    override val hideKeyDesc = "隐藏 Key"
    override val showKeyDesc = "显示 Key"
    override val modelIdLabel = "模型 ID（支持手动输入或搜索选取）"
    override val modelIdPlaceholder = "例如 deepseek-chat / qwen-vl-max / gpt-4o-mini"
    override val fetching = "获取中..."
    override val fetchModels = "获取模型"
    override val selectModelCountFmt: (Int) -> String = { n -> "选择模型 ($n)" }
    override val temperatureLabel = "随机度 Temperature"
    override val disableThinkingTitle = "关闭思考模式（适配 DeepSeek）"
    override val disableThinkingOnDesc = "请求附带 thinking=disabled，响应更快；不支持该字段的渠道遇 400 自动降级重试"
    override val disableThinkingOffDesc = "已开启深度思考：自动放开 max_tokens，如思考较慢可调大下方请求超时"
    override val reasoningEffortLabel = "思考强度（reasoning_effort）"
    override val effortLow = "低 (low)"
    override val effortMedium = "中 (medium)"
    override val effortHigh = "高 (high)"
    override val brainTimeoutLabel = "请求超时 (秒)"
    override val brainTimeoutSupporting = "默认 60 秒，允许范围 10 ~ 600 秒（同步联动看门狗与保活锁上限）"
    override val watchLoopTitle = "看屏循环与画面变化检测"
    override val watchLoopSummaryFmt: (Int, String, String) -> String = { sec, threshold, mem -> "每 ${sec}s · 阈值 $threshold · $mem" }
    override val memSummaryUnlimitedFmt: (Int) -> String = { count -> "记忆 $count 轮 (无限制)" }
    override val memSummaryLimitedFmt: (Int, Int) -> String = { count, limit -> "记忆 $count/$limit 轮" }
    override val collapseDesc = "收起"
    override val expandDesc = "展开"
    override val watchIntervalLabel = "看屏检测间隔"
    override val secondsFmt: (Int) -> String = { sec -> "$sec 秒" }
    override val compressWidthLabel = "截图压缩最大宽度（纯内存处理）"
    override val diffThresholdLabel = "画面变化触发阈值（自动忽略小人与气泡）"
    override val unlimitedMemoryTitle = "无限制记忆"
    override val unlimitedMemoryOnDescFmt: (Int) -> String = { count -> "保留完整会话历史不截断（当前已记忆 $count 轮）" }
    override val unlimitedMemoryOffDescFmt: (Int, Int) -> String = { count, limit -> "按下方指定轮数截断（当前 $count/$limit 轮）" }
    override val unlimitedMemoryTip = "提示：历史记录越长，单次请求消耗的 Token 越多，可随时点击「清空记忆」重置"
    override val decreaseRoundsDesc = "减少轮数"
    override val increaseRoundsDesc = "增加轮数"
    override val memoryRoundsLabel = "记忆轮数（0 = 不带记忆，无上限）"
    override val clearMemoryBtn = "清空记忆"
    override val testingVision = "识图中..."
    override val testVisionBtn = "测试识图"
    override val saveAsNewChannelTitle = "另存为新渠道"
    override val newChannelNameLabel = "新渠道名称"
    override val renameChannelTitle = "重命名渠道"
    override val newNameLabel = "新名称"
    override val deleteChannelTitle = "删除渠道"
    override val deleteChannelConfirmFmt: (String) -> String = { name -> "确定要删除渠道「$name」吗？" }
    override val chooseModelTitleFmt: (Int) -> String = { n -> "选择模型（共 $n 个）" }
    override val searchModelPlaceholder = "输入关键词模糊搜索，如 vl / flash / 4o"
    override val noMatchingModelHint = "没有匹配的模型，也可关闭弹窗后直接手动输入模型 ID。"
    override val personaLibraryTitle = "人设预设库"
    override val personaPromptLabel = "当前人设提示词（System Prompt）"
    override val savePersonaBtn = "保存人设"
    override val newBtn = "新建"
    override val autoAppendFormatTitle = "自动附加输出格式要求"
    override val autoAppendFormatOnDesc = "已开启：若人设未写 JSON 要求，将自动拼接下方格式模板以解析台词、语气与动作"
    override val autoAppendFormatOffDesc = "已关闭：严格按人设原文发送，不附加任何隐藏 JSON 约束；纯文本回复将直接自然朗读"
    override val collapseFormatTemplate = "收起自定义格式模板"
    override val expandFormatTemplate = "展开编辑默认 JSON 格式模板"
    override val customFormatTemplateLabel = "自定义附加格式模板"
    override val saveTemplateBtn = "保存模板"
    override val resetDefaultBtn = "恢复默认"
    override val newPersonaDialogTitle = "新建人设预设"
    override val personaNameLabel = "人设名称"
    override val renamePersonaDialogTitle = "重命名人设"
    override val deletePersonaDialogTitle = "删除人设"
    override val deletePersonaConfirmFmt: (String) -> String = { name -> "确定要删除人设「$name」吗？" }

    // Voice Screen
    override val voiceChannelGuardFmt: (String) -> String = { name -> "语音渠道「$name」" }
    override val enableTtsTitle = "启用语音合成"
    override val currentEngineFmt: (String) -> String = { label -> "当前引擎：$label" }
    override val silentModeDesc = "静音模式：跳过语音合成，只弹头顶气泡，响应更快"
    override val globalVolumeLabel = "语音音量（全局生效）"
    override val systemTtsTitle = "Android 系统原生语音（离线兜底）"
    override val refreshTtsDesc = "刷新语音引擎"
    override val systemEngineVoiceTitle = "原生引擎与音色"
    override val voiceEngineCountFmt: (Int) -> String = { n -> "语音引擎（共 $n 个）" }
    override val systemDefaultTagFmt: (String) -> String = { label -> "$label（系统默认）" }
    override val systemDefaultEngineFallback = "系统默认语音引擎"
    override val availableVoicesCountFmt: (Int) -> String = { n -> "可用音色（共 $n 个，中文离线优先）" }
    override val useEngineDefaultVoice = "使用引擎默认音色"
    override val selectVoiceHint = "请选择音色"
    override val speechRateLabel = "语速"
    override val openAiTtsChannelsTitle = "OpenAI TTS 渠道方案"
    override val openAiTtsConfigTitle = "OpenAI 兼容 TTS 接口配置"
    override val ttsBaseUrlLabel = "Base URL（自动补全 /v1/audio/speech，末尾 # 直连）"
    override val ttsBaseUrlPlaceholder = "如 http://192.168.1.10:9880 或 https://api.openai.com"
    override val ttsApiKeyLabel = "API Key（本地免密 CosyVoice 可留空）"
    override val ttsApiKeyPlaceholder = "留空时不发送 Authorization 请求头"
    override val ttsModelIdLabel = "语音模型 ID（可手输或拉取后搜索）"
    override val ttsModelIdPlaceholder = "如 gpt-4o-mini-tts / Fun-CosyVoice3-0.5B"
    override val ttsVoiceLabel = "音色 Voice（支持探测或直接手动输入）"
    override val ttsVoicePlaceholder = "如 alloy / 你的 CosyVoice 角色名"
    override val probingVoices = "探测中..."
    override val fetchVoices = "获取音色"
    override val selectVoiceCountFmt: (Int) -> String = { n -> "选择音色 ($n)" }
    override val presetVoicesCountFmt: (Int) -> String = { n -> "预设音色 ($n)" }
    override val ttsSpeedLabel = "语速 (speed)"
    override val audioFormatLabel = "返回音频格式（response_format）"
    override val wavFormatLabel = "WAV（无损/低延迟）"
    override val mp3FormatLabel = "MP3（默认/省流量）"
    override val instructionsLabel = "情绪指令模板 instructions（可选）"
    override val instructionsPlaceholder = "留空不传；填 {emotion} 自动替换 VLM 语气词，如：请用{emotion}的语气朗读"
    override val instructionsSupporting = "若接口返回 400/422 将自动移除 instructions 重试一次。"
    override val ttsTimeoutLabel = "请求超时 (秒)"
    override val ttsTimeoutSupporting = "默认 180 秒，允许范围 10 ~ 600 秒（适配本地模型冷启动与长句合成，自动联动看门狗）"
    override val voiceTestTitle = "发声与桌宠冒泡测试"
    override val statusSynthesizing = "音频合成中..."
    override val statusSpeaking = "播报中..."
    override val statusPetLinked = "桌宠联动已就绪"
    override val statusLocalOnly = "仅本地发声"
    override val testTextLabel = "测试朗读台词"
    override val testTextPlaceholder = "输入一句想让 AIpet 朗读并冒泡的话..."
    override val testEmotionLabel = "可选测试情绪词（注入 {emotion}）"
    override val testEmotionPlaceholder = "例如：俏皮调侃 / 开心雀跃 / 温柔鼓励（可留空）"
    override val synthesizingAudioBtn = "正在合成音频..."
    override val testSpeakAndBubbleBtn = "测试发声并冒泡"
    override val stopSpeakingDesc = "停止播报"
    override val saveAsNewVoiceChannelTitle = "另存为新语音渠道"
    override val renameVoiceChannelTitle = "重命名语音渠道"
    override val deleteVoiceChannelTitle = "删除语音渠道"
    override val deleteVoiceChannelConfirmFmt: (String) -> String = { name -> "确定要删除语音渠道「$name」吗？" }
    override val chooseTtsModelTitle = "选择 TTS 模型"
    override val searchTtsModelPlaceholder = "输入关键词模糊搜索，如 cosy / tts / fish"
    override val chooseTtsVoiceTitle = "选择音色 Voice"
    override val searchTtsVoicePlaceholder = "输入关键词模糊搜索音色名"
    override val pickerCountTitleFmt: (String, Int) -> String = { title, n -> "$title（共 $n 项）" }
    override val noMatchingItemHint = "没有匹配项，也可关闭弹窗后直接手动输入。"

    // Appearance Screen
    override val petScaleTitle = "小人缩放大小"
    override val petScaleRunningDesc = "拖动滑块桌面小人实时同步缩放"
    override val petScaleStoppedDesc = "启动悬浮桌宠后可实时预览缩放效果"
    override val petScaleHint = "50% ~ 400% · 支持小人半藏贴边，头顶气泡与防自拍遮罩自动适配"
    override val resetScale100 = "重置 100%"
    override val resetPetPos = "复位小人位置"
    override val skinWallTitleFmt: (Int) -> String = { n -> "立绘墙（共 $n 套）" }
    override val skinWallSubtitle = "点击下方任意卡片即可实时热切换桌面小人形象"
    override val importSkinBtn = "导入立绘"
    override val importSkinToast = "仅支持选择 PNG / GIF / WebP，JPG 等其他格式不可选"
    override val importSkinFormatHint = "仅支持 PNG / GIF / WebP 格式，相册中其他格式（如 JPG）将显示为灰色不可选"
    override val skinTipFooter = "提示：导入的立绘会自动安全复制到 App 私有目录（filesDir/skins/），重启手机后依然有效。静态 PNG 自动保留柔和呼吸与说话弹跳动效，GIF/WebP 动图流畅循环播放。"
    override val deleteSkinTitle = "删除立绘"
    override val deleteSkinConfirmFmt: (String) -> String = { name -> "确定要删除自定义立绘「$name」吗？删除后将从 App 私有目录移除。" }
    override val confirmDelete = "确认删除"
    override val skinInUse = "使用中"
    override val deleteSkinDesc = "删除立绘"
    override val builtInDefaultPetName = "默认动态占位小人"
    override val skinTagBuiltIn = "内置"
    override val skinTagBuiltInWebp = "内置 · WEBP"
    override val skinTagGifAnimated = "GIF 动图"
    override val skinTagWebpAnimated = "WEBP 动图"

    // Logs Screen & Update Notice Bar
    override val tokenStatsTitle = "Token 消耗统计"
    override val resetStatsBtn = "重置统计"
    override val sessionCardTitle = "本次会话"
    override val sessionCardSubtitle = "内存实时统计"
    override val todayCardTitle = "今日累计"
    override val requestsCountFmt: (Int) -> String = { n -> "$n 次" }
    override val tokenPrompt = "输入"
    override val tokenCompletion = "输出"
    override val tokenCache = "缓存"
    override val tokenReasoning = "思考"
    override val realtimeLogsTitle = "实时运行日志"
    override val autoScrollOn = "自动滚动"
    override val autoScrollOff = "滚动已关"
    override val copyAllDesc = "复制全部"
    override val clearLogsDesc = "清空日志"
    override val filterAllFmt: (Int) -> String = { n -> "全部 ($n)" }
    override val filterWarnErrorFmt: (Int) -> String = { n -> "仅警告与错误 ($n)" }
    override val emptyWarnErrorLogs = "暂无警告或错误日志 ✨"
    override val emptyAllLogs = "暂无运行日志，启动桌宠或触发看屏/语音后将在此实时显示"
    override val jumpToLatest = "最新"
    override val resetStatsDialogTitle = "重置 Token 统计"
    override val resetStatsDialogBody = "确定要清零「本次会话」和「今日累计」的 Token 消耗统计吗？此操作不会影响历史日志。"
    override val confirmReset = "确认重置"
    override val resetStatsDoneMsg = "已重置 Token 消耗统计"
    override val noLogsToCopy = "当前没有可复制的日志"
    override val copiedLogsCountFmt: (Int) -> String = { n -> "已复制 $n 条日志到剪贴板" }
    override val clearedLogsMsg = "已清空内存日志"
    override val updateFoundTitleFmt: (String) -> String = { ver -> "🎉 发现新版本 v$ver" }
    override val updateDownloadBtn = "前往下载"
    override val updateUpToDateFmt: (String) -> String = { ver -> "v$ver · 已是最新" }
    override val updateCheckingFmt: (String) -> String = { ver -> "v$ver · 正在检查更新..." }
    override val updateCheckBtn = "检查更新"
    override val updateManualUpToDate = "当前已是最新版本"
    override val updateManualFoundFmt: (String) -> String = { ver -> "发现新版本 v$ver！" }
    override val updateManualFailed = "检查更新失败，请检查网络后重试"
    override val updateOpenLinkFailed = "无法打开浏览器链接"

    // QuickChatActivity
    override val quickChatTitle = "💬 和桌宠聊一句"
    override val quickChatPlaceholder = "输入你想对桌宠说的话..."
    override val quickChatAttachScreen = "附带当前屏幕截图"
    override val quickChatAttachGrantedDesc = "已授权录屏，发送后自动看屏回应"
    override val quickChatAttachMissingDesc = "未授权录屏，取消勾选可纯文字速聊"
    override val quickChatSendBtn = "发送"

    // FloatingPetService
    override val menuChat = "💬 对话"
    override val menuRoast = "👀 吐槽"
    override val menuPauseWatch = "⏸️ 暂停看屏"
    override val menuStopBusy = "⏹️ 停止思考/说话"
    override val menuStartWatch = "▶️ 开启看屏"
    override val menuVoiceOn = "🔊 语音"
    override val menuBubbleOnly = "🔇 仅气泡"
    override val menuOpenApp = "⚙️ 打开后台"
    override val menuHideToNotif = "🙈 隐藏进通知栏"
    override val notifTitle = "AIpet 桌宠运行中"
    override val notifHiddenText = "小人已藏进通知栏 · 点击“显示小人”唤回"
    override val notifHiddenWatchingText = "👀 隐身自动看屏中"
    override val notifHiddenWatchingWithErrorFmt: (String) -> String = { err -> "👀 隐身自动看屏中 · ⚠️ 语音异常：$err" }
    override val notifHiddenTtsErrorFmt: (String) -> String = { err -> "⚠️ 后台语音播报异常：$err" }
    override val notifReadyText = "悬浮桌宠已就绪 · 单击菜单 / 双击看屏吐槽"
    override val notifActionHide = "隐藏小人"
    override val notifActionShow = "显示小人"
    override val notifActionPauseWatch = "暂停看屏"
    override val notifActionResumeWatch = "恢复看屏"
    override val notifActionStop = "关闭服务"
    override val notifCircuitBreakerTitle = "AIpet 自动看屏已熔断暂停"
    override val modeVoiceOnNotice = "已开启语音播报模式"
    override val modeBubbleOnlyNotice = "已切换为仅气泡静音模式"
    override val noticeHiddenSilentPaused = "纯气泡静音模式下隐藏小人，已暂停自动看屏（显示小人后自动恢复）"
    override val noticeHiddenVoiceStealth = "已隐藏小人，进入后台隐身语音看屏模式（可在通知栏随时暂停或唤回）"

    // WatchCoordinator & Runtime Notices
    override val watchDetailWatchingFmt: (Int) -> String = { sec -> "自动看屏中 · 每 ${sec}s 检测" }
    override val watchDetailCapturing = "正在截屏检测..."
    override val watchDetailThinking = "大脑思考中..."
    override val watchDetailSpeaking = "语音播报中..."
    override val watchDetailCircuitBrokenFmt: (Int) -> String = { limit -> "连续报错 $limit 次已熔断暂停" }
    override val watchDetailPausedScreenOff = "熄屏/锁屏中已暂停（解锁自动恢复）"
    override val watchDetailPausedInteractive = "交互中临时挂起（关闭弹窗自动恢复）"
    override val watchDetailPaused = "自动看屏已暂停"
    override val watchDetailIdleRunning = "桌宠待机中（未开启自动看屏）"
    override val watchDetailIdleStopped = "悬浮桌宠未启动"
    override val watchDetailNoApiKey = "待填写 API Key"
    override val watchDetailProjectionStopped = "屏幕共享已停止"
    override val watchDetailCapturingRoast = "正在看屏截屏..."
    override val watchDetailCheckingDiff = "正在检测画面变化..."
    override val watchDetailAttachingScreenshot = "正在附带当前屏幕截图..."
    override val watchDetailThinkingReply = "桌宠思考回复中..."
    override val watchDetailSilentBubble = "纯气泡展示中（静音）"
    override val watchDetailSynthesizing = "语音合成中..."
    override val busyTipMessage = "桌宠正在思考或说话中，请稍后再试~"
    override val noticeNoActiveTask = "当前没有进行中的任务"
    override val noticeTaskCancelled = "已打断当前任务，桌宠已恢复待机~"
    override val noticeProjectionStopped = "系统屏幕共享已停止，自动看屏已安全关闭。"
    override val noticeNoScreenPermForAuto = "尚未获取屏幕共享授权，无法开启自动看屏。"
    override val noticeFillApiKeyForAuto = "请先在「大脑」页面填写 API Key 后再开启自动看屏。"
    override val noticeAutoWatchStartedFmt: (Int) -> String = { sec -> "已开启自动看屏（每 $sec 秒检测一次）" }
    override val noticeAutoWatchPaused = "已暂停自动看屏"
    override val noticeNoScreenPermForRoast = "尚未获取屏幕共享授权，无法看屏吐槽。"
    override val tipGrantScreenFirst = "请先授权屏幕共享再双击哦~"
    override val noticeFillApiKey = "请先在「大脑」页面填写 API Key。"
    override val tipFillApiKey = "请先填写大脑 API Key~"
    override val noticeFillApiKeyForChat = "请先在「大脑」页面填写 API Key 才能对话。"
    override val noticeChatQueuedFmt: (Int) -> String = { pos -> "桌宠正忙，已将你的消息加入优先回复队列（第 $pos 条）" }
    override val noticeMemoryCleared = "已清空短期交互记忆，接下来将开启全新话题。"
    override val noticeTtsFallbackFmt: (String) -> String = { err -> "语音合成异常（已降级展示气泡）：$err" }
    override val noticeTtsTimeout = "语音播报超时，已自动恢复待机"
    override val noticeAutoWatchErrorFmt: (Int, Int, String) -> String = { cur, limit, err -> "自动看屏连续失败 $cur/$limit 次（满 $limit 次将自动熔断暂停）：$err" }
    override val noticeCircuitBreakerFmt: (Int, String) -> String = { limit, err -> "自动看屏连续报错 $limit 次，已自动熔断暂停以防风控（$err）" }
    override val bubbleCircuitBreakerFmt: (Int) -> String = { limit -> "⚠️ 连续报错 $limit 次，我先暂停看屏休息一下哦~" }
    override val bubbleRoastTimeoutFmt: (String) -> String = { err -> "呜哇，刚刚思考超时啦：$err" }
    override val bubbleRoastFailFmt: (String) -> String = { err -> "呜哇，刚刚脑子卡壳啦：$err" }
    override val bubbleChatTimeoutFmt: (String) -> String = { err -> "回复超时啦：$err" }
    override val bubbleChatFailFmt: (String) -> String = { err -> "回复出错啦：$err" }
    override val noticeRoastTimeoutFmt: (String) -> String = { err -> "看屏吐槽超时：$err" }
    override val noticeRoastFailFmt: (String) -> String = { err -> "看屏吐槽失败：$err" }
    override val noticeChatTimeoutFmt: (String) -> String = { err -> "主动对话超时：$err" }
    override val noticeChatFailFmt: (String) -> String = { err -> "主动对话失败：$err" }
    override val noticeProjectionDenied = "屏幕共享授权未通过。"
    override val noticeFgsUpgradeFailed = "无法升级前台服务权限以启用看屏，请检查通知权限。"
    override val noticeProjectionHandleFailed = "获取系统屏幕共享句柄失败，请重试。"
    override val noticeCaptureStartFailedFmt: (String) -> String = { err -> "启动屏幕捕获引擎失败：$err" }
    override val noticeTtsTestErrorFmt: (String) -> String = { err -> "语音测试异常：$err" }
    override val noticeTtsTestFallbackFmt: (String) -> String = { err -> "语音测试异常（已降级冒泡）：$err" }

    // MainViewModel & AiPetApp Notices
    override val noticeOverlayPermRequired = "请先开启「悬浮窗权限」，返回后即可一键召唤桌宠"
    override val noticePetStarted = "悬浮桌宠已启动！返回桌面或切换其他应用也能看到它"
    override val noticePetStopped = "已关闭悬浮桌宠服务"
    override val noticeHomeVoiceOn = "已开启语音播报吐槽"
    override val noticeHomeBubbleOnly = "已切换为仅气泡静音吐槽模式"
    override val noticeFillApiKeyInBrain = "请先前往「大脑」页面填写并保存 API Key。"
    override val noticeFillApiKeyForVision = "请先在输入框填写 API Key 后再测试识图。"
    override val noticeChannelNameEmpty = "渠道名称不能为空"
    override val noticeChannelSavedFmt: (String) -> String = { name -> "已保存渠道「$name」" }
    override val noticeChannelSwitchedFmt: (String) -> String = { name -> "已切换至渠道「$name」" }
    override val noticeRenamedFmt: (String) -> String = { name -> "已重命名为「$name」" }
    override val noticeRenameFailed = "重命名失败（名称为空或已存在）"
    override val noticeChannelDeletedFmt: (String) -> String = { name -> "已删除渠道「$name」" }
    override val noticeKeepAtLeastOneChannel = "至少保留一个渠道，无法删除"
    override val noticePresetNameEmpty = "人设名称不能为空"
    override val noticePresetSavedFmt: (String) -> String = { name -> "已保存人设「$name」" }
    override val noticePresetRenamedFmt: (String) -> String = { name -> "人设已重命名为「$name」" }
    override val noticePresetDeletedFmt: (String) -> String = { name -> "已删除人设「$name」" }
    override val noticeKeepAtLeastOnePreset = "至少保留一套人设，无法删除"
    override val noticeFormatTemplateSaved = "已保存自定义输出格式模板"
    override val noticeFormatTemplateReset = "已恢复默认 JSON 输出格式模板"
    override val noticeVoiceChannelNameEmpty = "语音渠道名称不能为空"
    override val noticeVoiceChannelSavedFmt: (String) -> String = { name -> "已保存语音渠道「$name」" }
    override val noticeVoiceChannelSwitchedFmt: (String) -> String = { name -> "已切换至语音渠道「$name」" }
    override val noticeVoiceChannelRenamedFmt: (String) -> String = { name -> "语音渠道已重命名为「$name」" }
    override val noticeVoiceChannelDeletedFmt: (String) -> String = { name -> "已删除语音渠道「$name」" }
    override val noticeKeepAtLeastOneVoiceChannel = "至少保留一个语音渠道，无法删除"
    override val noticeVoiceTestLocalStarted = "已开始语音测试（在首页启动悬浮桌宠后可同步头顶冒泡）"
    override val noticeSwitchedSkinFmt: (String) -> String = { name -> "已切换桌宠形象：$name" }
    override val noticeSkinImportedFmt: (String, String) -> String = { name, tag -> "已导入并切换至「$name」($tag)" }
    override val noticeSkinImportFailedFmt: (String) -> String = { err -> "导入失败：$err" }
    override val noticeSkinDeletedFmt: (String) -> String = { name -> "已删除立绘「$name」" }
    override val noticeSkinDeleteFailed = "删除立绘失败"
    override val noticeResetPositionDone = "已将小人复位至默认舒适位置"

    // Fetch & Vision Test Statuses
    override val statusModelsCachedFmt: (Int) -> String = { n -> "已加载缓存的 $n 个模型" }
    override val statusFetchingModels = "正在拉取模型列表..."
    override val statusModelsFetchedFmt: (Int) -> String = { n -> "已获取 $n 个可用模型" }
    override val statusFetchModelsFailed = "拉取模型失败"
    override val statusFetchingTtsModels = "正在获取 TTS 模型列表..."
    override val statusTtsModelsFetchedFmt: (Int) -> String = { n -> "已获取 $n 个模型（TTS/CosyVoice 模型已置顶）" }
    override val statusFetchTtsModelsFailed = "拉取 TTS 模型失败"
    override val statusVoicesCachedFmt: (Int) -> String = { n -> "已加载缓存的 $n 个音色" }
    override val statusProbingVoices = "正在多路径探测音色列表..."
    override val statusVoicesProbedFmt: (Int) -> String = { n -> "已探测到 $n 个可用音色" }
    override val statusVoicesFallbackNote = "未探测到自定义音色接口，已自动填入 OpenAI 通用音色（也支持手动输入）"
    override val statusProbeVoicesFailed = "探测音色失败"
    override val systemTtsInitializing = "正在初始化系统语音引擎..."
    override val systemTtsReadyFmt: (String, Int) -> String = { engine, count -> "已就绪 · $engine（检测到 $count 个音色）" }
    override val systemTtsUnavailable = "当前语音引擎不可用，请切换其他离线引擎或在系统设置中安装语音包"
    override val visionTestNoPerm = "测试失败：尚未授予屏幕共享权限。"
    override val visionTestRunning = "正在截取当前屏幕并请求大模型识图..."
    override val visionTestNeedKey = "请先填写 API Key。"
    override val visionTestTimeoutFmt: (String) -> String = { msg -> "测试识图超时：$msg" }
    override val visionTestFailFmt: (String) -> String = { msg -> "测试识图失败：$msg" }

    // Endpoint Preview
    override val endpointPrefix = "实际请求："
    override val endpointRawSuffix = "  （# 原样直连）"
    override val endpointInvalid = "地址格式无效"
    override val endpointEnterBaseUrl = "请输入 Base URL"
    override val endpointEnterValidBeforeHash = "请输入有效的 URL（# 前不能为空）"
    override val endpointStartWithHttp = "请以 http:// 或 https:// 开头"
}

object EnStrings : AppStrings {
    // Common
    override val cancel = "Cancel"
    override val confirm = "Confirm"
    override val save = "Save"
    override val delete = "Delete"
    override val close = "Close"
    override val rename = "Rename"
    override val create = "Create"
    override val saveChanges = "Save Changes"
    override val saveCurrent = "Save"
    override val saveAs = "Save As"
    override val savedBadge = "Saved"
    override val unsavedBadge = "Unsaved"

    // TopBar & Navigation
    override val switchToLightTheme = "Switch to Light Theme"
    override val switchToDarkTheme = "Switch to Dark Theme"
    override val switchLanguageDesc = "Switch language"
    override val navHome = "Home"
    override val navBrain = "Brain"
    override val navVoice = "Voice"
    override val navAppearance = "Look"
    override val navLogs = "Logs"

    // Unsaved Changes Dialog
    override val unsavedDialogTitle = "Unsaved Changes"
    override val unsavedDialogBodyFmt: (String) -> String = { section -> "\"$section\" has unsaved changes. Save before switching?" }
    override val unsavedSaveAndSwitch = "Save & Switch"
    override val unsavedDiscard = "Discard"

    // WatchPhase & TtsBackend
    override val watchPhaseIdle = "Idle"
    override val watchPhaseWatching = "Watching"
    override val watchPhaseCapturing = "Capturing"
    override val watchPhaseThinking = "Thinking"
    override val watchPhaseSpeaking = "Speaking"
    override val watchPhasePaused = "Paused"
    override val watchPhaseCircuitBroken = "Tripped"
    override val ttsBackendSystem = "System Offline"
    override val ttsBackendOpenAi = "OpenAI API"

    // Home Screen
    override val heroTitle = "Floating Pet Console"
    override val heroStatusRunning = "Status: Active · Pet is accompanying you on screen"
    override val heroStatusHidden = "Status: Background · Pet is tucked in notification"
    override val heroStatusStopped = "Status: Stopped · Tap below to summon pet"
    override val heroBadgeOnline = "Online"
    override val heroBadgeSleep = "Idle"
    override val btnStopPet = "Stop Floating Pet"
    override val btnStartPet = "Launch Floating Pet"
    override val btnGrantAndStartPet = "Grant Overlay & Launch"
    override val btnHidePetToNotif = "Hide Pet to Notification"
    override val btnShowPetOnScreen = "Show Pet on Screen"
    override val autoWatchTitle = "Auto Screen Watch"
    override val circuitBreakerBanner = "Paused by circuit breaker after consecutive errors. Check network or API Key, then toggle back on."
    override val screenPermGranted = "Screen Ready"
    override val screenPermPending = "Screen Unset"
    override val personaChipFmt: (String) -> String = { name -> "Persona: $name" }
    override val memoryChipUnlimitedFmt: (Int) -> String = { count -> "Memory: $count (∞)" }
    override val memoryChipLimitedFmt: (Int, Int) -> String = { count, limit -> "Memory: $count/$limit" }
    override val missingApiKeyChip = "No API Key"
    override val voiceRoastTitle = "Voice Commentary"
    override val silentBubbleTitle = "Bubble-Only Silent Mode"
    override val voiceRoastSubtitleFmt: (String) -> String = { backend -> "Engine: $backend · Speak with bubble" }
    override val silentBubbleSubtitle = "Skip TTS synthesis and show speech bubble instantly"
    override val btnRoastNow = "Comment on Screen Now"
    override val permCardTitle = "Permission Health Check"
    override val permAllReady = "All 3 essential permissions are granted"
    override val permTapRedHint = "Tap red items to enable in system settings"
    override val permOverlayTitle = "Display Over Other Apps"
    override val permOverlayDesc = "Allow the pet to float over other apps and home screen"
    override val permNotifTitle = "Notifications"
    override val permNotifDesc = "Required on Android 13+ for foreground keep-alive and quick actions"
    override val permBatteryTitle = "Ignore Battery Optimization"
    override val permBatteryDesc = "Prevent aggressive ROMs from killing the background pet service"
    override val permStatusGranted = "Granted"
    override val permStatusEnable = "Enable"
    override val guideTitle = "Interaction Guide"
    override val guideDragTitle = "Free Drag"
    override val guideDragDesc = "Hold and drag the pet anywhere with haptic wobble feedback. Auto-masked from screen diff checks."
    override val guideTapTitle = "Single Tap"
    override val guideTapDesc = "Opens quick capsule menu (Chat / Comment / Pause Watch / Voice-Bubble / Open App / Hide) and pauses auto-watch while open."
    override val guideDoubleTapTitle = "Double Tap"
    override val guideDoubleTapDesc = "Bypasses diff threshold to capture and react to your current screen immediately."
    override val guideChatTitle = "Floating Quick Chat"
    override val guideChatDesc = "Tap Chat in the capsule menu for a smooth keyboard popup, with optional screenshot attachment."

    // Brain Screen
    override val brainSubTabModel = "Model & Watch"
    override val brainSubTabPersona = "Personas"
    override val brainApiGuardName = "Brain API Config"
    override val brainChannelGuardFmt: (String) -> String = { name -> "Brain Channel \"$name\"" }
    override val brainPersonaGuardFmt: (String) -> String = { name -> "Persona \"$name\"" }
    override val apiChannelTitle = "API Channels"
    override val currentChannelCountFmt: (Int) -> String = { n -> "Active Channel ($n total)" }
    override val noModelSet = "No model"
    override val vlmConfigTitle = "Multimodal VLM Config"
    override val brainBaseUrlLabel = "Base URL (auto-completes, end with # for raw)"
    override val brainBaseUrlPlaceholder = "e.g. https://api.deepseek.com or .../api/v3"
    override val apiKeyLabel = "API Key"
    override val hideKeyDesc = "Hide Key"
    override val showKeyDesc = "Show Key"
    override val modelIdLabel = "Model ID (type or fetch & search)"
    override val modelIdPlaceholder = "e.g. deepseek-chat / qwen-vl-max / gpt-4o-mini"
    override val fetching = "Fetching..."
    override val fetchModels = "Fetch Models"
    override val selectModelCountFmt: (Int) -> String = { n -> "Pick Model ($n)" }
    override val temperatureLabel = "Temperature"
    override val disableThinkingTitle = "Disable Thinking Mode (DeepSeek)"
    override val disableThinkingOnDesc = "Sends thinking=disabled for faster replies; auto-retries without it on HTTP 400"
    override val disableThinkingOffDesc = "Deep thinking enabled: lifts max_tokens; raise request timeout below if needed"
    override val reasoningEffortLabel = "Reasoning Effort (reasoning_effort)"
    override val effortLow = "Low"
    override val effortMedium = "Medium"
    override val effortHigh = "High"
    override val brainTimeoutLabel = "Request Timeout (s)"
    override val brainTimeoutSupporting = "Default 60s, range 10–600s (syncs watchdog & wake-lock timeout)"
    override val watchLoopTitle = "Watch Loop & Frame Diff"
    override val watchLoopSummaryFmt: (Int, String, String) -> String = { sec, threshold, mem -> "Every ${sec}s · Diff $threshold · $mem" }
    override val memSummaryUnlimitedFmt: (Int) -> String = { count -> "Memory $count (∞)" }
    override val memSummaryLimitedFmt: (Int, Int) -> String = { count, limit -> "Memory $count/$limit" }
    override val collapseDesc = "Collapse"
    override val expandDesc = "Expand"
    override val watchIntervalLabel = "Screen Check Interval"
    override val secondsFmt: (Int) -> String = { sec -> "${sec}s" }
    override val compressWidthLabel = "Max Screenshot Width (in-memory only)"
    override val diffThresholdLabel = "Frame Diff Threshold (pet & bubble masked)"
    override val unlimitedMemoryTitle = "Unlimited Memory"
    override val unlimitedMemoryOnDescFmt: (Int) -> String = { count -> "Keep full conversation history without trimming ($count saved)" }
    override val unlimitedMemoryOffDescFmt: (Int, Int) -> String = { count, limit -> "Send latest turns up to limit ($count/$limit active)" }
    override val unlimitedMemoryTip = "Tip: Longer history uses more tokens per request. Tap \"Clear Memory\" anytime to reset."
    override val decreaseRoundsDesc = "Decrease turns"
    override val increaseRoundsDesc = "Increase turns"
    override val memoryRoundsLabel = "Memory Turns (0 = off, no cap)"
    override val clearMemoryBtn = "Clear Memory"
    override val testingVision = "Testing..."
    override val testVisionBtn = "Test Vision"
    override val saveAsNewChannelTitle = "Save As New Channel"
    override val newChannelNameLabel = "New Channel Name"
    override val renameChannelTitle = "Rename Channel"
    override val newNameLabel = "New Name"
    override val deleteChannelTitle = "Delete Channel"
    override val deleteChannelConfirmFmt: (String) -> String = { name -> "Delete channel \"$name\"?" }
    override val chooseModelTitleFmt: (Int) -> String = { n -> "Select Model ($n)" }
    override val searchModelPlaceholder = "Fuzzy search, e.g. vl / flash / 4o"
    override val noMatchingModelHint = "No matching models. Close this dialog to enter a Model ID manually."
    override val personaLibraryTitle = "Persona Presets"
    override val personaPromptLabel = "Active System Prompt"
    override val savePersonaBtn = "Save Persona"
    override val newBtn = "New"
    override val autoAppendFormatTitle = "Auto-Append Output Format"
    override val autoAppendFormatOnDesc = "Enabled: appends JSON format instructions if missing, to parse text, emotion & action"
    override val autoAppendFormatOffDesc = "Disabled: sends prompt verbatim with no hidden JSON wrapper; plain text is spoken directly"
    override val collapseFormatTemplate = "Hide Format Template"
    override val expandFormatTemplate = "Edit Default JSON Format Template"
    override val customFormatTemplateLabel = "Custom Format Template"
    override val saveTemplateBtn = "Save Template"
    override val resetDefaultBtn = "Reset Default"
    override val newPersonaDialogTitle = "New Persona Preset"
    override val personaNameLabel = "Persona Name"
    override val renamePersonaDialogTitle = "Rename Persona"
    override val deletePersonaDialogTitle = "Delete Persona"
    override val deletePersonaConfirmFmt: (String) -> String = { name -> "Delete persona \"$name\"?" }

    // Voice Screen
    override val voiceChannelGuardFmt: (String) -> String = { name -> "Voice Channel \"$name\"" }
    override val enableTtsTitle = "Enable Voice Synthesis"
    override val currentEngineFmt: (String) -> String = { label -> "Active Engine: $label" }
    override val silentModeDesc = "Silent mode: skip TTS and show bubble immediately"
    override val globalVolumeLabel = "Voice Volume (Global)"
    override val systemTtsTitle = "Android System Offline TTS"
    override val refreshTtsDesc = "Refresh TTS Engine"
    override val systemEngineVoiceTitle = "System Engine & Voice"
    override val voiceEngineCountFmt: (Int) -> String = { n -> "TTS Engine ($n found)" }
    override val systemDefaultTagFmt: (String) -> String = { label -> "$label (Default)" }
    override val systemDefaultEngineFallback = "System Default TTS Engine"
    override val availableVoicesCountFmt: (Int) -> String = { n -> "Available Voices ($n, offline prioritized)" }
    override val useEngineDefaultVoice = "Use Engine Default Voice"
    override val selectVoiceHint = "Select a voice"
    override val speechRateLabel = "Speech Rate"
    override val openAiTtsChannelsTitle = "OpenAI TTS Channels"
    override val openAiTtsConfigTitle = "OpenAI-Compatible TTS API"
    override val ttsBaseUrlLabel = "Base URL (auto /v1/audio/speech, # for raw)"
    override val ttsBaseUrlPlaceholder = "e.g. http://192.168.1.10:9880 or https://api.openai.com"
    override val ttsApiKeyLabel = "API Key (leave empty for local CosyVoice)"
    override val ttsApiKeyPlaceholder = "Omitted from Authorization header when blank"
    override val ttsModelIdLabel = "TTS Model ID (type or fetch & pick)"
    override val ttsModelIdPlaceholder = "e.g. gpt-4o-mini-tts / Fun-CosyVoice3-0.5B"
    override val ttsVoiceLabel = "Voice (probe or enter manually)"
    override val ttsVoicePlaceholder = "e.g. alloy or your CosyVoice speaker name"
    override val probingVoices = "Probing..."
    override val fetchVoices = "Fetch Voices"
    override val selectVoiceCountFmt: (Int) -> String = { n -> "Pick Voice ($n)" }
    override val presetVoicesCountFmt: (Int) -> String = { n -> "Presets ($n)" }
    override val ttsSpeedLabel = "Speed"
    override val audioFormatLabel = "Response Audio Format"
    override val wavFormatLabel = "WAV (Low Latency)"
    override val mp3FormatLabel = "MP3 (Default)"
    override val instructionsLabel = "Emotion Instructions (Optional)"
    override val instructionsPlaceholder = "Use {emotion} for VLM tone injection; leave blank to omit"
    override val instructionsSupporting = "Automatically retries without instructions on HTTP 400/422."
    override val ttsTimeoutLabel = "Request Timeout (s)"
    override val ttsTimeoutSupporting = "Default 180s, range 10–600s (fits local model cold starts & long synthesis; syncs watchdog)"
    override val voiceTestTitle = "Voice & Bubble Test"
    override val statusSynthesizing = "Synthesizing..."
    override val statusSpeaking = "Speaking..."
    override val statusPetLinked = "Pet Linked"
    override val statusLocalOnly = "Local Audio Only"
    override val testTextLabel = "Test Line"
    override val testTextPlaceholder = "Enter something for AIpet to speak and bubble..."
    override val testEmotionLabel = "Optional Emotion Tag (for {emotion})"
    override val testEmotionPlaceholder = "e.g. playful / cheerful / excited (optional)"
    override val synthesizingAudioBtn = "Synthesizing..."
    override val testSpeakAndBubbleBtn = "Test Voice & Bubble"
    override val stopSpeakingDesc = "Stop Playback"
    override val saveAsNewVoiceChannelTitle = "Save As New Voice Channel"
    override val renameVoiceChannelTitle = "Rename Voice Channel"
    override val deleteVoiceChannelTitle = "Delete Voice Channel"
    override val deleteVoiceChannelConfirmFmt: (String) -> String = { name -> "Delete voice channel \"$name\"?" }
    override val chooseTtsModelTitle = "Select TTS Model"
    override val searchTtsModelPlaceholder = "Fuzzy search, e.g. cosy / tts / fish"
    override val chooseTtsVoiceTitle = "Select Voice"
    override val searchTtsVoicePlaceholder = "Search voice name..."
    override val pickerCountTitleFmt: (String, Int) -> String = { title, n -> "$title ($n)" }
    override val noMatchingItemHint = "No matches. Close this dialog to enter manually."

    // Appearance Screen
    override val petScaleTitle = "Pet Size Scale"
    override val petScaleRunningDesc = "Drag slider to resize floating pet live"
    override val petScaleStoppedDesc = "Launch floating pet to preview live scaling"
    override val petScaleHint = "50% ~ 400% · Supports edge tucking with auto-aligned bubble & mask"
    override val resetScale100 = "Reset 100%"
    override val resetPetPos = "Reset Position"
    override val skinWallTitleFmt: (Int) -> String = { n -> "Avatar Gallery ($n)" }
    override val skinWallSubtitle = "Tap any card to hot-swap the floating pet avatar"
    override val importSkinBtn = "Import Avatar"
    override val importSkinToast = "Only PNG / GIF / WebP images are supported"
    override val importSkinFormatHint = "Supports PNG / GIF / WebP only. Other formats (like JPG) are disabled in picker."
    override val skinTipFooter = "Tip: Imported avatars are safely copied to private app storage (filesDir/skins/) and persist across reboots. Static PNGs keep gentle breathing animations; GIF/WebP play smoothly."
    override val deleteSkinTitle = "Delete Avatar"
    override val deleteSkinConfirmFmt: (String) -> String = { name -> "Delete custom avatar \"$name\"? It will be removed from private app storage." }
    override val confirmDelete = "Delete"
    override val skinInUse = "Active"
    override val deleteSkinDesc = "Delete avatar"
    override val builtInDefaultPetName = "Default Animated Pet"
    override val skinTagBuiltIn = "Built-in"
    override val skinTagBuiltInWebp = "Built-in · WEBP"
    override val skinTagGifAnimated = "Animated GIF"
    override val skinTagWebpAnimated = "Animated WEBP"

    // Logs Screen & Update Notice Bar
    override val tokenStatsTitle = "Token Usage Stats"
    override val resetStatsBtn = "Reset"
    override val sessionCardTitle = "Session"
    override val sessionCardSubtitle = "In-memory live"
    override val todayCardTitle = "Today"
    override val requestsCountFmt: (Int) -> String = { n -> "$n req" }
    override val tokenPrompt = "Input"
    override val tokenCompletion = "Output"
    override val tokenCache = "Cached"
    override val tokenReasoning = "Thought"
    override val realtimeLogsTitle = "Live Runtime Logs"
    override val autoScrollOn = "Auto-scroll"
    override val autoScrollOff = "Scroll Off"
    override val copyAllDesc = "Copy All"
    override val clearLogsDesc = "Clear Logs"
    override val filterAllFmt: (Int) -> String = { n -> "All ($n)" }
    override val filterWarnErrorFmt: (Int) -> String = { n -> "Warn & Error ($n)" }
    override val emptyWarnErrorLogs = "No warnings or errors ✨"
    override val emptyAllLogs = "No logs yet. Launch the pet or trigger watch/voice to see live output."
    override val jumpToLatest = "Latest"
    override val resetStatsDialogTitle = "Reset Token Stats"
    override val resetStatsDialogBody = "Reset both Session and Today token counters? Log history will not be affected."
    override val confirmReset = "Reset"
    override val resetStatsDoneMsg = "Token usage stats reset"
    override val noLogsToCopy = "No logs to copy"
    override val copiedLogsCountFmt: (Int) -> String = { n -> "Copied $n log entries to clipboard" }
    override val clearedLogsMsg = "Cleared runtime logs"
    override val updateFoundTitleFmt: (String) -> String = { ver -> "🎉 New version v$ver" }
    override val updateDownloadBtn = "Download"
    override val updateUpToDateFmt: (String) -> String = { ver -> "v$ver · Up to date" }
    override val updateCheckingFmt: (String) -> String = { ver -> "v$ver · Checking..." }
    override val updateCheckBtn = "Check"
    override val updateManualUpToDate = "Already on the latest version"
    override val updateManualFoundFmt: (String) -> String = { ver -> "New version v$ver available!" }
    override val updateManualFailed = "Update check failed. Please check your network."
    override val updateOpenLinkFailed = "Unable to open browser link"

    // QuickChatActivity
    override val quickChatTitle = "💬 Chat with Pet"
    override val quickChatPlaceholder = "Type a message for your pet..."
    override val quickChatAttachScreen = "Attach current screenshot"
    override val quickChatAttachGrantedDesc = "Screen capture ready — pet will look & reply"
    override val quickChatAttachMissingDesc = "No screen permission — uncheck for text-only chat"
    override val quickChatSendBtn = "Send"

    // FloatingPetService
    override val menuChat = "💬 Chat"
    override val menuRoast = "👀 Comment Now"
    override val menuPauseWatch = "⏸️ Pause Watch"
    override val menuStopBusy = "⏹️ Stop Task"
    override val menuStartWatch = "▶️ Start Watch"
    override val menuVoiceOn = "🔊 Voice On"
    override val menuBubbleOnly = "🔇 Bubble Only"
    override val menuOpenApp = "⚙️ Open App"
    override val menuHideToNotif = "🙈 Hide to Notif"
    override val notifTitle = "AIpet Running"
    override val notifHiddenText = "Pet hidden in notification · Tap \"Show Pet\" to restore"
    override val notifHiddenWatchingText = "👀 Stealth Auto-Watch"
    override val notifHiddenWatchingWithErrorFmt: (String) -> String = { err -> "👀 Stealth Auto-Watch · ⚠️ TTS: $err" }
    override val notifHiddenTtsErrorFmt: (String) -> String = { err -> "⚠️ Background TTS error: $err" }
    override val notifReadyText = "Floating pet ready · Tap for menu / Double-tap to comment"
    override val notifActionHide = "Hide Pet"
    override val notifActionShow = "Show Pet"
    override val notifActionPauseWatch = "Pause Watch"
    override val notifActionResumeWatch = "Resume Watch"
    override val notifActionStop = "Stop Service"
    override val notifCircuitBreakerTitle = "AIpet Auto-Watch Paused (Circuit Breaker)"
    override val modeVoiceOnNotice = "Voice playback enabled"
    override val modeBubbleOnlyNotice = "Switched to bubble-only silent mode"
    override val noticeHiddenSilentPaused = "Silent bubble-only mode: auto-watch paused while hidden (resumes when shown)"
    override val noticeHiddenVoiceStealth = "Pet hidden — stealth voice auto-watch continues (pause/show in notification)"

    // WatchCoordinator & Runtime Notices
    override val watchDetailWatchingFmt: (Int) -> String = { sec -> "Auto-watching · Every ${sec}s" }
    override val watchDetailCapturing = "Capturing screen..."
    override val watchDetailThinking = "Thinking..."
    override val watchDetailSpeaking = "Speaking..."
    override val watchDetailCircuitBrokenFmt: (Int) -> String = { limit -> "Paused after $limit consecutive errors" }
    override val watchDetailPausedScreenOff = "Paused while screen off/locked (auto-resumes)"
    override val watchDetailPausedInteractive = "Paused during interaction (auto-resumes)"
    override val watchDetailPaused = "Auto-watch paused"
    override val watchDetailIdleRunning = "Pet idle (auto-watch off)"
    override val watchDetailIdleStopped = "Floating pet not running"
    override val watchDetailNoApiKey = "API Key required"
    override val watchDetailProjectionStopped = "Screen sharing stopped"
    override val watchDetailCapturingRoast = "Capturing screen..."
    override val watchDetailCheckingDiff = "Checking screen changes..."
    override val watchDetailAttachingScreenshot = "Attaching current screenshot..."
    override val watchDetailThinkingReply = "Thinking of a reply..."
    override val watchDetailSilentBubble = "Showing bubble (silent)"
    override val watchDetailSynthesizing = "Synthesizing audio..."
    override val busyTipMessage = "Pet is thinking or speaking, please wait~"
    override val noticeNoActiveTask = "No active task to cancel"
    override val noticeTaskCancelled = "Cancelled current task — pet is back to idle~"
    override val noticeProjectionStopped = "System screen sharing ended. Auto-watch stopped safely."
    override val noticeNoScreenPermForAuto = "Screen capture permission required to start auto-watch."
    override val noticeFillApiKeyForAuto = "Please enter your API Key in Brain tab before starting auto-watch."
    override val noticeAutoWatchStartedFmt: (Int) -> String = { sec -> "Auto-watch enabled (checking every ${sec}s)" }
    override val noticeAutoWatchPaused = "Auto-watch paused"
    override val noticeNoScreenPermForRoast = "Screen capture permission required to comment."
    override val tipGrantScreenFirst = "Please grant screen capture first~"
    override val noticeFillApiKey = "Please enter your API Key in Brain tab."
    override val tipFillApiKey = "Please set Brain API Key first~"
    override val noticeFillApiKeyForChat = "Please enter your API Key in Brain tab to chat."
    override val noticeChatQueuedFmt: (Int) -> String = { pos -> "Pet is busy — message queued (#$pos)" }
    override val noticeMemoryCleared = "Conversation memory cleared. Fresh start!"
    override val noticeTtsFallbackFmt: (String) -> String = { err -> "TTS error (fallback to bubble): $err" }
    override val noticeTtsTimeout = "Speech playback timed out — reset to idle"
    override val noticeAutoWatchErrorFmt: (Int, Int, String) -> String = { cur, limit, err -> "Auto-watch failed $cur/$limit (pauses at $limit): $err" }
    override val noticeCircuitBreakerFmt: (Int, String) -> String = { limit, err -> "Auto-watch paused after $limit consecutive errors ($err)" }
    override val bubbleCircuitBreakerFmt: (Int) -> String = { limit -> "⚠️ Hit $limit errors in a row — pausing watch for a bit~" }
    override val bubbleRoastTimeoutFmt: (String) -> String = { err -> "Oops, timed out thinking: $err" }
    override val bubbleRoastFailFmt: (String) -> String = { err -> "Oops, brain hiccup: $err" }
    override val bubbleChatTimeoutFmt: (String) -> String = { err -> "Reply timed out: $err" }
    override val bubbleChatFailFmt: (String) -> String = { err -> "Reply failed: $err" }
    override val noticeRoastTimeoutFmt: (String) -> String = { err -> "Screen comment timed out: $err" }
    override val noticeRoastFailFmt: (String) -> String = { err -> "Screen comment failed: $err" }
    override val noticeChatTimeoutFmt: (String) -> String = { err -> "Chat timed out: $err" }
    override val noticeChatFailFmt: (String) -> String = { err -> "Chat failed: $err" }
    override val noticeProjectionDenied = "Screen capture permission denied."
    override val noticeFgsUpgradeFailed = "Unable to upgrade foreground service. Check notification permission."
    override val noticeProjectionHandleFailed = "Failed to acquire screen capture handle. Please retry."
    override val noticeCaptureStartFailedFmt: (String) -> String = { err -> "Failed to start screen capture: $err" }
    override val noticeTtsTestErrorFmt: (String) -> String = { err -> "Voice test error: $err" }
    override val noticeTtsTestFallbackFmt: (String) -> String = { err -> "Voice test error (bubble fallback): $err" }

    // MainViewModel & AiPetApp Notices
    override val noticeOverlayPermRequired = "Please enable \"Display over other apps\" first, then return to launch."
    override val noticePetStarted = "Floating pet launched! It stays visible across apps."
    override val noticePetStopped = "Floating pet service stopped"
    override val noticeHomeVoiceOn = "Voice commentary enabled"
    override val noticeHomeBubbleOnly = "Switched to bubble-only silent mode"
    override val noticeFillApiKeyInBrain = "Please enter and save your API Key in Brain tab first."
    override val noticeFillApiKeyForVision = "Please enter an API Key before testing vision."
    override val noticeChannelNameEmpty = "Channel name cannot be empty"
    override val noticeChannelSavedFmt: (String) -> String = { name -> "Saved channel \"$name\"" }
    override val noticeChannelSwitchedFmt: (String) -> String = { name -> "Switched to channel \"$name\"" }
    override val noticeRenamedFmt: (String) -> String = { name -> "Renamed to \"$name\"" }
    override val noticeRenameFailed = "Rename failed (empty or duplicate name)"
    override val noticeChannelDeletedFmt: (String) -> String = { name -> "Deleted channel \"$name\"" }
    override val noticeKeepAtLeastOneChannel = "Must keep at least one channel"
    override val noticePresetNameEmpty = "Persona name cannot be empty"
    override val noticePresetSavedFmt: (String) -> String = { name -> "Saved persona \"$name\"" }
    override val noticePresetRenamedFmt: (String) -> String = { name -> "Renamed persona to \"$name\"" }
    override val noticePresetDeletedFmt: (String) -> String = { name -> "Deleted persona \"$name\"" }
    override val noticeKeepAtLeastOnePreset = "Must keep at least one persona"
    override val noticeFormatTemplateSaved = "Saved custom output format template"
    override val noticeFormatTemplateReset = "Restored default JSON format template"
    override val noticeVoiceChannelNameEmpty = "Voice channel name cannot be empty"
    override val noticeVoiceChannelSavedFmt: (String) -> String = { name -> "Saved voice channel \"$name\"" }
    override val noticeVoiceChannelSwitchedFmt: (String) -> String = { name -> "Switched to voice channel \"$name\"" }
    override val noticeVoiceChannelRenamedFmt: (String) -> String = { name -> "Renamed voice channel to \"$name\"" }
    override val noticeVoiceChannelDeletedFmt: (String) -> String = { name -> "Deleted voice channel \"$name\"" }
    override val noticeKeepAtLeastOneVoiceChannel = "Must keep at least one voice channel"
    override val noticeVoiceTestLocalStarted = "Voice test started (launch pet on Home to see speech bubble)"
    override val noticeSwitchedSkinFmt: (String) -> String = { name -> "Switched avatar: $name" }
    override val noticeSkinImportedFmt: (String, String) -> String = { name, tag -> "Imported & applied \"$name\" ($tag)" }
    override val noticeSkinImportFailedFmt: (String) -> String = { err -> "Import failed: $err" }
    override val noticeSkinDeletedFmt: (String) -> String = { name -> "Deleted avatar \"$name\"" }
    override val noticeSkinDeleteFailed = "Failed to delete avatar"
    override val noticeResetPositionDone = "Pet position reset to default"

    // Fetch & Vision Test Statuses
    override val statusModelsCachedFmt: (Int) -> String = { n -> "Loaded $n cached models" }
    override val statusFetchingModels = "Fetching model list..."
    override val statusModelsFetchedFmt: (Int) -> String = { n -> "Fetched $n available models" }
    override val statusFetchModelsFailed = "Failed to fetch models"
    override val statusFetchingTtsModels = "Fetching TTS models..."
    override val statusTtsModelsFetchedFmt: (Int) -> String = { n -> "Fetched $n models (TTS/CosyVoice prioritized)" }
    override val statusFetchTtsModelsFailed = "Failed to fetch TTS models"
    override val statusVoicesCachedFmt: (Int) -> String = { n -> "Loaded $n cached voices" }
    override val statusProbingVoices = "Probing available voices..."
    override val statusVoicesProbedFmt: (Int) -> String = { n -> "Found $n available voices" }
    override val statusVoicesFallbackNote = "No custom voice list endpoint found; filled standard OpenAI voices (manual input supported)."
    override val statusProbeVoicesFailed = "Failed to probe voices"
    override val systemTtsInitializing = "Initializing system TTS engine..."
    override val systemTtsReadyFmt: (String, Int) -> String = { engine, count -> "Ready · $engine ($count voices found)" }
    override val systemTtsUnavailable = "Current TTS engine unavailable. Switch engines or install voice data in system settings."
    override val visionTestNoPerm = "Test failed: screen capture permission not granted."
    override val visionTestRunning = "Capturing screen and calling VLM..."
    override val visionTestNeedKey = "Please enter an API Key first."
    override val visionTestTimeoutFmt: (String) -> String = { msg -> "Vision test timed out: $msg" }
    override val visionTestFailFmt: (String) -> String = { msg -> "Vision test failed: $msg" }

    // Endpoint Preview
    override val endpointPrefix = "Endpoint: "
    override val endpointRawSuffix = "  (# raw)"
    override val endpointInvalid = "Invalid URL"
    override val endpointEnterBaseUrl = "Please enter a Base URL"
    override val endpointEnterValidBeforeHash = "Enter a valid URL before #"
    override val endpointStartWithHttp = "Must start with http:// or https://"
}

object AppI18n {
    @Volatile
    var currentLanguage: AppLanguage = AppLanguage.ZH
        private set

    val current: AppStrings
        get() = stringsFor(currentLanguage)

    fun stringsFor(language: AppLanguage): AppStrings {
        return if (language == AppLanguage.EN) EnStrings else ZhStrings
    }

    fun stringsForCode(code: String?): AppStrings {
        return stringsFor(AppLanguage.fromCode(code))
    }

    fun updateLanguage(code: String?): Boolean {
        val next = AppLanguage.fromCode(code)
        val changed = currentLanguage != next
        currentLanguage = next
        return changed
    }
}

val LocalStrings = staticCompositionLocalOf<AppStrings> { ZhStrings }
val LocalAppLanguage = staticCompositionLocalOf<AppLanguage> { AppLanguage.ZH }
