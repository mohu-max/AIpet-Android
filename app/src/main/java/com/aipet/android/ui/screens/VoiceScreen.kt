package com.aipet.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aipet.android.data.OpenAiTtsChannel
import com.aipet.android.data.TtsBackend
import com.aipet.android.data.VoiceSettings
import com.aipet.android.network.OpenAiEndpointKind
import com.aipet.android.network.UrlUtils
import com.aipet.android.pet.PetUiRuntimeState
import com.aipet.android.tts.TtsUiState
import com.aipet.android.ui.DirtyStatusBadge
import com.aipet.android.ui.ModelFetchUiState
import com.aipet.android.ui.UnsavedChangesDialog
import com.aipet.android.ui.UnsavedGuardController
import com.aipet.android.ui.VoiceFetchUiState
import com.aipet.android.ui.i18n.LocalStrings
import com.aipet.android.ui.theme.StatusGreen
import com.aipet.android.ui.theme.StatusGreenDark
import com.aipet.android.ui.theme.StatusRed
import com.aipet.android.ui.theme.StatusRedDark
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VoiceScreen(
    isDarkTheme: Boolean,
    voiceSettings: VoiceSettings,
    ttsState: TtsUiState,
    petState: PetUiRuntimeState,
    ttsModelFetchState: ModelFetchUiState,
    ttsVoiceFetchState: VoiceFetchUiState,
    unsavedGuard: UnsavedGuardController,
    onToggleTtsEnabled: (Boolean) -> Unit,
    onSelectBackend: (TtsBackend) -> Unit,
    onVolumeChange: (Float) -> Unit,
    // System native offline TTS
    onSelectSystemEngine: (String) -> Unit,
    onSelectSystemVoice: (String) -> Unit,
    onSystemSpeechRateChange: (Float) -> Unit,
    onRefreshSystemTts: () -> Unit,
    // OpenAI-compatible TTS channels & fetch
    onSaveOpenAiChannel: (
        name: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        voice: String,
        speed: Float,
        format: String,
        instructions: String,
        timeoutSec: Int,
        onSaved: (() -> Unit)?
    ) -> Unit,
    onSwitchOpenAiChannel: (String) -> Unit,
    onRenameOpenAiChannel: (String, String) -> Unit,
    onDeleteOpenAiChannel: (String) -> Unit,
    onFetchTtsModels: (baseUrl: String, apiKey: String) -> Unit,
    onFetchTtsVoices: (baseUrl: String, apiKey: String) -> Unit,
    // Common test bar
    onTestTextChange: (String) -> Unit,
    onTestEmotionChange: (String) -> Unit,
    onTestSpeakAndBubble: (text: String, emotion: String, draftVoice: VoiceSettings) -> Unit,
    onStopSpeaking: () -> Unit
) {
    val s = LocalStrings.current
    val greenColor = if (isDarkTheme) StatusGreenDark else StatusGreen
    val redColor = if (isDarkTheme) StatusRedDark else StatusRed

    // OpenAI TTS draft state (synced when switching/saving channel)
    var openAiBaseUrl by remember(voiceSettings.activeChannelName, voiceSettings.openAiBaseUrl) {
        mutableStateOf(voiceSettings.openAiBaseUrl)
    }
    var openAiApiKey by remember(voiceSettings.activeChannelName, voiceSettings.openAiApiKey) {
        mutableStateOf(voiceSettings.openAiApiKey)
    }
    var openAiModel by remember(voiceSettings.activeChannelName, voiceSettings.openAiModel) {
        mutableStateOf(voiceSettings.openAiModel)
    }
    var openAiVoice by remember(voiceSettings.activeChannelName, voiceSettings.openAiVoice) {
        mutableStateOf(voiceSettings.openAiVoice)
    }
    var openAiSpeed by remember(voiceSettings.activeChannelName, voiceSettings.openAiSpeed) {
        mutableFloatStateOf(voiceSettings.openAiSpeed)
    }
    var openAiFormat by remember(voiceSettings.activeChannelName, voiceSettings.openAiFormat) {
        mutableStateOf(voiceSettings.openAiFormat)
    }
    var openAiInstructions by remember(voiceSettings.activeChannelName, voiceSettings.openAiInstructions) {
        mutableStateOf(voiceSettings.openAiInstructions)
    }
    var openAiTimeoutInput by remember(voiceSettings.activeChannelName, voiceSettings.openAiTimeoutSec) {
        mutableStateOf(voiceSettings.openAiTimeoutSec.toString())
    }

    val resolvedOpenAiTimeoutSec = (openAiTimeoutInput.trim().toIntOrNull() ?: voiceSettings.openAiTimeoutSec)
        .coerceIn(OpenAiTtsChannel.MIN_TIMEOUT_SEC, OpenAiTtsChannel.MAX_TIMEOUT_SEC)

    val isOpenAiDirty = remember(
        voiceSettings.backend,
        openAiBaseUrl, openAiApiKey, openAiModel, openAiVoice, openAiSpeed, openAiFormat, openAiInstructions, openAiTimeoutInput,
        voiceSettings
    ) {
        val parsedTimeout = openAiTimeoutInput.trim().toIntOrNull()
        voiceSettings.backend == TtsBackend.OPENAI && (
            openAiBaseUrl.trim() != voiceSettings.openAiBaseUrl.trim() ||
                openAiApiKey.trim() != voiceSettings.openAiApiKey.trim() ||
                openAiModel.trim() != voiceSettings.openAiModel.trim() ||
                openAiVoice.trim() != voiceSettings.openAiVoice.trim() ||
                abs(openAiSpeed - voiceSettings.openAiSpeed) > 0.001f ||
                openAiFormat != voiceSettings.openAiFormat ||
                openAiInstructions.trim() != voiceSettings.openAiInstructions.trim() ||
                parsedTimeout != voiceSettings.openAiTimeoutSec
            )
    }

    val resetOpenAiDraft = {
        openAiBaseUrl = voiceSettings.openAiBaseUrl
        openAiApiKey = voiceSettings.openAiApiKey
        openAiModel = voiceSettings.openAiModel
        openAiVoice = voiceSettings.openAiVoice
        openAiSpeed = voiceSettings.openAiSpeed
        openAiFormat = voiceSettings.openAiFormat
        openAiInstructions = voiceSettings.openAiInstructions
        openAiTimeoutInput = voiceSettings.openAiTimeoutSec.toString()
    }

    DisposableEffect(Unit) {
        onDispose {
            unsavedGuard.clear()
        }
    }

    SideEffect {
        unsavedGuard.sectionName = s.voiceChannelGuardFmt(voiceSettings.activeChannelName)
        unsavedGuard.isDirtyProvider = { isOpenAiDirty }
        unsavedGuard.saveAction = { onSaved ->
            val clampedTimeout = (openAiTimeoutInput.trim().toIntOrNull() ?: OpenAiTtsChannel.DEFAULT_TIMEOUT_SEC)
                .coerceIn(OpenAiTtsChannel.MIN_TIMEOUT_SEC, OpenAiTtsChannel.MAX_TIMEOUT_SEC)
            openAiTimeoutInput = clampedTimeout.toString()
            onSaveOpenAiChannel(
                voiceSettings.activeChannelName,
                openAiBaseUrl,
                openAiApiKey,
                openAiModel,
                openAiVoice,
                openAiSpeed,
                openAiFormat,
                openAiInstructions,
                clampedTimeout,
                onSaved
            )
        }
        unsavedGuard.discardAction = resetOpenAiDraft
    }

    var showApiKey by remember { mutableStateOf(false) }
    var systemEngineExpanded by remember { mutableStateOf(false) }
    var systemVoiceExpanded by remember { mutableStateOf(false) }
    var openAiChannelExpanded by remember { mutableStateOf(false) }

    var showSaveAsDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showTtsModelPicker by remember { mutableStateOf(false) }
    var showTtsVoicePicker by remember { mutableStateOf(false) }
    var pendingChannelSwitch by remember { mutableStateOf<String?>(null) }
    var pendingBackendSwitch by remember { mutableStateOf<TtsBackend?>(null) }

    val endpointPreview = remember(openAiBaseUrl, s) {
        UrlUtils.formatEndpointPreview(openAiBaseUrl, OpenAiEndpointKind.TTS, s)
    }
    val endpointValid = remember(openAiBaseUrl) {
        UrlUtils.normalizeOpenAiUrl(openAiBaseUrl, OpenAiEndpointKind.TTS).valid
    }

    val draftVoiceSnapshot = voiceSettings.copy(
        openAiBaseUrl = openAiBaseUrl.trim(),
        openAiApiKey = openAiApiKey.trim(),
        openAiModel = openAiModel.trim(),
        openAiVoice = openAiVoice.trim(),
        openAiSpeed = openAiSpeed,
        openAiFormat = openAiFormat,
        openAiInstructions = openAiInstructions,
        openAiTimeoutSec = resolvedOpenAiTimeoutSec
    )

    val selectedSystemEngineLabel = ttsState.engines
        .firstOrNull { it.packageName == ttsState.selectedEnginePackage }
        ?.let { if (it.isDefault) s.systemDefaultTagFmt(it.label) else it.label }
        ?: ttsState.selectedEnginePackage.ifBlank { s.systemDefaultEngineFallback }

    val selectedSystemVoiceLabel = ttsState.voices
        .firstOrNull { it.name == ttsState.selectedVoiceName }
        ?.displayLabel
        ?: if (ttsState.voices.isEmpty()) s.useEngineDefaultVoice else s.selectVoiceHint

    val backends = listOf(TtsBackend.SYSTEM, TtsBackend.OPENAI)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Top Backend Segmented Switcher
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                backends.forEachIndexed { index, backend ->
                    SegmentedButton(
                        selected = voiceSettings.backend == backend,
                        onClick = {
                            if (voiceSettings.backend != backend) {
                                if (isOpenAiDirty) {
                                    pendingBackendSwitch = backend
                                } else {
                                    onSelectBackend(backend)
                                }
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = backends.size),
                        label = {
                            Text(
                                text = s.ttsBackendLabel(backend),
                                fontWeight = if (voiceSettings.backend == backend) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    )
                }
            }
        }

        // 2. Universal Voice Control Card (Global Toggle + Shared Volume)
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(
                                    if (voiceSettings.ttsEnabled) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (voiceSettings.ttsEnabled) {
                                    Icons.AutoMirrored.Rounded.VolumeUp
                                } else {
                                    Icons.AutoMirrored.Rounded.VolumeOff
                                },
                                contentDescription = null,
                                tint = if (voiceSettings.ttsEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = s.enableTtsTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (voiceSettings.ttsEnabled) {
                                    s.currentEngineFmt(s.ttsBackendLabel(voiceSettings.backend))
                                } else {
                                    s.silentModeDesc
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = voiceSettings.ttsEnabled,
                            onCheckedChange = onToggleTtsEnabled
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = s.globalVolumeLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${(voiceSettings.volume * 100).roundToInt()}%",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = voiceSettings.volume,
                            onValueChange = onVolumeChange,
                            valueRange = 0f..1f
                        )
                    }
                }
            }
        }

        // 3. Engine-Specific Configuration Section
        if (voiceSettings.backend == TtsBackend.SYSTEM) {
            // System Native Offline TTS Status Card
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = s.systemTtsTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (ttsState.isReady) greenColor else redColor)
                                )
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            val localizedTtsStatus = when {
                                ttsState.isInitializing -> s.systemTtsInitializing
                                ttsState.isReady -> s.systemTtsReadyFmt(
                                    ttsState.engines.firstOrNull { it.packageName == ttsState.selectedEnginePackage }?.label
                                        ?: s.systemDefaultEngineFallback,
                                    ttsState.voices.size
                                )
                                else -> s.systemTtsUnavailable
                            }
                            Text(
                                text = localizedTtsStatus,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = onRefreshSystemTts) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = s.refreshTtsDesc,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // System Engine & Voice Selector Card
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = s.systemEngineVoiceTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        ExposedDropdownMenuBox(
                            expanded = systemEngineExpanded,
                            onExpandedChange = {
                                if (ttsState.engines.isNotEmpty()) {
                                    systemEngineExpanded = !systemEngineExpanded
                                }
                            }
                        ) {
                            OutlinedTextField(
                                value = selectedSystemEngineLabel,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(s.voiceEngineCountFmt(ttsState.engines.size)) },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = systemEngineExpanded)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp)
                            )
                            ExposedDropdownMenu(
                                expanded = systemEngineExpanded,
                                onDismissRequest = { systemEngineExpanded = false }
                            ) {
                                ttsState.engines.forEach { engine ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = if (engine.isDefault) s.systemDefaultTagFmt(engine.label) else engine.label,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = engine.packageName,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        },
                                        onClick = {
                                            systemEngineExpanded = false
                                            onSelectSystemEngine(engine.packageName)
                                        }
                                    )
                                }
                            }
                        }

                        ExposedDropdownMenuBox(
                            expanded = systemVoiceExpanded,
                            onExpandedChange = {
                                if (ttsState.voices.isNotEmpty()) {
                                    systemVoiceExpanded = !systemVoiceExpanded
                                }
                            }
                        ) {
                            OutlinedTextField(
                                value = selectedSystemVoiceLabel,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(s.availableVoicesCountFmt(ttsState.voices.size)) },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = systemVoiceExpanded)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp)
                            )
                            ExposedDropdownMenu(
                                expanded = systemVoiceExpanded,
                                onDismissRequest = { systemVoiceExpanded = false }
                            ) {
                                ttsState.voices.take(60).forEach { voice ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = voice.displayLabel,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        onClick = {
                                            systemVoiceExpanded = false
                                            onSelectSystemVoice(voice.name)
                                        }
                                    )
                                }
                            }
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(s.speechRateLabel, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    text = String.format(Locale.US, "%.2fx", ttsState.speechRate),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = ttsState.speechRate,
                                onValueChange = onSystemSpeechRateChange,
                                valueRange = 0.5f..2.0f,
                                steps = 14
                            )
                        }
                    }
                }
            }
        } else {
            // OpenAI-Compatible TTS Channel Management Card
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = s.openAiTtsChannelsTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            DirtyStatusBadge(isDirty = isOpenAiDirty, isDarkTheme = isDarkTheme)
                        }

                        ExposedDropdownMenuBox(
                            expanded = openAiChannelExpanded,
                            onExpandedChange = { openAiChannelExpanded = !openAiChannelExpanded }
                        ) {
                            OutlinedTextField(
                                value = voiceSettings.activeChannelName,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(s.currentChannelCountFmt(voiceSettings.channels.size)) },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = openAiChannelExpanded)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp)
                            )
                            ExposedDropdownMenu(
                                expanded = openAiChannelExpanded,
                                onDismissRequest = { openAiChannelExpanded = false }
                            ) {
                                voiceSettings.channels.forEach { ch ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = ch.name,
                                                    fontWeight = if (ch.name == voiceSettings.activeChannelName) {
                                                        FontWeight.Bold
                                                    } else {
                                                        FontWeight.Medium
                                                    }
                                                )
                                                Text(
                                                    text = "${ch.model} / ${ch.voice} · ${ch.baseUrl}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        },
                                        trailingIcon = if (ch.name == voiceSettings.activeChannelName) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        } else null,
                                        onClick = {
                                            openAiChannelExpanded = false
                                            if (ch.name != voiceSettings.activeChannelName) {
                                                if (isOpenAiDirty) {
                                                    pendingChannelSwitch = ch.name
                                                } else {
                                                    onSwitchOpenAiChannel(ch.name)
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    val clampedTimeout = (openAiTimeoutInput.trim().toIntOrNull() ?: OpenAiTtsChannel.DEFAULT_TIMEOUT_SEC)
                                        .coerceIn(OpenAiTtsChannel.MIN_TIMEOUT_SEC, OpenAiTtsChannel.MAX_TIMEOUT_SEC)
                                    openAiTimeoutInput = clampedTimeout.toString()
                                    onSaveOpenAiChannel(
                                        voiceSettings.activeChannelName,
                                        openAiBaseUrl,
                                        openAiApiKey,
                                        openAiModel,
                                        openAiVoice,
                                        openAiSpeed,
                                        openAiFormat,
                                        openAiInstructions,
                                        clampedTimeout,
                                        null
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = if (isOpenAiDirty) {
                                    ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFD97706),
                                        contentColor = Color.White
                                    )
                                } else {
                                    ButtonDefaults.buttonColors()
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(if (isOpenAiDirty) s.saveChanges else s.saveCurrent, fontWeight = if (isOpenAiDirty) FontWeight.Bold else FontWeight.Medium)
                            }

                            OutlinedButton(
                                onClick = { showSaveAsDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(s.saveAs)
                            }

                            OutlinedButton(
                                onClick = { showRenameDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(s.rename)
                            }

                            if (voiceSettings.channels.size > 1) {
                                OutlinedButton(
                                    onClick = { showDeleteConfirm = true },
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = null,
                                        tint = redColor,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(s.delete, color = redColor)
                                }
                            }
                        }
                    }
                }
            }

            // OpenAI-Compatible TTS API Config Card
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = s.openAiTtsConfigTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (isOpenAiDirty) {
                                DirtyStatusBadge(isDirty = true, isDarkTheme = isDarkTheme)
                            }
                        }

                        // Base URL + Real-time Preview
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedTextField(
                                value = openAiBaseUrl,
                                onValueChange = { openAiBaseUrl = it },
                                label = { Text(s.ttsBaseUrlLabel) },
                                placeholder = { Text(s.ttsBaseUrlPlaceholder) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp)
                            )
                            Text(
                                text = endpointPreview,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = if (endpointValid) MaterialTheme.colorScheme.primary else redColor,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }

                        // API Key (optional)
                        OutlinedTextField(
                            value = openAiApiKey,
                            onValueChange = { openAiApiKey = it },
                            label = { Text(s.ttsApiKeyLabel) },
                            placeholder = { Text(s.ttsApiKeyPlaceholder) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            visualTransformation = if (showApiKey) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(onClick = { showApiKey = !showApiKey }) {
                                    Icon(
                                        imageVector = if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (showApiKey) s.hideKeyDesc else s.showKeyDesc
                                    )
                                }
                            },
                            shape = RoundedCornerShape(14.dp)
                        )

                        // Model + Fetch Models + Searchable Picker
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = openAiModel,
                                onValueChange = { openAiModel = it },
                                label = { Text(s.ttsModelIdLabel) },
                                placeholder = { Text(s.ttsModelIdPlaceholder) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { onFetchTtsModels(openAiBaseUrl, openAiApiKey) },
                                    enabled = !ttsModelFetchState.isFetching && endpointValid,
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    if (ttsModelFetchState.isFetching) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (ttsModelFetchState.isFetching) s.fetching else s.fetchModels)
                                }

                                if (ttsModelFetchState.models.isNotEmpty()) {
                                    Button(
                                        onClick = { showTtsModelPicker = true },
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(s.selectModelCountFmt(ttsModelFetchState.models.size))
                                    }
                                }
                            }

                            if (ttsModelFetchState.statusMessage.isNotBlank()) {
                                Text(
                                    text = ttsModelFetchState.statusMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (ttsModelFetchState.isError) redColor else greenColor
                                )
                            }
                        }

                        // Voice + Smart Multi-path Probe + Searchable Picker
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = openAiVoice,
                                onValueChange = { openAiVoice = it },
                                label = { Text(s.ttsVoiceLabel) },
                                placeholder = { Text(s.ttsVoicePlaceholder) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { onFetchTtsVoices(openAiBaseUrl, openAiApiKey) },
                                    enabled = !ttsVoiceFetchState.isFetching && endpointValid,
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    if (ttsVoiceFetchState.isFetching) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (ttsVoiceFetchState.isFetching) s.probingVoices else s.fetchVoices)
                                }

                                val voiceListForPicker = ttsVoiceFetchState.voices.ifEmpty { UrlUtils.OPENAI_STANDARD_VOICES }
                                Button(
                                    onClick = { showTtsVoicePicker = true },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        if (ttsVoiceFetchState.voices.isNotEmpty()) {
                                            s.selectVoiceCountFmt(voiceListForPicker.size)
                                        } else {
                                            s.presetVoicesCountFmt(voiceListForPicker.size)
                                        }
                                    )
                                }
                            }

                            if (ttsVoiceFetchState.statusMessage.isNotBlank()) {
                                Text(
                                    text = ttsVoiceFetchState.statusMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = when {
                                        ttsVoiceFetchState.isError -> redColor
                                        ttsVoiceFetchState.usedFallback -> MaterialTheme.colorScheme.primary
                                        else -> greenColor
                                    }
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        // Speed slider (0.5 ~ 2.0)
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(s.ttsSpeedLabel, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    text = String.format(Locale.US, "%.2fx", openAiSpeed),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = openAiSpeed,
                                onValueChange = { openAiSpeed = (it * 20).roundToInt() / 20f },
                                valueRange = 0.5f..2.0f
                            )
                        }

                        // Audio Format (mp3 / wav, default mp3)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = s.audioFormatLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            val formats = OpenAiTtsChannel.VALID_FORMATS
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                formats.forEachIndexed { idx, fmt ->
                                    SegmentedButton(
                                        selected = openAiFormat == fmt,
                                        onClick = { openAiFormat = fmt },
                                        shape = SegmentedButtonDefaults.itemShape(idx, formats.size),
                                        label = {
                                            Text(
                                                text = if (fmt == "wav") s.wavFormatLabel else s.mp3FormatLabel,
                                                maxLines = 1
                                            )
                                        }
                                    )
                                }
                            }
                        }

                        // Instructions template
                        OutlinedTextField(
                            value = openAiInstructions,
                            onValueChange = { openAiInstructions = it },
                            label = { Text(s.instructionsLabel) },
                            placeholder = { Text(s.instructionsPlaceholder) },
                            supportingText = {
                                Text(s.instructionsSupporting)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(14.dp)
                        )

                        // Request Timeout (seconds, default 180s, 10~600s)
                        val parsedTtsTimeout = openAiTimeoutInput.trim().toIntOrNull()
                        val isTtsTimeoutOutOfRange = parsedTtsTimeout == null ||
                            parsedTtsTimeout !in OpenAiTtsChannel.MIN_TIMEOUT_SEC..OpenAiTtsChannel.MAX_TIMEOUT_SEC
                        OutlinedTextField(
                            value = openAiTimeoutInput,
                            onValueChange = { raw ->
                                openAiTimeoutInput = raw.filter { it.isDigit() }.take(3)
                            },
                            label = { Text(s.ttsTimeoutLabel) },
                            placeholder = { Text(OpenAiTtsChannel.DEFAULT_TIMEOUT_SEC.toString()) },
                            supportingText = { Text(s.ttsTimeoutSupporting) },
                            isError = openAiTimeoutInput.isNotEmpty() && isTtsTimeoutOutOfRange,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        )
                    }
                }
            }
        }

        // 4. Common Test Playback & Bubble Card
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = s.voiceTestTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = when {
                                    ttsState.isSynthesizing -> s.statusSynthesizing
                                    ttsState.isSpeaking -> s.statusSpeaking
                                    petState.isServiceRunning && petState.isPetVisible -> s.statusPetLinked
                                    else -> s.statusLocalOnly
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = voiceSettings.testText,
                        onValueChange = onTestTextChange,
                        label = { Text(s.testTextLabel) },
                        placeholder = { Text(s.testTextPlaceholder) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(14.dp)
                    )

                    OutlinedTextField(
                        value = voiceSettings.testEmotion,
                        onValueChange = onTestEmotionChange,
                        label = { Text(s.testEmotionLabel) },
                        placeholder = { Text(s.testEmotionPlaceholder) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                onTestSpeakAndBubble(
                                    voiceSettings.testText,
                                    voiceSettings.testEmotion,
                                    draftVoiceSnapshot
                                )
                            },
                            enabled = voiceSettings.testText.isNotBlank() && !ttsState.isSynthesizing,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            if (ttsState.isSynthesizing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Campaign,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (ttsState.isSynthesizing) s.synthesizingAudioBtn else s.testSpeakAndBubbleBtn,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (ttsState.isSpeaking || ttsState.isSynthesizing) {
                            OutlinedButton(
                                onClick = onStopSpeaking,
                                modifier = Modifier.height(48.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.StopCircle,
                                    contentDescription = s.stopSpeakingDesc,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Dialogs for OpenAI TTS channel management & searchable pickers
    if (showSaveAsDialog) {
        VoiceTextInputDialog(
            title = s.saveAsNewVoiceChannelTitle,
            label = s.newChannelNameLabel,
            initialValue = "",
            confirmText = s.save,
            onDismiss = { showSaveAsDialog = false },
            onConfirm = { newName ->
                showSaveAsDialog = false
                val clampedTimeout = (openAiTimeoutInput.trim().toIntOrNull() ?: OpenAiTtsChannel.DEFAULT_TIMEOUT_SEC)
                    .coerceIn(OpenAiTtsChannel.MIN_TIMEOUT_SEC, OpenAiTtsChannel.MAX_TIMEOUT_SEC)
                openAiTimeoutInput = clampedTimeout.toString()
                onSaveOpenAiChannel(
                    newName,
                    openAiBaseUrl,
                    openAiApiKey,
                    openAiModel,
                    openAiVoice,
                    openAiSpeed,
                    openAiFormat,
                    openAiInstructions,
                    clampedTimeout,
                    null
                )
            }
        )
    }

    val targetChannel = pendingChannelSwitch
    if (targetChannel != null) {
        UnsavedChangesDialog(
            sectionName = s.voiceChannelGuardFmt(voiceSettings.activeChannelName),
            onSaveAndContinue = {
                pendingChannelSwitch = null
                val clampedTimeout = (openAiTimeoutInput.trim().toIntOrNull() ?: OpenAiTtsChannel.DEFAULT_TIMEOUT_SEC)
                    .coerceIn(OpenAiTtsChannel.MIN_TIMEOUT_SEC, OpenAiTtsChannel.MAX_TIMEOUT_SEC)
                openAiTimeoutInput = clampedTimeout.toString()
                onSaveOpenAiChannel(
                    voiceSettings.activeChannelName,
                    openAiBaseUrl,
                    openAiApiKey,
                    openAiModel,
                    openAiVoice,
                    openAiSpeed,
                    openAiFormat,
                    openAiInstructions,
                    clampedTimeout
                ) {
                    onSwitchOpenAiChannel(targetChannel)
                }
            },
            onDiscardAndContinue = {
                pendingChannelSwitch = null
                resetOpenAiDraft()
                onSwitchOpenAiChannel(targetChannel)
            },
            onCancel = { pendingChannelSwitch = null }
        )
    }

    val targetBackend = pendingBackendSwitch
    if (targetBackend != null) {
        UnsavedChangesDialog(
            sectionName = s.voiceChannelGuardFmt(voiceSettings.activeChannelName),
            onSaveAndContinue = {
                pendingBackendSwitch = null
                val clampedTimeout = (openAiTimeoutInput.trim().toIntOrNull() ?: OpenAiTtsChannel.DEFAULT_TIMEOUT_SEC)
                    .coerceIn(OpenAiTtsChannel.MIN_TIMEOUT_SEC, OpenAiTtsChannel.MAX_TIMEOUT_SEC)
                openAiTimeoutInput = clampedTimeout.toString()
                onSaveOpenAiChannel(
                    voiceSettings.activeChannelName,
                    openAiBaseUrl,
                    openAiApiKey,
                    openAiModel,
                    openAiVoice,
                    openAiSpeed,
                    openAiFormat,
                    openAiInstructions,
                    clampedTimeout
                ) {
                    onSelectBackend(targetBackend)
                }
            },
            onDiscardAndContinue = {
                pendingBackendSwitch = null
                resetOpenAiDraft()
                onSelectBackend(targetBackend)
            },
            onCancel = { pendingBackendSwitch = null }
        )
    }

    if (showRenameDialog) {
        VoiceTextInputDialog(
            title = s.renameVoiceChannelTitle,
            label = s.newNameLabel,
            initialValue = voiceSettings.activeChannelName,
            confirmText = s.confirm,
            onDismiss = { showRenameDialog = false },
            onConfirm = { newName ->
                showRenameDialog = false
                onRenameOpenAiChannel(voiceSettings.activeChannelName, newName)
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(s.deleteVoiceChannelTitle) },
            text = { Text(s.deleteVoiceChannelConfirmFmt(voiceSettings.activeChannelName)) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDeleteOpenAiChannel(voiceSettings.activeChannelName)
                }) {
                    Text(s.delete, color = redColor)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text(s.cancel) }
            }
        )
    }

    if (showTtsModelPicker) {
        SearchableItemPickerDialog(
            title = s.chooseTtsModelTitle,
            placeholder = s.searchTtsModelPlaceholder,
            items = ttsModelFetchState.models,
            selectedItem = openAiModel,
            onDismiss = { showTtsModelPicker = false },
            onSelect = { chosen ->
                openAiModel = chosen
                showTtsModelPicker = false
            }
        )
    }

    if (showTtsVoicePicker) {
        val voices = ttsVoiceFetchState.voices.ifEmpty { UrlUtils.OPENAI_STANDARD_VOICES }
        SearchableItemPickerDialog(
            title = s.chooseTtsVoiceTitle,
            placeholder = s.searchTtsVoicePlaceholder,
            items = voices,
            selectedItem = openAiVoice,
            onDismiss = { showTtsVoicePicker = false },
            onSelect = { chosen ->
                openAiVoice = chosen
                showTtsVoicePicker = false
            }
        )
    }
}

@Composable
private fun VoiceTextInputDialog(
    title: String,
    label: String,
    initialValue: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val s = LocalStrings.current
    var text by remember(initialValue) { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text.trim()) },
                enabled = text.isNotBlank()
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        }
    )
}

@Composable
private fun SearchableItemPickerDialog(
    title: String,
    placeholder: String,
    items: List<String>,
    selectedItem: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    val s = LocalStrings.current
    var query by remember { mutableStateOf("") }
    val filtered = remember(items, query) {
        val kw = query.trim().lowercase()
        if (kw.isEmpty()) {
            items
        } else {
            val tokens = kw.split(Regex("\\s+")).filter { it.isNotEmpty() }
            items.filter { m ->
                val low = m.lowercase()
                tokens.all { it in low }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.pickerCountTitleFmt(title, filtered.size)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(placeholder) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(filtered) { value ->
                        val isSelected = value == selectedItem
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                    else MaterialTheme.colorScheme.surface
                                )
                                .clickable { onSelect(value) }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = value,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                text = s.noMatchingItemHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(s.close) }
        }
    )
}
