package com.screenprotector.ui

import com.screenprotector.domain.model.DelayValidation
import com.screenprotector.domain.model.SaverStyle
import com.screenprotector.domain.model.ScreenSaverConfig

/** 界面唯一状态。 */
data class ScreenSaverUiState(
    val delayInput: String = ScreenSaverConfig.DEFAULT_DELAY_SECONDS.toString(),
    val delayValidation: DelayValidation = DelayValidation.Valid(ScreenSaverConfig.DEFAULT_DELAY_SECONDS),
    val style: SaverStyle = ScreenSaverConfig.DEFAULT_STYLE,
    val lineCount: Int = ScreenSaverConfig.DEFAULT_LINE_COUNT,
    val speed: Float = ScreenSaverConfig.DEFAULT_SPEED,
    val hue: Float = ScreenSaverConfig.DEFAULT_HUE,
    val lineWidth: Float = ScreenSaverConfig.DEFAULT_LINE_WIDTH,
    val overlayPermissionGranted: Boolean = false,
    val countdownRemaining: Int? = null,
    val isOverlayShowing: Boolean = false,
    val error: UiError? = null
) {
    val isCountingDown: Boolean get() = countdownRemaining != null

    val delayValid: Boolean get() = delayValidation is DelayValidation.Valid

    val canStart: Boolean
        get() = overlayPermissionGranted && delayValid && !isCountingDown && !isOverlayShowing
}

/** 需要展示给用户的错误（文案在 UI 层按资源 id 渲染）。 */
enum class UiError {
    OVERLAY_ADD_FAILED
}
