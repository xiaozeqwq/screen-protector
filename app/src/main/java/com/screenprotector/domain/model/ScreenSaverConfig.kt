package com.screenprotector.domain.model

/** 屏保样式。 */
enum class SaverStyle {
    /** 经典折线：多条折线在屏幕上弹跳并留下渐隐拖尾（Windows Mystify 风格）。 */
    MYSTIFY,

    /** 星空：星星从屏幕中心向外飞出（Windows Starfield 风格）。 */
    STARFIELD
}

/**
 * 屏保参数（纯领域模型，不依赖 Android）。
 *
 * 所有数值都带合法区间，[sanitize] 负责把任意来源（偏好存储、界面输入）的数据夹回区间，
 * 这样绘制层永远不用做防御性判断。
 */
data class ScreenSaverConfig(
    val delaySeconds: Int = DEFAULT_DELAY_SECONDS,
    val style: SaverStyle = DEFAULT_STYLE,
    val lineCount: Int = DEFAULT_LINE_COUNT,
    val speed: Float = DEFAULT_SPEED,
    val hue: Float = DEFAULT_HUE,
    val lineWidth: Float = DEFAULT_LINE_WIDTH
) {
    companion object {
        const val DEFAULT_DELAY_SECONDS = 10
        const val MIN_DELAY_SECONDS = 1
        const val MAX_DELAY_SECONDS = 3600

        val DEFAULT_STYLE = SaverStyle.MYSTIFY

        const val DEFAULT_LINE_COUNT = 5
        const val MIN_LINE_COUNT = 1
        const val MAX_LINE_COUNT = 12

        const val DEFAULT_SPEED = 1.0f
        const val MIN_SPEED = 0.2f
        const val MAX_SPEED = 3.0f

        const val DEFAULT_HUE = 200f
        const val MIN_HUE = 0f
        const val MAX_HUE = 360f

        const val DEFAULT_LINE_WIDTH = 3.0f
        const val MIN_LINE_WIDTH = 1.0f
        const val MAX_LINE_WIDTH = 12.0f

        /** 把任意配置夹回合法区间（色相按 360 取模）。 */
        fun sanitize(config: ScreenSaverConfig): ScreenSaverConfig = ScreenSaverConfig(
            delaySeconds = config.delaySeconds.coerceIn(MIN_DELAY_SECONDS, MAX_DELAY_SECONDS),
            style = config.style,
            lineCount = config.lineCount.coerceIn(MIN_LINE_COUNT, MAX_LINE_COUNT),
            speed = config.speed.coerceIn(MIN_SPEED, MAX_SPEED),
            hue = ((config.hue % MAX_HUE) + MAX_HUE) % MAX_HUE,
            lineWidth = config.lineWidth.coerceIn(MIN_LINE_WIDTH, MAX_LINE_WIDTH)
        )
    }
}
