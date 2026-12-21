package com.aipet.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aipet.android.ui.i18n.LocalStrings
import com.aipet.android.ui.theme.StatusGreen
import com.aipet.android.ui.theme.StatusGreenDark

/**
 * 跨页面未保存修改守卫控制器：
 * 当前页面（大脑模型配置 / 人设编辑 / 语音 OpenAI TTS 配置）通过 DisposableEffect / SideEffect
 * 注册自己的脏状态与保存/放弃回调，供底部导航栏切换时统一拦截。
 */
@Stable
class UnsavedGuardController {
    var sectionName: String = ""
    var isDirtyProvider: () -> Boolean = { false }
    var saveAction: ((onSaved: () -> Unit) -> Unit)? = null
    var discardAction: (() -> Unit)? = null

    fun isDirty(): Boolean = isDirtyProvider()

    fun clear() {
        sectionName = ""
        isDirtyProvider = { false }
        saveAction = null
        discardAction = null
    }
}

@Composable
fun DirtyStatusBadge(
    isDirty: Boolean,
    isDarkTheme: Boolean
) {
    val s = LocalStrings.current
    val amberColor = if (isDarkTheme) Color(0xFFFBBF24) else Color(0xFFD97706)
    val greenColor = if (isDarkTheme) StatusGreenDark else StatusGreen
    val tint = if (isDirty) amberColor else greenColor

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = tint.copy(alpha = if (isDirty) 0.16f else 0.12f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (isDirty) Icons.Rounded.Circle else Icons.Rounded.Check,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(if (isDirty) 8.dp else 13.dp)
            )
            Text(
                text = if (isDirty) s.unsavedBadge else s.savedBadge,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = tint
            )
        }
    }
}

@Composable
fun UnsavedChangesDialog(
    sectionName: String,
    onSaveAndContinue: () -> Unit,
    onDiscardAndContinue: () -> Unit,
    onCancel: () -> Unit
) {
    val s = LocalStrings.current
    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(
                text = s.unsavedDialogTitle,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = s.unsavedDialogBodyFmt(sectionName)
            )
        },
        confirmButton = {
            Button(
                onClick = onSaveAndContinue,
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(s.unsavedSaveAndSwitch, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDiscardAndContinue) {
                    Text(s.unsavedDiscard, color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onCancel) {
                    Text(s.cancel)
                }
            }
        }
    )
}
