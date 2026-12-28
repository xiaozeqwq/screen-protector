package com.screenprotector.domain.overlay

import com.screenprotector.domain.model.ScreenSaverConfig

/**
 * 悬浮屏保的控制接口。
 *
 * 表现层只依赖这个接口，不直接碰 WindowManager / Context。
 */
interface OverlayController {

    /** 悬浮层当前是否已挂载。 */
    val isShowing: Boolean

    /**
     * 显示全屏悬浮层。
     * @return true 表示已成功挂载；false 表示挂载失败（例如权限被撤销）。
     */
    fun show(config: ScreenSaverConfig): Boolean

    /** 移除悬浮层并停止动画。可重复调用。 */
    fun hide()

    /** 重新计算窗口尺寸并重挂载（屏幕旋转后调用）。 */
    fun refresh()
}
