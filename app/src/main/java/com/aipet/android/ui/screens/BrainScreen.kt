package com.aipet.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RemoveRedEye
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.aipet.android.data.BrainSettings
import com.aipet.android.network.OpenAiEndpointKind
import com.aipet.android.network.UrlUtils
import com.aipet.android.pet.PetUiRuntimeState
import com.aipet.android.ui.DirtyStatusBadge
import com.aipet.android.ui.ModelFetchUiState
import com.aipet.android.ui.UnsavedChangesDialog
import com.aipet.android.ui.UnsavedGuardController
import com.aipet.android.ui.theme.StatusGreen
import com.aipet.android.ui.theme.StatusGreenDark
import com.aipet.android.ui.theme.StatusRed
import com.aipet.android.ui.theme.StatusRedDark
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrainScreen(
    isDarkTheme: Boolean,
    brainSettings: BrainSettings,
    petState: PetUiRuntimeState,
    modelFetchState: ModelFetchUiState,
    unsavedGuard: UnsavedGuardController,
    onSaveChannel: (
        channelName: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        temperature: Float,
        disableThinking: Boolean,
        reasoningEffort: String,
        onSaved: (() -> Unit)?
    ) -> Unit,
    onSwitchChannel: (String) -> Unit,
    onRenameChannel: (String, String) -> Unit,
    onDeleteChannel: (String) -> Unit,
    onFetchModels: (baseUrl: String, apiKey: String) -> Unit,
    onUpdateWatchSettings: (intervalSec: Int?, maxWidth: Int?, diffThreshold: Float?, memorySize: Int?, unlimitedMemory: Boolean?) -> Unit,
    onClearMemory: () -> Unit,
    onTestVision: (BrainSettings) -> Unit,
    onSelectPreset: (String) -> Unit,
    onSavePreset: (name: String, prompt: String, onSaved: (() -> Unit)?) -> Unit,
    onRenamePreset: (oldName: String, newName: String) -> Unit,
    onDeletePreset: (name: String) -> Unit,
    onToggleAppendFormat: (Boolean) -> Unit,
    onSaveFormatTemplate: (String) -> Unit,
    onResetFormatTemplate: () -> Unit
) {
    var subTab by rememberSaveable { mutableIntStateOf(0) }
    var pendingSubTab by remember { mutableStateOf<Int?>(null) }
    val tabs = listOf("模型与看屏", "人设预设")

    DisposableEffect(Unit) {
        onDispose {
            unsavedGuard.clear()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Top Segmented Tab Switcher
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { index, title ->
                    SegmentedButton(
                        selected = subTab == index,
                        onClick = {
                            if (subTab != index) {
                                if (unsavedGuard.isDirty()) {
                                    pendingSubTab = index
                                } else {
                                    subTab = index
                                }
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size),
                        label = {
                            Text(
                                text = title,
                                fontWeight = if (subTab == index) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    )
                }
            }
        }

        if (subTab == 0) {
            ModelAndWatchSubTab(
                isDarkTheme = isDarkTheme,
                brainSettings = brainSettings,
                petState = petState,
                modelFetchState = modelFetchState,
                unsavedGuard = unsavedGuard,
                onSaveChannel = onSaveChannel,
                onSwitchChannel = onSwitchChannel,
                onRenameChannel = onRenameChannel,
                onDeleteChannel = onDeleteChannel,
                onFetchModels = onFetchModels,
                onUpdateWatchSettings = onUpdateWatchSettings,
                onClearMemory = onClearMemory,
                onTestVision = onTestVision
            )
        } else {
            PersonaPresetsSubTab(
                isDarkTheme = isDarkTheme,
                brainSettings = brainSettings,
                unsavedGuard = unsavedGuard,
                onSelectPreset = onSelectPreset,
                onSavePreset = onSavePreset,
                onRenamePreset = onRenamePreset,
                onDeletePreset = onDeletePreset,
                onToggleAppendFormat = onToggleAppendFormat,
                onSaveFormatTemplate = onSaveFormatTemplate,
                onResetFormatTemplate = onResetFormatTemplate
            )
        }
    }

    val targetSub = pendingSubTab
    if (targetSub != null) {
        UnsavedChangesDialog(
            sectionName = unsavedGuard.sectionName.ifBlank { tabs[subTab] },
            onSaveAndContinue = {
                pendingSubTab = null
                val saver = unsavedGuard.saveAction
                if (saver != null) {
                    saver { subTab = targetSub }
                } else {
                    subTab = targetSub
                }
            },
            onDiscardAndContinue = {
                pendingSubTab = null
                unsavedGuard.discardAction?.invoke()
                subTab = targetSub
            },
            onCancel = { pendingSubTab = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ModelAndWatchSubTab(
    isDarkTheme: Boolean,
    brainSettings: BrainSettings,
    petState: PetUiRuntimeState,
    modelFetchState: ModelFetchUiState,
    unsavedGuard: UnsavedGuardController,
    onSaveChannel: (String, String, String, String, Float, Boolean, String, (() -> Unit)?) -> Unit,
    onSwitchChannel: (String) -> Unit,
    onRenameChannel: (String, String) -> Unit,
    onDeleteChannel: (String) -> Unit,
    onFetchModels: (String, String) -> Unit,
    onUpdateWatchSettings: (Int?, Int?, Float?, Int?, Boolean?) -> Unit,
    onClearMemory: () -> Unit,
    onTestVision: (BrainSettings) -> Unit
) {
    // Draft form state synced when active channel switches or saves
    var baseUrl by remember(brainSettings.activeChannelName, brainSettings.baseUrl) {
        mutableStateOf(brainSettings.baseUrl)
    }
    var apiKey by remember(brainSettings.activeChannelName, brainSettings.apiKey) {
        mutableStateOf(brainSettings.apiKey)
    }
    var model by remember(brainSettings.activeChannelName, brainSettings.model) {
        mutableStateOf(brainSettings.model)
    }
    var temperature by remember(brainSettings.activeChannelName, brainSettings.temperature) {
        mutableFloatStateOf(brainSettings.temperature)
    }
    var disableThinking by remember(brainSettings.activeChannelName, brainSettings.disableThinking) {
        mutableStateOf(brainSettings.disableThinking)
    }
    var reasoningEffort by remember(brainSettings.activeChannelName, brainSettings.reasoningEffort) {
        mutableStateOf(brainSettings.reasoningEffort)
    }

    var memoryInputText by remember(brainSettings.memorySize) {
        mutableStateOf(brainSettings.memorySize.toString())
    }

    val isDirty = remember(
        baseUrl, apiKey, model, temperature, disableThinking, reasoningEffort, brainSettings
    ) {
        baseUrl.trim() != brainSettings.baseUrl.trim() ||
            apiKey.trim() != brainSettings.apiKey.trim() ||
            model.trim() != brainSettings.model.trim() ||
            abs(temperature - brainSettings.temperature) > 0.001f ||
            disableThinking != brainSettings.disableThinking ||
            reasoningEffort != brainSettings.reasoningEffort
    }

    val resetDraftToSaved = {
        baseUrl = brainSettings.baseUrl
        apiKey = brainSettings.apiKey
        model = brainSettings.model
        temperature = brainSettings.temperature
        disableThinking = brainSettings.disableThinking
        reasoningEffort = brainSettings.reasoningEffort
    }

    SideEffect {
        unsavedGuard.sectionName = "大脑 API 配置"
        unsavedGuard.isDirtyProvider = { isDirty }
        unsavedGuard.saveAction = { onSaved ->
            onSaveChannel(
                brainSettings.activeChannelName,
                baseUrl,
                apiKey,
                model,
                temperature,
                disableThinking,
                reasoningEffort,
                onSaved
            )
        }
        unsavedGuard.discardAction = resetDraftToSaved
    }

    var showApiKey by remember { mutableStateOf(false) }
    var channelMenuExpanded by remember { mutableStateOf(false) }
    var watchCardExpanded by rememberSaveable { mutableStateOf(false) }

    // Dialog states
    var showSaveAsDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showModelPickerDialog by remember { mutableStateOf(false) }
    var pendingChannelSwitch by remember { mutableStateOf<String?>(null) }

    val endpointPreview = remember(baseUrl) {
        UrlUtils.formatEndpointPreview(baseUrl, OpenAiEndpointKind.CHAT)
    }
    val endpointValid = remember(baseUrl) {
        UrlUtils.normalizeOpenAiUrl(baseUrl, OpenAiEndpointKind.CHAT).valid
    }

    val greenColor = if (isDarkTheme) StatusGreenDark else StatusGreen
    val redColor = if (isDarkTheme) StatusRedDark else StatusRed

    val draftSnapshot = brainSettings.copy(
        baseUrl = baseUrl.trim(),
        apiKey = apiKey.trim(),
        model = model.trim(),
        temperature = temperature,
        disableThinking = disableThinking,
        reasoningEffort = reasoningEffort
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Channel Management Card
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
                            text = "API 渠道管理",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        DirtyStatusBadge(isDirty = isDirty, isDarkTheme = isDarkTheme)
                    }

                    ExposedDropdownMenuBox(
                        expanded = channelMenuExpanded,
                        onExpandedChange = { channelMenuExpanded = !channelMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = brainSettings.activeChannelName,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("当前渠道（共 ${brainSettings.channels.size} 套）") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = channelMenuExpanded)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp)
                        )
                        ExposedDropdownMenu(
                            expanded = channelMenuExpanded,
                            onDismissRequest = { channelMenuExpanded = false }
                        ) {
                            brainSettings.channels.forEach { ch ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = ch.name,
                                                fontWeight = if (ch.name == brainSettings.activeChannelName) {
                                                    FontWeight.Bold
                                                } else {
                                                    FontWeight.Medium
                                                }
                                            )
                                            Text(
                                                text = "${ch.model.ifBlank { "未设模型" }} · ${ch.baseUrl}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    },
                                    trailingIcon = if (ch.name == brainSettings.activeChannelName) {
                                        {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    } else null,
                                    onClick = {
                                        channelMenuExpanded = false
                                        if (ch.name != brainSettings.activeChannelName) {
                                            if (isDirty) {
                                                pendingChannelSwitch = ch.name
                                            } else {
                                                onSwitchChannel(ch.name)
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
                                onSaveChannel(
                                    brainSettings.activeChannelName,
                                    baseUrl,
                                    apiKey,
                                    model,
                                    temperature,
                                    disableThinking,
                                    reasoningEffort,
                                    null
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = if (isDirty) {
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
                            Text(if (isDirty) "保存修改" else "保存当前", fontWeight = if (isDirty) FontWeight.Bold else FontWeight.Medium)
                        }

                        OutlinedButton(
                            onClick = { showSaveAsDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("另存为")
                        }

                        OutlinedButton(
                            onClick = { showRenameDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("重命名")
                        }

                        if (brainSettings.channels.size > 1) {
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
                                Text("删除", color = redColor)
                            }
                        }
                    }
                }
            }
        }

        // 2. Endpoint, API Key, Model & Thinking Mode Card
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
                            text = "多模态大模型配置",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (isDirty) {
                            DirtyStatusBadge(isDirty = true, isDarkTheme = isDarkTheme)
                        }
                    }

                    // Base URL + Real-time Endpoint Preview
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(
                            value = baseUrl,
                            onValueChange = { baseUrl = it },
                            label = { Text("Base URL（支持智能补全，末尾加 # 直连）") },
                            placeholder = { Text("例如 https://api.deepseek.com 或 .../api/v3") },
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
                            color = if (endpointValid) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                redColor
                            },
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }

                    // API Key
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("API Key") },
                        placeholder = { Text("sk-...") },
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
                                    contentDescription = if (showApiKey) "隐藏 Key" else "显示 Key"
                                )
                            }
                        },
                        shape = RoundedCornerShape(14.dp)
                    )

                    // Model Input + Fetch Models + Searchable Picker
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = model,
                            onValueChange = { model = it },
                            label = { Text("模型 ID（支持手动输入或搜索选取）") },
                            placeholder = { Text("例如 deepseek-chat / qwen-vl-max / gpt-4o-mini") },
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
                                onClick = { onFetchModels(baseUrl, apiKey) },
                                enabled = !modelFetchState.isFetching && endpointValid,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                if (modelFetchState.isFetching) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (modelFetchState.isFetching) "获取中..." else "获取模型")
                            }

                            if (modelFetchState.models.isNotEmpty()) {
                                Button(
                                    onClick = { showModelPickerDialog = true },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text("选择模型 (${modelFetchState.models.size})")
                                }
                            }
                        }

                        if (modelFetchState.statusMessage.isNotBlank()) {
                            Text(
                                text = modelFetchState.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (modelFetchState.isError) redColor else greenColor
                            )
                        }
                    }

                    // Temperature Slider
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("随机度 Temperature", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                text = String.format(Locale.US, "%.2f", temperature),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = temperature,
                            onValueChange = { temperature = (it * 20).roundToInt() / 20f },
                            valueRange = 0f..1.5f
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Thinking Mode Toggle + Reasoning Effort
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "关闭思考模式（适配 DeepSeek）",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (disableThinking) {
                                    "请求附带 thinking=disabled，响应更快；不支持该字段的渠道遇 400 自动降级重试"
                                } else {
                                    "已开启深度思考：自动放开 max_tokens 并拉长超时至 75s+"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Switch(
                            checked = disableThinking,
                            onCheckedChange = { disableThinking = it }
                        )
                    }

                    AnimatedVisibility(visible = !disableThinking) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "思考强度（reasoning_effort）",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val efforts = listOf("low" to "低 (low)", "medium" to "中 (medium)", "high" to "高 (high)")
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                efforts.forEachIndexed { idx, (key, label) ->
                                    SegmentedButton(
                                        selected = reasoningEffort == key,
                                        onClick = { reasoningEffort = key },
                                        shape = SegmentedButtonDefaults.itemShape(idx, efforts.size),
                                        label = { Text(label, maxLines = 1) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Collapsible "Watch Loop & Frame Diff Detection" Card (Default Collapsed)
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Header with Live Summary
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { watchCardExpanded = !watchCardExpanded }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "看屏循环与画面变化检测",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            val thresholdText = if (brainSettings.diffThreshold % 1f == 0f) {
                                "${brainSettings.diffThreshold.toInt()}%"
                            } else {
                                String.format(Locale.US, "%.1f%%", brainSettings.diffThreshold)
                            }
                            val memSummary = if (brainSettings.unlimitedMemory) {
                                "记忆 ${petState.memoryCount} 轮 (无限制)"
                            } else {
                                "记忆 ${petState.memoryCount}/${brainSettings.memorySize} 轮"
                            }
                            Text(
                                text = "每 ${brainSettings.intervalSec}s · 阈值 $thresholdText · $memSummary",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Icon(
                            imageVector = if (watchCardExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (watchCardExpanded) "收起" else "展开",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(visible = watchCardExpanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            // Watch Interval
                            SliderSettingRow(
                                label = "看屏检测间隔",
                                valueLabel = "${brainSettings.intervalSec} 秒",
                                value = brainSettings.intervalSec.toFloat(),
                                valueRange = 5f..120f,
                                onValueChange = { onUpdateWatchSettings(it.roundToInt(), null, null, null, null) }
                            )

                            // Compress Width
                            SliderSettingRow(
                                label = "截图压缩最大宽度（纯内存处理）",
                                valueLabel = "${brainSettings.maxWidth} px",
                                value = brainSettings.maxWidth.toFloat(),
                                valueRange = 360f..1280f,
                                onValueChange = {
                                    val snapped = (it / 40f).roundToInt() * 40
                                    onUpdateWatchSettings(null, snapped, null, null, null)
                                }
                            )

                            // Diff Threshold
                            SliderSettingRow(
                                label = "画面变化触发阈值（自动忽略小人与气泡）",
                                valueLabel = String.format(Locale.US, "%.1f%%", brainSettings.diffThreshold),
                                value = brainSettings.diffThreshold,
                                valueRange = 0.5f..20f,
                                onValueChange = {
                                    val snapped = (it * 2f).roundToInt() / 2f
                                    onUpdateWatchSettings(null, null, snapped, null, null)
                                }
                            )

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            // Unlimited Memory Switch + Arbitrary Non-Negative Integer Stepper/Input
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "无限制记忆",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (brainSettings.unlimitedMemory) {
                                            "保留完整会话历史不截断（当前已记忆 ${petState.memoryCount} 轮）"
                                        } else {
                                            "按下方指定轮数截断（当前 ${petState.memoryCount}/${brainSettings.memorySize} 轮）"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Switch(
                                    checked = brainSettings.unlimitedMemory,
                                    onCheckedChange = { enabled ->
                                        onUpdateWatchSettings(null, null, null, null, enabled)
                                    }
                                )
                            }

                            if (brainSettings.unlimitedMemory) {
                                Text(
                                    text = "提示：历史记录越长，单次请求消耗的 Token 越多，可随时点击「清空记忆」重置",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val next = (brainSettings.memorySize - 1).coerceAtLeast(0)
                                            memoryInputText = next.toString()
                                            onUpdateWatchSettings(null, null, null, next, null)
                                        },
                                        enabled = brainSettings.memorySize > 0,
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(0.dp),
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(Icons.Rounded.Remove, contentDescription = "减少轮数", modifier = Modifier.size(18.dp))
                                    }

                                    OutlinedTextField(
                                        value = memoryInputText,
                                        onValueChange = { raw ->
                                            val digits = raw.filter { it.isDigit() }.take(6)
                                            memoryInputText = digits
                                            val parsed = digits.toIntOrNull()
                                            if (parsed != null && parsed >= 0) {
                                                onUpdateWatchSettings(null, null, null, parsed, null)
                                            }
                                        },
                                        label = { Text("记忆轮数（0 = 不带记忆，无上限）") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp)
                                    )

                                    OutlinedButton(
                                        onClick = {
                                            val next = brainSettings.memorySize + 1
                                            memoryInputText = next.toString()
                                            onUpdateWatchSettings(null, null, null, next, null)
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(0.dp),
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(Icons.Rounded.Add, contentDescription = "增加轮数", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onClearMemory,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("清空记忆")
                                }

                                Button(
                                    onClick = { onTestVision(draftSnapshot) },
                                    enabled = !petState.visionTest.isRunning,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    if (petState.visionTest.isRunning) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(Icons.Rounded.RemoveRedEye, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (petState.visionTest.isRunning) "识图中..." else "测试识图")
                                }
                            }

                            if (petState.visionTest.summary.isNotBlank()) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(
                                        1.dp,
                                        if (petState.visionTest.isError) redColor.copy(alpha = 0.45f)
                                        else MaterialTheme.colorScheme.outlineVariant
                                    )
                                ) {
                                    Text(
                                        text = petState.visionTest.summary,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.5.sp
                                        ),
                                        color = if (petState.visionTest.isError) redColor else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Dialogs
    if (showSaveAsDialog) {
        TextInputDialog(
            title = "另存为新渠道",
            label = "新渠道名称",
            initialValue = "",
            confirmText = "保存",
            onDismiss = { showSaveAsDialog = false },
            onConfirm = { newName ->
                showSaveAsDialog = false
                onSaveChannel(newName, baseUrl, apiKey, model, temperature, disableThinking, reasoningEffort, null)
            }
        )
    }

    val targetSwitchChannel = pendingChannelSwitch
    if (targetSwitchChannel != null) {
        UnsavedChangesDialog(
            sectionName = "大脑渠道「${brainSettings.activeChannelName}」",
            onSaveAndContinue = {
                pendingChannelSwitch = null
                onSaveChannel(
                    brainSettings.activeChannelName,
                    baseUrl,
                    apiKey,
                    model,
                    temperature,
                    disableThinking,
                    reasoningEffort
                ) {
                    onSwitchChannel(targetSwitchChannel)
                }
            },
            onDiscardAndContinue = {
                pendingChannelSwitch = null
                resetDraftToSaved()
                onSwitchChannel(targetSwitchChannel)
            },
            onCancel = { pendingChannelSwitch = null }
        )
    }

    if (showRenameDialog) {
        TextInputDialog(
            title = "重命名渠道",
            label = "新名称",
            initialValue = brainSettings.activeChannelName,
            confirmText = "确定",
            onDismiss = { showRenameDialog = false },
            onConfirm = { newName ->
                showRenameDialog = false
                onRenameChannel(brainSettings.activeChannelName, newName)
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除渠道") },
            text = { Text("确定要删除渠道「${brainSettings.activeChannelName}」吗？") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDeleteChannel(brainSettings.activeChannelName)
                }) {
                    Text("删除", color = redColor)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showModelPickerDialog) {
        ModelSearchPickerDialog(
            models = modelFetchState.models,
            currentModel = model,
            onDismiss = { showModelPickerDialog = false },
            onSelect = { chosen ->
                model = chosen
                showModelPickerDialog = false
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonaPresetsSubTab(
    isDarkTheme: Boolean,
    brainSettings: BrainSettings,
    unsavedGuard: UnsavedGuardController,
    onSelectPreset: (String) -> Unit,
    onSavePreset: (String, String, (() -> Unit)?) -> Unit,
    onRenamePreset: (String, String) -> Unit,
    onDeletePreset: (String) -> Unit,
    onToggleAppendFormat: (Boolean) -> Unit,
    onSaveFormatTemplate: (String) -> Unit,
    onResetFormatTemplate: () -> Unit
) {
    val activeName = brainSettings.activePresetName
    val savedPrompt = brainSettings.activePresetPrompt

    var promptDraft by remember(activeName, savedPrompt) { mutableStateOf(savedPrompt) }
    var formatDraft by remember(brainSettings.formatPromptText) { mutableStateOf(brainSettings.formatPromptText) }
    var formatEditorExpanded by rememberSaveable { mutableStateOf(false) }

    val isPersonaDirty = promptDraft != savedPrompt
    val isFormatDirty = formatDraft != brainSettings.formatPromptText
    val isAnyDirty = isPersonaDirty || isFormatDirty

    val resetDrafts = {
        promptDraft = savedPrompt
        formatDraft = brainSettings.formatPromptText
    }

    SideEffect {
        unsavedGuard.sectionName = "人设「$activeName」"
        unsavedGuard.isDirtyProvider = { isAnyDirty }
        unsavedGuard.saveAction = { onSaved ->
            if (isFormatDirty) {
                onSaveFormatTemplate(formatDraft)
            }
            if (isPersonaDirty) {
                onSavePreset(activeName, promptDraft, onSaved)
            } else {
                onSaved()
            }
        }
        unsavedGuard.discardAction = resetDrafts
    }

    var showNewPresetDialog by remember { mutableStateOf(false) }
    var showRenamePresetDialog by remember { mutableStateOf(false) }
    var showDeletePresetConfirm by remember { mutableStateOf(false) }
    var pendingPresetSwitch by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Persona Presets Selector & Editor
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "人设预设库",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        DirtyStatusBadge(isDirty = isPersonaDirty, isDarkTheme = isDarkTheme)
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        brainSettings.presets.forEach { preset ->
                            FilterChip(
                                selected = preset.name == activeName,
                                onClick = {
                                    if (preset.name != activeName) {
                                        if (isPersonaDirty) {
                                            pendingPresetSwitch = preset.name
                                        } else {
                                            onSelectPreset(preset.name)
                                        }
                                    }
                                },
                                label = { Text(preset.name) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = promptDraft,
                        onValueChange = { promptDraft = it },
                        label = { Text("当前人设提示词（System Prompt）") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 6,
                        maxLines = 12,
                        shape = RoundedCornerShape(14.dp)
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onSavePreset(activeName, promptDraft, null) },
                            shape = RoundedCornerShape(12.dp),
                            colors = if (isPersonaDirty) {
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
                            Text(if (isPersonaDirty) "保存修改" else "保存人设", fontWeight = if (isPersonaDirty) FontWeight.Bold else FontWeight.Medium)
                        }

                        OutlinedButton(
                            onClick = { showNewPresetDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("新建")
                        }

                        OutlinedButton(
                            onClick = { showRenamePresetDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("重命名")
                        }

                        if (brainSettings.presets.size > 1) {
                            OutlinedButton(
                                onClick = { showDeletePresetConfirm = true },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("删除", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }

        // 2. Toggleable & Customizable Output Format Prompt Card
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "自动附加输出格式要求",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (brainSettings.appendFormatPrompt) {
                                    "已开启：若人设未写 JSON 要求，将自动拼接下方格式模板以解析台词、语气与动作"
                                } else {
                                    "已关闭：严格按人设原文发送，不附加任何隐藏 JSON 约束；纯文本回复将直接自然朗读"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Switch(
                            checked = brainSettings.appendFormatPrompt,
                            onCheckedChange = onToggleAppendFormat
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { formatEditorExpanded = !formatEditorExpanded }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (formatEditorExpanded) "收起自定义格式模板" else "展开编辑默认 JSON 格式模板",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                        Icon(
                            imageVector = if (formatEditorExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    AnimatedVisibility(visible = formatEditorExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = formatDraft,
                                onValueChange = { formatDraft = it },
                                label = { Text("自定义附加格式模板") },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 3,
                                maxLines = 7,
                                shape = RoundedCornerShape(14.dp)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { onSaveFormatTemplate(formatDraft) },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text("保存模板")
                                }
                                OutlinedButton(
                                    onClick = onResetFormatTemplate,
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text("恢复默认")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewPresetDialog) {
        TextInputDialog(
            title = "新建人设预设",
            label = "人设名称",
            initialValue = "",
            confirmText = "创建",
            onDismiss = { showNewPresetDialog = false },
            onConfirm = { newName ->
                showNewPresetDialog = false
                onSavePreset(newName, promptDraft, null)
            }
        )
    }

    val targetPreset = pendingPresetSwitch
    if (targetPreset != null) {
        UnsavedChangesDialog(
            sectionName = "人设「$activeName」",
            onSaveAndContinue = {
                pendingPresetSwitch = null
                onSavePreset(activeName, promptDraft) {
                    onSelectPreset(targetPreset)
                }
            },
            onDiscardAndContinue = {
                pendingPresetSwitch = null
                promptDraft = savedPrompt
                onSelectPreset(targetPreset)
            },
            onCancel = { pendingPresetSwitch = null }
        )
    }

    if (showRenamePresetDialog) {
        TextInputDialog(
            title = "重命名人设",
            label = "新名称",
            initialValue = activeName,
            confirmText = "确定",
            onDismiss = { showRenamePresetDialog = false },
            onConfirm = { newName ->
                showRenamePresetDialog = false
                onRenamePreset(activeName, newName)
            }
        )
    }

    if (showDeletePresetConfirm) {
        AlertDialog(
            onDismissRequest = { showDeletePresetConfirm = false },
            title = { Text("删除人设") },
            text = { Text("确定要删除人设「$activeName」吗？") },
            confirmButton = {
                TextButton(onClick = {
                    showDeletePresetConfirm = false
                    onDeletePreset(activeName)
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeletePresetConfirm = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun SliderSettingRow(
    label: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange
        )
    }
}

@Composable
private fun TextInputDialog(
    title: String,
    label: String,
    initialValue: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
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
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun ModelSearchPickerDialog(
    models: List<String>,
    currentModel: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(models, query) {
        val kw = query.trim().lowercase()
        if (kw.isEmpty()) {
            models
        } else {
            val tokens = kw.split(Regex("\\s+")).filter { it.isNotEmpty() }
            models.filter { m ->
                val low = m.lowercase()
                tokens.all { it in low }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择模型（共 ${filtered.size} 个）") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("输入关键词模糊搜索，如 vl / flash / 4o") },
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
                    items(filtered) { modelId ->
                        val isSelected = modelId == currentModel
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                    else MaterialTheme.colorScheme.surface
                                )
                                .clickable { onSelect(modelId) }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = modelId,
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
                                text = "没有匹配的模型，也可关闭弹窗后手动输入模型 ID。",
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
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}
