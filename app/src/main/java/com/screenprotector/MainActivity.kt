package com.screenprotector

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import com.screenprotector.data.prefs.SharedPrefsSettingsRepository
import com.screenprotector.overlay.OverlayWindowManager
import com.screenprotector.ui.ScreenSaverScreen
import com.screenprotector.ui.ScreenSaverViewModel
import com.screenprotector.ui.theme.ScreenProtectorTheme

/**
 * 唯一 Activity：参数设置页 + 生命周期协调。
 *
 * 悬浮窗的显示 / 隐藏都在 [ScreenSaverViewModel] 里通过 [OverlayWindowManager] 驱动，
 * 这里只负责：权限检查与跳转、前后台切换、旋转重挂载、销毁清理。
 */
class MainActivity : ComponentActivity() {

    private lateinit var overlayManager: OverlayWindowManager
    private lateinit var viewModel: ScreenSaverViewModel

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        // 从系统授权页返回后重新检查
        viewModel.onPermissionStateChanged(Settings.canDrawOverlays(this))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        overlayManager = OverlayWindowManager(applicationContext)
        val repository = SharedPrefsSettingsRepository(applicationContext)
        viewModel = ViewModelProvider(
            this,
            ScreenSaverViewModel.factory(repository, overlayManager)
        )[ScreenSaverViewModel::class.java]
        overlayManager.onHidden = { viewModel.onOverlayHidden() }

        setContent {
            ScreenProtectorTheme {
                ScreenSaverScreen(
                    viewModel = viewModel,
                    onRequestOverlayPermission = { requestOverlayPermission() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 启动时 + 每次回到前台都重新检查权限（用户可能在系统设置里改过）
        viewModel.onPermissionStateChanged(Settings.canDrawOverlays(this))
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // 用户主动离开（Home / 最近任务）：取消倒计时，悬浮层若已显示一并移除
        viewModel.onAppBackgrounded()
    }

    override fun onStop() {
        super.onStop()
        // 悬浮层自己把 Activity 盖住时也会走到这里，此时不能移除悬浮层
        if (!overlayManager.isShowing) {
            viewModel.onCancelCountdown()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // 屏幕旋转：重新计算窗口尺寸并重挂载
        overlayManager.refresh()
    }

    override fun onDestroy() {
        overlayManager.hide()
        super.onDestroy()
    }

    private fun requestOverlayPermission() {
        val packageUri = Uri.parse("package:$packageName")
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri)
        try {
            overlayPermissionLauncher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            // 个别 ROM 没有悬浮窗授权页，退回应用详情页
            Log.w(TAG, "悬浮窗授权页不存在，改跳应用详情", e)
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
            try {
                overlayPermissionLauncher.launch(fallback)
            } catch (e2: ActivityNotFoundException) {
                Log.w(TAG, "应用详情页也不存在", e2)
            }
        }
    }

    private companion object {
        const val TAG = "MainActivity"
    }
}
