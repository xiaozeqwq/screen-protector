package com.screenprotector.runtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 进程级的屏保运行状态。
 *
 * 倒计时与悬浮层状态由 ViewModel 写入，前台服务订阅它来更新通知并决定何时自停。
 * 只存纯数据，不持有 Context / View，进程被杀后自动清零。
 */
object ScreenSaverStatus {

    data class Snapshot(
        val countdownRemaining: Int? = null,
        val overlayShowing: Boolean = false
    ) {
        val isActive: Boolean get() = countdownRemaining != null || overlayShowing
    }

    private val _snapshot = MutableStateFlow(Snapshot())
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()

    fun update(countdownRemaining: Int?, overlayShowing: Boolean) {
        val next = Snapshot(countdownRemaining, overlayShowing)
        if (_snapshot.value != next) {
            _snapshot.value = next
        }
    }
}
