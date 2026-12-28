package com.screenprotector.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import com.screenprotector.domain.model.ScreenSaverConfig
import com.screenprotector.domain.overlay.OverlayController

/**
 * 悬浮窗管理类：持有 WindowManager 与 [ScreenSaverView] 实例，负责挂载 / 卸载 / 重挂载。
 *
 * 窗口参数：全屏尺寸 + 覆盖型窗口类型 + 半透明像素格式 + 可获焦 + 可触摸 + 允许超出屏幕边界。
 */
class OverlayWindowManager(context: Context) : OverlayController {

    private val appContext: Context = context.applicationContext
    private val windowManager: WindowManager =
        appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var view: ScreenSaverView? = null
    private var currentConfig: ScreenSaverConfig? = null

    /** 悬浮层被隐藏（点击退出 / 外部移除）时回调，由表现层接到状态更新上。 */
    var onHidden: (() -> Unit)? = null

    override val isShowing: Boolean
        get() = view != null

    override fun show(config: ScreenSaverConfig): Boolean {
        val existing = view
        if (existing != null) {
            // 已显示时不重复添加，只刷新参数
            existing.applyConfig(config)
            currentConfig = config
            return true
        }

        val created = ScreenSaverView(appContext)
        created.applyConfig(config)
        created.onDismiss = { hide() }

        return try {
            windowManager.addView(created, buildLayoutParams())
            view = created
            currentConfig = config
            applySystemBarFlags(created)
            true
        } catch (e: RuntimeException) {
            // 悬浮窗权限被撤销 / 窗口令牌失效时 addView 会抛 BadTokenException 等
            Log.w(TAG, "悬浮窗添加失败", e)
            created.onDismiss = null
            false
        }
    }

    override fun hide() {
        val current = view ?: return
        view = null
        currentConfig = null
        current.onDismiss = null
        try {
            windowManager.removeViewImmediate(current)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "悬浮窗移除失败", e)
        }
        onHidden?.invoke()
    }

    override fun refresh() {
        val current = view ?: return
        try {
            // 先摘再挂：让 WindowManager 按新的屏幕尺寸重新测量窗口
            windowManager.removeViewImmediate(current)
            windowManager.addView(current, buildLayoutParams())
            applySystemBarFlags(current)
        } catch (e: RuntimeException) {
            Log.w(TAG, "悬浮窗重挂载失败", e)
            view = null
            currentConfig = null
            current.onDismiss = null
            onHidden?.invoke()
        }
    }

    private fun buildLayoutParams(): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_FULLSCREEN or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            flags,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // 不避让系统栏：窗口铺满整个物理屏幕（含状态栏/导航栏/挖孔区）
            params.fitInsetsTypes = 0
            params.fitInsetsSides = 0
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        return params
    }

    /** 请求隐藏系统栏（悬浮窗层级高于 SystemUI，即使隐藏失败也会被窗口本身盖住）。 */
    private fun applySystemBarFlags(target: ScreenSaverView) {
        target.post {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                target.windowInsetsController?.let { controller ->
                    controller.hide(WindowInsets.Type.systemBars())
                    controller.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                target.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    )
            }
        }
    }

    private companion object {
        const val TAG = "OverlayWindowManager"
    }
}
