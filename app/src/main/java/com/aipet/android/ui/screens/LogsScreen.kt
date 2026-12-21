package com.aipet.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Token
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aipet.android.monitor.LogEntry
import com.aipet.android.monitor.LogLevel
import com.aipet.android.monitor.TokenStatsSnapshot
import com.aipet.android.monitor.TokenUsage
import com.aipet.android.network.UpdateCheckState
import com.aipet.android.ui.i18n.LocalAppLanguage
import com.aipet.android.ui.i18n.LocalStrings
import com.aipet.android.ui.theme.BlueAccent
import com.aipet.android.ui.theme.BlueAccentLight
import com.aipet.android.ui.theme.IndigoLight
import com.aipet.android.ui.theme.IndigoPrimary
import com.aipet.android.ui.theme.StatusGreen
import com.aipet.android.ui.theme.StatusGreenDark
import com.aipet.android.ui.theme.StatusRed
import com.aipet.android.ui.theme.StatusRedDark
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

@Composable
fun LogsScreen(
    isDarkTheme: Boolean,
    tokenStats: TokenStatsSnapshot,
    logs: List<LogEntry>,
    updateState: UpdateCheckState,
    onEnsureDateFresh: () -> Unit,
    onResetTokenStats: () -> Unit,
    onClearLogs: () -> Unit,
    onExportLogsText: (onlyWarnError: Boolean) -> String,
    onCheckUpdateManual: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val s = LocalStrings.current
    val currentLanguage = LocalAppLanguage.current
    var onlyWarnError by rememberSaveable { mutableStateOf(false) }
    var autoScrollEnabled by rememberSaveable { mutableStateOf(true) }
    var followPausedByScroll by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onEnsureDateFresh()
    }

    val warnErrorCount = remember(logs) {
        logs.count { it.level == LogLevel.WARN || it.level == LogLevel.ERROR }
    }
    val filteredLogs = remember(logs, onlyWarnError) {
        if (onlyWarnError) {
            logs.filter { it.level == LogLevel.WARN || it.level == LogLevel.ERROR }
        } else {
            logs
        }
    }
    val lastLogId = filteredLogs.lastOrNull()?.id

    val listState = rememberLazyListState()
    val isDragged by listState.interactionSource.collectIsDraggedAsState()
    val scrollGuard = remember {
        object {
            var programmatic = false
            var userInteracted = false
            var hasDoneInitialScroll = false
            var prevFilter = onlyWarnError
        }
    }

    // Track user drag/fling upward so incoming logs never yank the user back down —
    // even while the「自动滚动」switch stays ON (matches Windows edition behavior).
    LaunchedEffect(isDragged) {
        if (isDragged) {
            scrollGuard.userInteracted = true
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow {
            Triple(listState.isScrollInProgress, listState.canScrollForward, scrollGuard.userInteracted)
        }.collect { (scrolling, canForward, userInteracted) ->
            if (!scrollGuard.programmatic && userInteracted && canForward) {
                followPausedByScroll = true
            }
            if (!scrolling && !canForward) {
                followPausedByScroll = false
            }
            if (!scrolling) {
                scrollGuard.userInteracted = false
            }
        }
    }

    // Scroll to the latest log on first entry, filter switch, or when new logs arrive while following.
    LaunchedEffect(lastLogId, onlyWarnError, autoScrollEnabled) {
        if (filteredLogs.isEmpty()) return@LaunchedEffect
        val filterChanged = scrollGuard.prevFilter != onlyWarnError
        scrollGuard.prevFilter = onlyWarnError

        if (filterChanged) {
            followPausedByScroll = false
        }

        val targetIndex = filteredLogs.lastIndex
        val shouldJumpInstant = !scrollGuard.hasDoneInitialScroll || filterChanged
        if (shouldJumpInstant) {
            scrollGuard.hasDoneInitialScroll = true
            if (autoScrollEnabled || filterChanged) {
                scrollGuard.programmatic = true
                try {
                    listState.scrollToItem(targetIndex)
                } finally {
                    scrollGuard.programmatic = false
                }
            }
            return@LaunchedEffect
        }

        if (autoScrollEnabled && !followPausedByScroll) {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val gap = (targetIndex - lastVisible).coerceAtLeast(0)
            scrollGuard.programmatic = true
            try {
                if (gap <= 25) {
                    listState.animateScrollToItem(targetIndex)
                } else {
                    listState.scrollToItem(targetIndex)
                }
            } finally {
                scrollGuard.programmatic = false
            }
        }
    }

    val showJumpToBottom by remember(filteredLogs.size) {
        derivedStateOf {
            filteredLogs.isNotEmpty() && (
                followPausedByScroll || (!autoScrollEnabled && listState.canScrollForward)
            )
        }
    }

    val redColor = if (isDarkTheme) StatusRedDark else StatusRed

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Token KPI Section Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Token,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = s.tokenStatsTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            OutlinedButton(
                onClick = { showResetConfirm = true },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(s.resetStatsBtn, style = MaterialTheme.typography.labelMedium)
            }
        }

        // 2. Side-by-side KPI Cards (Session + Today)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TokenKpiCard(
                modifier = Modifier.weight(1f),
                title = s.sessionCardTitle,
                subtitle = s.sessionCardSubtitle,
                requests = tokenStats.sessionRequests,
                usage = tokenStats.session,
                accentColor = if (isDarkTheme) IndigoLight else IndigoPrimary
            )

            TokenKpiCard(
                modifier = Modifier.weight(1f),
                title = s.todayCardTitle,
                subtitle = tokenStats.todayDate,
                requests = tokenStats.todayRequests,
                usage = tokenStats.today,
                accentColor = if (isDarkTheme) BlueAccentLight else BlueAccent
            )
        }

        // 3. Real-Time Colored Log Terminal Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Terminal Header & Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = s.realtimeLogsTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val isFollowingActive = autoScrollEnabled && !followPausedByScroll
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = when {
                                isFollowingActive -> MaterialTheme.colorScheme.primaryContainer
                                autoScrollEnabled -> MaterialTheme.colorScheme.secondaryContainer
                                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                            },
                            border = BorderStroke(
                                1.dp,
                                when {
                                    isFollowingActive -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                    autoScrollEnabled -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                }
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    val next = !autoScrollEnabled
                                    autoScrollEnabled = next
                                    if (next) {
                                        followPausedByScroll = false
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VerticalAlignBottom,
                                    contentDescription = null,
                                    tint = if (autoScrollEnabled) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = if (autoScrollEnabled) s.autoScrollOn else s.autoScrollOff,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (autoScrollEnabled) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                val text = onExportLogsText(onlyWarnError)
                                if (text.isBlank()) {
                                    onShowMessage(s.noLogsToCopy)
                                } else {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("AIpet Logs", text))
                                    onShowMessage(s.copiedLogsCountFmt(filteredLogs.size))
                                }
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = s.copyAllDesc,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                onClearLogs()
                                followPausedByScroll = false
                                onShowMessage(s.clearedLogsMsg)
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = s.clearLogsDesc,
                                tint = redColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Filter Chips Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = !onlyWarnError,
                        onClick = { onlyWarnError = false },
                        label = { Text(s.filterAllFmt(logs.size)) }
                    )
                    FilterChip(
                        selected = onlyWarnError,
                        onClick = { onlyWarnError = true },
                        label = { Text(s.filterWarnErrorFmt(warnErrorCount)) }
                    )
                }

                // Colored Monospace Terminal Viewport
                val terminalBg = if (isDarkTheme) Color(0xFF0A0F1D) else Color(0xFFF8FAFC)
                val terminalBorder = if (isDarkTheme) Color(0xFF1E293B) else Color(0xFFE2E8F0)

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    color = terminalBg,
                    border = BorderStroke(1.dp, terminalBorder)
                ) {
                    if (filteredLogs.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (onlyWarnError) s.emptyWarnErrorLogs else s.emptyAllLogs,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxSize()) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                items(filteredLogs, key = { it.id }) { entry ->
                                    LogLineRow(entry = entry, isDarkTheme = isDarkTheme)
                                }
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = showJumpToBottom,
                                enter = fadeIn() + scaleIn(initialScale = 0.85f),
                                exit = fadeOut() + scaleOut(targetScale = 0.85f),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = 10.dp, bottom = 10.dp)
                            ) {
                                Surface(
                                    onClick = {
                                        autoScrollEnabled = true
                                        followPausedByScroll = false
                                        coroutineScope.launch {
                                            if (filteredLogs.isNotEmpty()) {
                                                scrollGuard.programmatic = true
                                                try {
                                                    listState.scrollToItem(filteredLogs.lastIndex)
                                                } finally {
                                                    scrollGuard.programmatic = false
                                                }
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    shadowElevation = 4.dp
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ArrowDownward,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = s.jumpToLatest,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Pinned Bottom Update Notification Bar (fixed directly above bottom navigation bar)
        UpdateNoticeBar(
            updateState = updateState,
            isDarkTheme = isDarkTheme,
            onDownloadClick = {
                val targetUrl = updateState.resolveDownloadUrl(isEnglish = currentLanguage.isEnglish)
                val opened = runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }.isSuccess
                if (!opened) {
                    onShowMessage(s.updateOpenLinkFailed)
                }
            },
            onCheckClick = onCheckUpdateManual
        )
    }

    // Reset Token Stats Confirmation Dialog
    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text(s.resetStatsDialogTitle) },
            text = { Text(s.resetStatsDialogBody) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        onResetTokenStats()
                        onShowMessage(s.resetStatsDoneMsg)
                    }
                ) {
                    Text(s.confirmReset, color = redColor, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(s.cancel)
                }
            }
        )
    }
}

@Composable
private fun UpdateNoticeBar(
    updateState: UpdateCheckState,
    isDarkTheme: Boolean,
    onDownloadClick: () -> Unit,
    onCheckClick: () -> Unit
) {
    val s = LocalStrings.current

    if (updateState.hasUpdate && updateState.latestVersion.isNotBlank()) {
        val accent = if (isDarkTheme) IndigoLight else IndigoPrimary
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDarkTheme) 0.55f else 0.72f),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.42f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = s.updateFoundTitleFmt(updateState.latestVersion),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (updateState.releaseNotes.isNotBlank()) {
                        Text(
                            text = updateState.releaseNotes.lines().firstOrNull { it.isNotBlank() }.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Button(
                    onClick = onDownloadClick,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(
                        text = s.updateDownloadBtn,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    } else {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (updateState.isChecking) {
                        s.updateCheckingFmt(updateState.currentVersion)
                    } else {
                        s.updateUpToDateFmt(updateState.currentVersion)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Spacer(modifier = Modifier.width(8.dp))

                TextButton(
                    onClick = onCheckClick,
                    enabled = !updateState.isChecking,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    if (updateState.isChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 1.8.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = s.updateCheckBtn,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun TokenKpiCard(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String,
    requests: Int,
    usage: TokenUsage,
    accentColor: Color
) {
    val s = LocalStrings.current
    val numFmt = remember { NumberFormat.getIntegerInstance(Locale.US) }

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.25f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accentColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = s.requestsCountFmt(requests),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }

            Text(
                text = numFmt.format(usage.totalTokens),
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace
                ),
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TokenBreakdownRow(s.tokenPrompt, numFmt.format(usage.promptTokens))
                TokenBreakdownRow(s.tokenCompletion, numFmt.format(usage.completionTokens))
                TokenBreakdownRow(s.tokenCache, numFmt.format(usage.cacheHitTokens))
                TokenBreakdownRow(s.tokenReasoning, numFmt.format(usage.reasoningTokens))
            }
        }
    }
}

@Composable
private fun TokenBreakdownRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun LogLineRow(entry: LogEntry, isDarkTheme: Boolean) {
    val levelColor = when (entry.level) {
        LogLevel.INFO -> if (isDarkTheme) Color(0xFF94A3B8) else Color(0xFF475569)
        LogLevel.CHAT -> if (isDarkTheme) Color(0xFF38BDF8) else Color(0xFF0284C7)
        LogLevel.VLM -> if (isDarkTheme) Color(0xFFA5B4FC) else Color(0xFF4F46E5)
        LogLevel.TTS -> if (isDarkTheme) StatusGreenDark else StatusGreen
        LogLevel.WARN -> if (isDarkTheme) Color(0xFFFBBF24) else Color(0xFFD97706)
        LogLevel.ERROR -> if (isDarkTheme) StatusRedDark else StatusRed
    }

    val rowBg = when (entry.level) {
        LogLevel.WARN -> levelColor.copy(alpha = if (isDarkTheme) 0.12f else 0.08f)
        LogLevel.ERROR -> levelColor.copy(alpha = if (isDarkTheme) 0.16f else 0.10f)
        else -> Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(rowBg)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = entry.timestamp,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 16.sp
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = levelColor.copy(alpha = 0.16f)
        ) {
            Text(
                text = entry.level.tag,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = levelColor,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = entry.message,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                lineHeight = 16.sp
            ),
            color = if (entry.level == LogLevel.ERROR || entry.level == LogLevel.WARN) {
                levelColor
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.weight(1f)
        )
    }
}
