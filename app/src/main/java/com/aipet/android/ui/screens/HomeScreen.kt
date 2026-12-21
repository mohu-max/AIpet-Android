package com.aipet.android.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveRedEye
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aipet.android.data.WatchPhase
import com.aipet.android.pet.PetUiRuntimeState
import com.aipet.android.ui.i18n.LocalStrings
import com.aipet.android.ui.theme.BlueAccent
import com.aipet.android.ui.theme.IndigoPrimary
import com.aipet.android.ui.theme.StatusGreen
import com.aipet.android.ui.theme.StatusGreenDark
import com.aipet.android.ui.theme.StatusRed
import com.aipet.android.ui.theme.StatusRedDark
import com.aipet.android.util.PermissionStatus

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    isDarkTheme: Boolean,
    permissions: PermissionStatus,
    petState: PetUiRuntimeState,
    activePresetName: String,
    hasApiKey: Boolean,
    ttsEnabled: Boolean,
    ttsBackendLabel: String,
    onStartPet: () -> Unit,
    onStopPet: () -> Unit,
    onTogglePetVisibility: () -> Unit,
    onToggleAutoWatch: (Boolean) -> Unit,
    onToggleTtsEnabled: (Boolean) -> Unit,
    onRoastNow: () -> Unit,
    onRequestOverlay: () -> Unit,
    onRequestNotification: () -> Unit,
    onRequestBatteryOptimization: () -> Unit
) {
    val s = LocalStrings.current
    val greenColor = if (isDarkTheme) StatusGreenDark else StatusGreen
    val redColor = if (isDarkTheme) StatusRedDark else StatusRed
    val amberColor = Color(0xFFF59E0B)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Hero control card
        item {
            PetControlHeroCard(
                petState = petState,
                overlayGranted = permissions.overlayGranted,
                onStartPet = onStartPet,
                onStopPet = onStopPet,
                onTogglePetVisibility = onTogglePetVisibility
            )
        }

        // 2. Auto Screen-Watch Master Control & Real-time Status Card (Phase 2A)
        item {
            val phaseColor = when (petState.watchPhase) {
                WatchPhase.WATCHING, WatchPhase.SPEAKING -> greenColor
                WatchPhase.CAPTURING, WatchPhase.THINKING -> MaterialTheme.colorScheme.primary
                WatchPhase.CIRCUIT_BROKEN -> redColor
                WatchPhase.PAUSED -> amberColor
                WatchPhase.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = s.autoWatchTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = phaseColor.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = s.watchPhaseLabel(petState.watchPhase),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = phaseColor,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = petState.watchStatusDetail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = petState.autoWatchEnabled,
                            onCheckedChange = onToggleAutoWatch
                        )
                    }

                    // Circuit breaker warning banner
                    if (petState.circuitBreakerTripped) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = redColor.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, redColor.copy(alpha = 0.35f))
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Warning,
                                    contentDescription = null,
                                    tint = redColor,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = s.circuitBreakerBanner,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = redColor
                                )
                            }
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = (if (petState.hasScreenCapturePermission) greenColor else MaterialTheme.colorScheme.onSurfaceVariant)
                                .copy(alpha = 0.12f)
                        ) {
                            Text(
                                text = if (petState.hasScreenCapturePermission) s.screenPermGranted else s.screenPermPending,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (petState.hasScreenCapturePermission) greenColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = s.personaChipFmt(activePresetName),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f)
                        ) {
                            val memChipText = if (petState.memoryUnlimited) {
                                s.memoryChipUnlimitedFmt(petState.memoryCount)
                            } else {
                                s.memoryChipLimitedFmt(petState.memoryCount, petState.memoryLimit)
                            }
                            Text(
                                text = memChipText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }

                        if (!hasApiKey) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = redColor.copy(alpha = 0.12f)
                            ) {
                                Text(
                                    text = s.missingApiKeyChip,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = redColor,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Synchronized Voice / Pure-Bubble Silent Mode Toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (ttsEnabled) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (ttsEnabled) {
                                        Icons.AutoMirrored.Rounded.VolumeUp
                                    } else {
                                        Icons.AutoMirrored.Rounded.VolumeOff
                                    },
                                    contentDescription = null,
                                    tint = if (ttsEnabled) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (ttsEnabled) s.voiceRoastTitle else s.silentBubbleTitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (ttsEnabled) {
                                        s.voiceRoastSubtitleFmt(ttsBackendLabel)
                                    } else {
                                        s.silentBubbleSubtitle
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = ttsEnabled,
                            onCheckedChange = onToggleTtsEnabled
                        )
                    }

                    OutlinedButton(
                        onClick = onRoastNow,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RemoveRedEye,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(s.btnRoastNow, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // 3. Permission health check card
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = s.permCardTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (permissions.allGranted) {
                                    s.permAllReady
                                } else {
                                    s.permTapRedHint
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = (if (permissions.allGranted) greenColor else redColor).copy(alpha = 0.14f)
                        ) {
                            val grantedCount = listOf(
                                permissions.overlayGranted,
                                permissions.notificationGranted,
                                permissions.batteryOptimizationIgnored
                            ).count { it }
                            Text(
                                text = "$grantedCount / 3",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (permissions.allGranted) greenColor else redColor,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    PermissionCheckRow(
                        icon = Icons.Rounded.Layers,
                        title = s.permOverlayTitle,
                        subtitle = s.permOverlayDesc,
                        granted = permissions.overlayGranted,
                        greenColor = greenColor,
                        redColor = redColor,
                        onClick = onRequestOverlay
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )

                    PermissionCheckRow(
                        icon = Icons.Rounded.NotificationsActive,
                        title = s.permNotifTitle,
                        subtitle = s.permNotifDesc,
                        granted = permissions.notificationGranted,
                        greenColor = greenColor,
                        redColor = redColor,
                        onClick = onRequestNotification
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )

                    PermissionCheckRow(
                        icon = Icons.Rounded.BatteryChargingFull,
                        title = s.permBatteryTitle,
                        subtitle = s.permBatteryDesc,
                        granted = permissions.batteryOptimizationIgnored,
                        greenColor = greenColor,
                        redColor = redColor,
                        onClick = onRequestBatteryOptimization
                    )
                }
            }
        }

        // 4. Interaction quick guide card
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.TouchApp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = s.guideTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    GuideBullet(s.guideDragTitle, s.guideDragDesc)
                    GuideBullet(s.guideTapTitle, s.guideTapDesc)
                    GuideBullet(s.guideDoubleTapTitle, s.guideDoubleTapDesc)
                    GuideBullet(s.guideChatTitle, s.guideChatDesc)
                }
            }
        }
    }
}

@Composable
private fun PetControlHeroCard(
    petState: PetUiRuntimeState,
    overlayGranted: Boolean,
    onStartPet: () -> Unit,
    onStopPet: () -> Unit,
    onTogglePetVisibility: () -> Unit
) {
    val s = LocalStrings.current
    val gradient = Brush.linearGradient(
        colors = listOf(IndigoPrimary, BlueAccent)
    )

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(gradient)
                .padding(20.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = s.heroTitle,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val statusDesc = when {
                            petState.isServiceRunning && petState.isPetVisible -> s.heroStatusRunning
                            petState.isServiceRunning && !petState.isPetVisible -> s.heroStatusHidden
                            else -> s.heroStatusStopped
                        }
                        Text(
                            text = statusDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.88f)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.White.copy(alpha = 0.18f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (petState.isServiceRunning) Color(0xFF34D399)
                                        else Color.White.copy(alpha = 0.55f)
                                    )
                            )
                            Text(
                                text = if (petState.isServiceRunning) s.heroBadgeOnline else s.heroBadgeSleep,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Button(
                    onClick = {
                        if (petState.isServiceRunning) onStopPet() else onStartPet()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = if (petState.isServiceRunning) StatusRed else IndigoPrimary
                    )
                ) {
                    Icon(
                        imageVector = if (petState.isServiceRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (petState.isServiceRunning) {
                            s.btnStopPet
                        } else if (overlayGranted) {
                            s.btnStartPet
                        } else {
                            s.btnGrantAndStartPet
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (petState.isServiceRunning) {
                    OutlinedButton(
                        onClick = onTogglePetVisibility,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = if (petState.isPetVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (petState.isPetVisible) s.btnHidePetToNotif else s.btnShowPetOnScreen,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionCheckRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    greenColor: Color,
    redColor: Color,
    onClick: () -> Unit
) {
    val s = LocalStrings.current
    val statusColor = if (granted) greenColor else redColor
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Surface(
            shape = RoundedCornerShape(999.dp),
            color = statusColor.copy(alpha = 0.14f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Text(
                    text = if (granted) s.permStatusGranted else s.permStatusEnable,
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (!granted) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun GuideBullet(title: String, detail: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 7.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
