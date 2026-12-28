package com.screenprotector.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.screenprotector.domain.model.DelayValidation
import com.screenprotector.domain.model.DelayValidator
import com.screenprotector.domain.model.SaverStyle
import com.screenprotector.domain.model.ScreenSaverConfig
import com.screenprotector.domain.overlay.OverlayController
import com.screenprotector.domain.repository.ScreenSaverSettingsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 屏保页 ViewModel。
 *
 * 不持有 Context：悬浮窗操作全部走 [OverlayController] 抽象，
 * 权限状态由 Activity 检查后通过 [onPermissionStateChanged] 告知。
 */
class ScreenSaverViewModel(
    private val repository: ScreenSaverSettingsRepository,
    private val overlayController: OverlayController
) : ViewModel() {

    private val _uiState = MutableStateFlow(ScreenSaverUiState())
    val uiState: StateFlow<ScreenSaverUiState> = _uiState.asStateFlow()

    private var countdownJob: Job? = null
    private var persistJob: Job? = null
    private var persistedDelaySeconds: Int = ScreenSaverConfig.DEFAULT_DELAY_SECONDS

    init {
        viewModelScope.launch {
            val config = repository.observeConfig().first()
            persistedDelaySeconds = config.delaySeconds
            _uiState.update {
                it.copy(
                    delayInput = config.delaySeconds.toString(),
                    delayValidation = DelayValidator.validate(config.delaySeconds.toString()),
                    style = config.style,
                    lineCount = config.lineCount,
                    speed = config.speed,
                    hue = config.hue,
                    lineWidth = config.lineWidth
                )
            }
        }
    }

    // ------------------------------------------------------------ 参数输入

    fun onDelayInputChange(input: String) {
        val filtered = input.filter { it.isDigit() }.take(MAX_DELAY_DIGITS)
        val validation = DelayValidator.validate(filtered)
        _uiState.update {
            it.copy(delayInput = filtered, delayValidation = validation, error = null)
        }
        if (validation is DelayValidation.Valid) {
            persistedDelaySeconds = validation.seconds
            schedulePersist()
        }
    }

    fun onStyleChange(value: SaverStyle) {
        _uiState.update { it.copy(style = value) }
        schedulePersist()
    }

    fun onLineCountChange(value: Int) {
        _uiState.update {
            it.copy(
                lineCount = value.coerceIn(
                    ScreenSaverConfig.MIN_LINE_COUNT,
                    ScreenSaverConfig.MAX_LINE_COUNT
                )
            )
        }
        schedulePersist()
    }

    fun onSpeedChange(value: Float) {
        _uiState.update {
            it.copy(speed = value.coerceIn(ScreenSaverConfig.MIN_SPEED, ScreenSaverConfig.MAX_SPEED))
        }
        schedulePersist()
    }

    fun onHueChange(value: Float) {
        _uiState.update {
            it.copy(hue = value.coerceIn(ScreenSaverConfig.MIN_HUE, ScreenSaverConfig.MAX_HUE))
        }
        schedulePersist()
    }

    fun onLineWidthChange(value: Float) {
        _uiState.update {
            it.copy(
                lineWidth = value.coerceIn(
                    ScreenSaverConfig.MIN_LINE_WIDTH,
                    ScreenSaverConfig.MAX_LINE_WIDTH
                )
            )
        }
        schedulePersist()
    }

    // ------------------------------------------------------------ 权限

    fun onPermissionStateChanged(granted: Boolean) {
        _uiState.update { it.copy(overlayPermissionGranted = granted) }
        if (!granted) cancelCountdown()
    }

    // ------------------------------------------------------------ 启动 / 取消

    fun onStartClicked() {
        val state = _uiState.value
        val validation = DelayValidator.validate(state.delayInput)
        if (validation !is DelayValidation.Valid) {
            _uiState.update { it.copy(delayValidation = validation) }
            return
        }
        if (!state.overlayPermissionGranted) return
        if (countdownJob?.isActive == true || state.isOverlayShowing) return

        val config = currentConfig(validation.seconds)
        persistNow(config)
        startCountdown(validation.seconds, config)
    }

    fun onCancelCountdown() {
        cancelCountdown()
    }

    /** 应用退到后台：取消倒计时，悬浮层若已显示则一并移除。 */
    fun onAppBackgrounded() {
        cancelCountdown()
        if (overlayController.isShowing) {
            overlayController.hide()
            _uiState.update { it.copy(isOverlayShowing = false) }
        }
    }

    /** 悬浮层被隐藏（点击退出）时由 OverlayWindowManager 回调。 */
    fun onOverlayHidden() {
        _uiState.update { it.copy(isOverlayShowing = false) }
    }

    // ------------------------------------------------------------ 内部实现

    private fun startCountdown(seconds: Int, config: ScreenSaverConfig) {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            var remaining = seconds
            while (remaining > 0) {
                _uiState.update { it.copy(countdownRemaining = remaining) }
                delay(COUNTDOWN_TICK_MS)
                remaining -= 1
            }
            _uiState.update { it.copy(countdownRemaining = null) }

            val shown = overlayController.show(config)
            _uiState.update {
                it.copy(
                    isOverlayShowing = shown,
                    error = if (shown) null else UiError.OVERLAY_ADD_FAILED
                )
            }
        }
    }

    private fun cancelCountdown() {
        countdownJob?.cancel()
        countdownJob = null
        if (_uiState.value.countdownRemaining != null) {
            _uiState.update { it.copy(countdownRemaining = null) }
        }
    }

    private fun schedulePersist() {
        persistJob?.cancel()
        persistJob = viewModelScope.launch {
            delay(PERSIST_DEBOUNCE_MS)
            repository.saveConfig(currentConfig(persistedDelaySeconds))
        }
    }

    private fun persistNow(config: ScreenSaverConfig) {
        persistJob?.cancel()
        persistJob = viewModelScope.launch { repository.saveConfig(config) }
    }

    private fun currentConfig(delaySeconds: Int): ScreenSaverConfig {
        val state = _uiState.value
        return ScreenSaverConfig.sanitize(
            ScreenSaverConfig(
                delaySeconds = delaySeconds,
                style = state.style,
                lineCount = state.lineCount,
                speed = state.speed,
                hue = state.hue,
                lineWidth = state.lineWidth
            )
        )
    }

    override fun onCleared() {
        countdownJob?.cancel()
        persistJob?.cancel()
        overlayController.hide()
        super.onCleared()
    }

    companion object {
        private const val MAX_DELAY_DIGITS = 4
        private const val COUNTDOWN_TICK_MS = 1_000L
        private const val PERSIST_DEBOUNCE_MS = 250L

        fun factory(
            repository: ScreenSaverSettingsRepository,
            overlayController: OverlayController
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { ScreenSaverViewModel(repository, overlayController) }
        }
    }
}
