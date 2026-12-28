package com.screenprotector.domain.repository

import com.screenprotector.domain.model.ScreenSaverConfig
import kotlinx.coroutines.flow.Flow

/** 屏保参数的持久化接口。 */
interface ScreenSaverSettingsRepository {

    /** 已持久化的配置，订阅时立即发射一次当前值。 */
    fun observeConfig(): Flow<ScreenSaverConfig>

    /** 保存配置（内部会做区间夹取）。 */
    suspend fun saveConfig(config: ScreenSaverConfig)
}
