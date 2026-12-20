package com.aipet.android.capture

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.aipet.android.AiPetApplication
import com.aipet.android.overlay.FloatingPetService

/**
 * 透明录屏授权中转 Activity：
 * - 由主页按钮、小人双击/胶囊菜单或测试识图按需拉起；
 * - 发起 MediaProjectionManager.createScreenCaptureIntent()；
 * - 收到 RESULT_OK 后立即转发给 FloatingPetService，由 Service 先升级前台服务类型
 *   为 SPECIAL_USE | MEDIA_PROJECTION，再调用 getMediaProjection(resultCode, data)。
 */
class ScreenCapturePermissionActivity : ComponentActivity() {

    companion object {
        const val EXTRA_PENDING_ACTION = "extra_pending_action"
        const val EXTRA_CHAT_TEXT = "extra_chat_text"

        const val PENDING_ENABLE_AUTO_WATCH = "enable_auto_watch"
        const val PENDING_ROAST_NOW = "roast_now"
        const val PENDING_TEST_VISION = "test_vision"
        const val PENDING_CHAT_WITH_SCREEN = "chat_with_screen"

        fun createIntent(
            context: Context,
            pendingAction: String,
            chatText: String = ""
        ): Intent {
            return Intent(context, ScreenCapturePermissionActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_PENDING_ACTION, pendingAction)
                if (chatText.isNotBlank()) {
                    putExtra(EXTRA_CHAT_TEXT, chatText)
                }
            }
        }
    }

    private var pendingAction: String = PENDING_ENABLE_AUTO_WATCH
    private var pendingChatText: String = ""

    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val app = application as AiPetApplication
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val serviceIntent = Intent(this, FloatingPetService::class.java).apply {
                action = FloatingPetService.ACTION_GRANT_MEDIA_PROJECTION
                putExtra(FloatingPetService.EXTRA_PROJECTION_RESULT_CODE, result.resultCode)
                putExtra(FloatingPetService.EXTRA_PROJECTION_DATA, data)
                putExtra(EXTRA_PENDING_ACTION, pendingAction)
                if (pendingChatText.isNotBlank()) {
                    putExtra(EXTRA_CHAT_TEXT, pendingChatText)
                }
            }
            ContextCompat.startForegroundService(this, serviceIntent)
        } else {
            app.petRuntimeState.postNotice("已取消屏幕共享授权，本次看屏操作未执行。")
        }
        finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingAction = intent?.getStringExtra(EXTRA_PENDING_ACTION) ?: PENDING_ENABLE_AUTO_WATCH
        pendingChatText = intent?.getStringExtra(EXTRA_CHAT_TEXT).orEmpty()

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val captureIntent = manager.createScreenCaptureIntent()
        captureLauncher.launch(captureIntent)
    }
}
