package com.screenprotector.data.prefs

import android.content.Context
import android.content.SharedPreferences
import com.screenprotector.domain.model.SaverStyle
import com.screenprotector.domain.model.ScreenSaverConfig
import com.screenprotector.domain.repository.ScreenSaverSettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/**
 * SharedPreferences 实现的配置仓库。
 *
 * 读：构造时同步读一次（SharedPreferences 本身会把整个文件读进内存），
 * 之后用 StateFlow 对外发射，避免每次订阅都重新解析。
 * 写：切到 IO 线程落盘，再更新内存中的 StateFlow。
 */
class SharedPrefsSettingsRepository(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ScreenSaverSettingsRepository {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val state = MutableStateFlow(read())

    override fun observeConfig(): Flow<ScreenSaverConfig> = state

    override suspend fun saveConfig(config: ScreenSaverConfig) {
        val sanitized = ScreenSaverConfig.sanitize(config)
        withContext(ioDispatcher) {
            prefs.edit()
                .putInt(KEY_DELAY, sanitized.delaySeconds)
                .putString(KEY_STYLE, sanitized.style.name)
                .putInt(KEY_LINE_COUNT, sanitized.lineCount)
                .putFloat(KEY_SPEED, sanitized.speed)
                .putFloat(KEY_HUE, sanitized.hue)
                .putFloat(KEY_LINE_WIDTH, sanitized.lineWidth)
                .apply()
        }
        state.value = sanitized
    }

    private fun read(): ScreenSaverConfig = ScreenSaverConfig.sanitize(
        ScreenSaverConfig(
            delaySeconds = prefs.getInt(KEY_DELAY, ScreenSaverConfig.DEFAULT_DELAY_SECONDS),
            style = readStyle(),
            lineCount = prefs.getInt(KEY_LINE_COUNT, ScreenSaverConfig.DEFAULT_LINE_COUNT),
            speed = prefs.getFloat(KEY_SPEED, ScreenSaverConfig.DEFAULT_SPEED),
            hue = prefs.getFloat(KEY_HUE, ScreenSaverConfig.DEFAULT_HUE),
            lineWidth = prefs.getFloat(KEY_LINE_WIDTH, ScreenSaverConfig.DEFAULT_LINE_WIDTH)
        )
    )

    private fun readStyle(): SaverStyle {
        val name = prefs.getString(KEY_STYLE, null) ?: return ScreenSaverConfig.DEFAULT_STYLE
        return SaverStyle.entries.firstOrNull { it.name == name } ?: ScreenSaverConfig.DEFAULT_STYLE
    }

    private companion object {
        const val PREFS_NAME = "screen_saver_settings"
        const val KEY_DELAY = "delay_seconds"
        const val KEY_STYLE = "style"
        const val KEY_LINE_COUNT = "line_count"
        const val KEY_SPEED = "speed"
        const val KEY_HUE = "hue"
        const val KEY_LINE_WIDTH = "line_width"
    }
}
