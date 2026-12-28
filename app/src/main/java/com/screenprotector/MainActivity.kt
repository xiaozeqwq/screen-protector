package com.screenprotector

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.screenprotector.data.prefs.SharedPrefsSettingsRepository
import com.screenprotector.overlay.OverlayWindowManager
import com.screenprotector.service.ScreenSaverService
import com.screenprotector.ui.ScreenSaverScreen
import com.screenprotector.ui.ScreenSaverViewModel
import com.screenprotector.ui.theme.ScreenProtectorTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 唯一 Activity：参数设置页 + 生命周期协调。
 *
 * 悬浮窗的显示 / 隐藏都在 [ScreenSaverViewModel] 里通过 [OverlayWindowManager] 驱动，
 * 这里只负责：权限检查与跳转、前台服务拉起/停止、旋转重挂载、销毁清理。
 *
 * 注意：切到后台时**不**取消倒计时——计时在 ViewModel 里，
 * 由 [ScreenSaverService] 把进程保为前台，到点照常弹出屏保。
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

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 拒绝不影响计时，只是看不到通知栏进度 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        overlayManager = OverlayWindowManager(applicationContext)
        val repository = SharedPrefsSettingsRepository(applicationContext)
        viewModel = ViewModelProvider(
            this,
            ScreenSaverViewModel.factory(repository, overlayManager)
        )[ScreenSaverViewModel::class.java]
        overlayManager.onHidden = { viewModel.onOverlayHidden() }

        observeRunState()
        askNotificationPermission()

        setContent {
            ScreenProtectorTheme {
                ScreenSaverScreen(
                    viewModel = viewModel,
                    onRequestOverlayPermission = { requestOverlayPermission() }
                )
            }
        }
    }

    /**
     * 倒计时 / 屏保运行期间拉起前台服务保活；两者都结束时停掉服务。
     * 用 lifecycleScope（非 repeatOnLifecycle）：Activity 退到后台时也要继续观察。
     */
    private fun observeRunState() {
        lifecycleScope.launch {
            viewModel.uiState
                .map { it.countdownRemaining != null || it.isOverlayShowing }
                .distinctUntilChanged()
                .collect { active ->
                    if (active) {
                        ScreenSaverService.start(applicationContext)
                    } else {
                        ScreenSaverService.stop(applicationContext)
                    }
                }
        }
    }

    override fun onResume() {
        super.onResume()
        // 启动时 + 每次回到前台都重新检查权限（用户可能在系统设置里改过）
        viewModel.onPermissionStateChanged(Settings.canDrawOverlays(this))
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

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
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
