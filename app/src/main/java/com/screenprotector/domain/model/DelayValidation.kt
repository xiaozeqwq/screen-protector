package com.screenprotector.domain.model

/** 延时输入框的校验结果。错误只描述原因，文案由表现层按资源 id 渲染。 */
sealed interface DelayValidation {
    data class Valid(val seconds: Int) : DelayValidation
    data object Empty : DelayValidation
    data object NotANumber : DelayValidation
    data class OutOfRange(val min: Int, val max: Int) : DelayValidation
}

object DelayValidator {

    fun validate(input: String): DelayValidation {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return DelayValidation.Empty
        val seconds = trimmed.toIntOrNull() ?: return DelayValidation.NotANumber
        if (seconds < ScreenSaverConfig.MIN_DELAY_SECONDS || seconds > ScreenSaverConfig.MAX_DELAY_SECONDS) {
            return DelayValidation.OutOfRange(
                ScreenSaverConfig.MIN_DELAY_SECONDS,
                ScreenSaverConfig.MAX_DELAY_SECONDS
            )
        }
        return DelayValidation.Valid(seconds)
    }
}
