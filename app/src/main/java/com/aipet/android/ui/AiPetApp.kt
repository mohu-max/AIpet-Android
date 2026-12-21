package com.aipet.android.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aipet.android.BuildConfig
import com.aipet.android.ui.i18n.LocalAppLanguage
import com.aipet.android.ui.i18n.LocalStrings
import com.aipet.android.ui.screens.AppearanceScreen
import com.aipet.android.ui.screens.BrainScreen
import com.aipet.android.ui.screens.HomeScreen
import com.aipet.android.ui.screens.LogsScreen
import com.aipet.android.ui.screens.VoiceScreen
import com.aipet.android.util.PermissionHelper
import kotlinx.coroutines.launch

private data class NavTab(
    val label: String,
    val icon: ImageVector
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiPetApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val s = LocalStrings.current
    val currentLanguage = LocalAppLanguage.current

    val navTabs = listOf(
        NavTab(s.navHome, Icons.Rounded.Home),
        NavTab(s.navBrain, Icons.Rounded.Psychology),
        NavTab(s.navVoice, Icons.Rounded.RecordVoiceOver),
        NavTab(s.navAppearance, Icons.Rounded.Palette),
        NavTab(s.navLogs, Icons.Rounded.Assessment)
    )

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val petState by viewModel.petState.collectAsStateWithLifecycle()
    val ttsState by viewModel.ttsState.collectAsStateWithLifecycle()
    val modelFetchState by viewModel.modelFetchState.collectAsStateWithLifecycle()
    val ttsModelFetchState by viewModel.ttsModelFetchState.collectAsStateWithLifecycle()
    val ttsVoiceFetchState by viewModel.ttsVoiceFetchState.collectAsStateWithLifecycle()
    val skins by viewModel.skins.collectAsStateWithLifecycle()
    val tokenStats by viewModel.tokenStats.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val unsavedGuard = remember { UnsavedGuardController() }
    var pendingBottomTab by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(petState.lastNoticeId) {
        if (petState.lastNoticeId != 0L && petState.lastNotice.isNotBlank()) {
            snackbarHostState.showSnackbar(petState.lastNotice)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
                viewModel.ensureTokenDateFresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissions()
        if (!granted) {
            PermissionHelper.openNotificationSettings(context)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "AIpet",
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                },
                actions = {
                    // Compact "中 / EN" bilingual hot-switch pill right next to theme toggle
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)),
                        modifier = Modifier
                            .padding(end = 2.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .semantics { contentDescription = s.switchLanguageDesc }
                            .clickable { viewModel.toggleLanguage() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "中",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (!currentLanguage.isEnglish) FontWeight.ExtraBold else FontWeight.Normal,
                                color = if (!currentLanguage.isEnglish) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                }
                            )
                            Text(
                                text = "/",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                            Text(
                                text = "EN",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (currentLanguage.isEnglish) FontWeight.ExtraBold else FontWeight.Normal,
                                color = if (currentLanguage.isEnglish) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                }
                            )
                        }
                    }

                    IconButton(onClick = { viewModel.toggleDarkTheme() }) {
                        Icon(
                            imageVector = if (settings.isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = if (settings.isDarkTheme) s.switchToLightTheme else s.switchToDarkTheme,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                navTabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = {
                            if (selectedTab != index) {
                                if (unsavedGuard.isDirty()) {
                                    pendingBottomTab = index
                                } else {
                                    selectedTab = index
                                }
                            }
                        },
                        icon = {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label
                            )
                        },
                        label = {
                            Text(
                                text = tab.label,
                                maxLines = 1
                            )
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (selectedTab) {
                0 -> HomeScreen(
                    isDarkTheme = settings.isDarkTheme,
                    permissions = permissions,
                    petState = petState,
                    activePresetName = settings.brain.activePresetName,
                    hasApiKey = settings.brain.apiKey.isNotBlank(),
                    ttsEnabled = settings.voice.ttsEnabled,
                    ttsBackendLabel = s.ttsBackendLabel(settings.voice.backend),
                    onStartPet = {
                        val started = viewModel.startFloatingPet(context)
                        if (!started) {
                            scope.launch {
                                snackbarHostState.showSnackbar(s.noticeOverlayPermRequired)
                            }
                            PermissionHelper.openOverlaySettings(context)
                        } else {
                            scope.launch {
                                snackbarHostState.showSnackbar(s.noticePetStarted)
                            }
                        }
                    },
                    onStopPet = {
                        viewModel.stopFloatingPet(context)
                        scope.launch {
                            snackbarHostState.showSnackbar(s.noticePetStopped)
                        }
                    },
                    onTogglePetVisibility = {
                        viewModel.togglePetVisibility(context)
                    },
                    onToggleAutoWatch = { enable ->
                        viewModel.setAutoWatch(context, enable)
                    },
                    onToggleTtsEnabled = { enabled ->
                        viewModel.setTtsEnabled(enabled)
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                if (enabled) s.noticeHomeVoiceOn else s.noticeHomeBubbleOnly
                            )
                        }
                    },
                    onRoastNow = {
                        viewModel.triggerManualRoast(context)
                    },
                    onRequestOverlay = {
                        PermissionHelper.openOverlaySettings(context)
                    },
                    onRequestNotification = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !permissions.notificationGranted) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            PermissionHelper.openNotificationSettings(context)
                        }
                    },
                    onRequestBatteryOptimization = {
                        PermissionHelper.openBatteryOptimizationSettings(context)
                    }
                )

                1 -> BrainScreen(
                    isDarkTheme = settings.isDarkTheme,
                    brainSettings = settings.brain,
                    petState = petState,
                    modelFetchState = modelFetchState,
                    unsavedGuard = unsavedGuard,
                    onSaveChannel = { name, url, key, model, temp, disableThinking, effort, timeoutSec, onSaved ->
                        viewModel.saveBrainChannel(
                            channelName = name,
                            baseUrl = url,
                            apiKey = key,
                            model = model,
                            temperature = temp,
                            disableThinking = disableThinking,
                            reasoningEffort = effort,
                            timeoutSec = timeoutSec,
                            onResult = { msg ->
                                scope.launch { snackbarHostState.showSnackbar(msg) }
                            },
                            onSaved = onSaved
                        )
                    },
                    onSwitchChannel = { name ->
                        viewModel.switchBrainChannel(name) { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    },
                    onRenameChannel = { oldName, newName ->
                        viewModel.renameBrainChannel(oldName, newName) { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    },
                    onDeleteChannel = { name ->
                        viewModel.deleteBrainChannel(name) { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    },
                    onFetchModels = { url, key ->
                        viewModel.fetchModels(url, key)
                    },
                    onUpdateWatchSettings = { interval, width, threshold, memSize, unlimited ->
                        viewModel.updateWatchSettings(interval, width, threshold, memSize, unlimited)
                    },
                    onClearMemory = {
                        viewModel.clearMemory()
                    },
                    onTestVision = { draft ->
                        viewModel.runTestVision(context, draft)
                    },
                    onSelectPreset = { name ->
                        viewModel.selectPreset(name)
                    },
                    onSavePreset = { name, prompt, onSaved ->
                        viewModel.savePreset(
                            name = name,
                            prompt = prompt,
                            onResult = { msg ->
                                scope.launch { snackbarHostState.showSnackbar(msg) }
                            },
                            onSaved = onSaved
                        )
                    },
                    onRenamePreset = { oldName, newName ->
                        viewModel.renamePreset(oldName, newName) { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    },
                    onDeletePreset = { name ->
                        viewModel.deletePreset(name) { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    },
                    onToggleAppendFormat = { enabled ->
                        viewModel.setAppendFormatPrompt(enabled)
                    },
                    onSaveFormatTemplate = { text ->
                        viewModel.saveFormatPromptText(text) { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    },
                    onResetFormatTemplate = {
                        viewModel.resetFormatPromptText { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    }
                )

                2 -> VoiceScreen(
                    isDarkTheme = settings.isDarkTheme,
                    voiceSettings = settings.voice,
                    ttsState = ttsState,
                    petState = petState,
                    ttsModelFetchState = ttsModelFetchState,
                    ttsVoiceFetchState = ttsVoiceFetchState,
                    unsavedGuard = unsavedGuard,
                    onToggleTtsEnabled = { viewModel.setTtsEnabled(it) },
                    onSelectBackend = { viewModel.setTtsBackend(it) },
                    onVolumeChange = { viewModel.updateVolume(it) },
                    onSelectSystemEngine = { viewModel.selectTtsEngine(it) },
                    onSelectSystemVoice = { viewModel.selectTtsVoice(it) },
                    onSystemSpeechRateChange = { viewModel.updateSpeechRate(it) },
                    onRefreshSystemTts = { viewModel.refreshTts() },
                    onSaveOpenAiChannel = { name, url, key, model, voice, speed, fmt, instructions, timeoutSec, onSaved ->
                        viewModel.saveOpenAiTtsChannel(
                            channelName = name,
                            baseUrl = url,
                            apiKey = key,
                            model = model,
                            voice = voice,
                            speed = speed,
                            responseFormat = fmt,
                            instructions = instructions,
                            timeoutSec = timeoutSec,
                            onResult = { msg ->
                                scope.launch { snackbarHostState.showSnackbar(msg) }
                            },
                            onSaved = onSaved
                        )
                    },
                    onSwitchOpenAiChannel = { name ->
                        viewModel.switchOpenAiTtsChannel(name) { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    },
                    onRenameOpenAiChannel = { oldName, newName ->
                        viewModel.renameOpenAiTtsChannel(oldName, newName) { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    },
                    onDeleteOpenAiChannel = { name ->
                        viewModel.deleteOpenAiTtsChannel(name) { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    },
                    onFetchTtsModels = { url, key ->
                        viewModel.fetchTtsModels(url, key)
                    },
                    onFetchTtsVoices = { url, key ->
                        viewModel.fetchTtsVoices(url, key) { fallbackNote ->
                            scope.launch { snackbarHostState.showSnackbar(fallbackNote) }
                        }
                    },
                    onTestTextChange = { viewModel.updateTestText(it) },
                    onTestEmotionChange = { viewModel.updateTestEmotion(it) },
                    onTestSpeakAndBubble = { text, emotion, draftVoice ->
                        val bubbled = viewModel.testSpeakAndBubble(context, text, emotion, draftVoice)
                        if (!bubbled) {
                            scope.launch {
                                snackbarHostState.showSnackbar(s.noticeVoiceTestLocalStarted)
                            }
                        }
                    },
                    onStopSpeaking = { viewModel.stopSpeaking() }
                )

                3 -> AppearanceScreen(
                    isDarkTheme = settings.isDarkTheme,
                    skins = skins,
                    activeSkinId = settings.activeSkinId,
                    petScale = settings.petScale,
                    isPetRunning = petState.isServiceRunning && petState.isPetVisible,
                    onImportSkin = { uri ->
                        viewModel.importSkin(uri) { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    },
                    onSelectSkin = { skin ->
                        val localizedName = s.skinDisplayName(skin)
                        viewModel.selectSkin(skin.id, localizedName)
                        scope.launch {
                            snackbarHostState.showSnackbar(s.noticeSwitchedSkinFmt(localizedName))
                        }
                    },
                    onDeleteSkin = { skin ->
                        viewModel.deleteSkin(skin) { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    },
                    onScaleChange = { scale ->
                        viewModel.updatePetScale(scale)
                    },
                    onResetPosition = {
                        viewModel.resetPetPosition(context) { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    }
                )

                4 -> LogsScreen(
                    isDarkTheme = settings.isDarkTheme,
                    tokenStats = tokenStats,
                    logs = logs,
                    updateState = updateState,
                    onEnsureDateFresh = { viewModel.ensureTokenDateFresh() },
                    onResetTokenStats = { viewModel.resetTokenStats() },
                    onClearLogs = { viewModel.clearLogs() },
                    onExportLogsText = { onlyWarnError -> viewModel.exportLogsText(onlyWarnError) },
                    onCheckUpdateManual = {
                        viewModel.checkForUpdateManual { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    },
                    onShowMessage = { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                )
            }
        }
    }

    val targetBottomTab = pendingBottomTab
    if (targetBottomTab != null) {
        UnsavedChangesDialog(
            sectionName = unsavedGuard.sectionName.ifBlank { navTabs[selectedTab].label },
            onSaveAndContinue = {
                pendingBottomTab = null
                val saver = unsavedGuard.saveAction
                if (saver != null) {
                    saver { selectedTab = targetBottomTab }
                } else {
                    selectedTab = targetBottomTab
                }
            },
            onDiscardAndContinue = {
                pendingBottomTab = null
                unsavedGuard.discardAction?.invoke()
                selectedTab = targetBottomTab
            },
            onCancel = { pendingBottomTab = null }
        )
    }
}
