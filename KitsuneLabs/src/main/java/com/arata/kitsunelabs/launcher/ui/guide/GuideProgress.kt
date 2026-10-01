package com.arata.kitsunelabs.launcher.ui.guide

import com.arata.kitsunelabs.launcher.BuildKeys
import com.tencent.mmkv.MMKV

/**
 * 引导进度存储
 */
object GuideProgress {
    private val mmkv = MMKV.mmkvWithID(
        "${BuildKeys.LAUNCHER_IDENTIFIER}_guide",
        MMKV.MULTI_PROCESS_MODE
    )

    /**
     * 该组引导的持久化键
     */
    fun keyOf(group: GuideKeys.Keys) = when (group) {
        GuideKeys.Main -> "started_Main"
        GuideKeys.Editor -> "started_Editor"
    }

    /**
     * @return 该组引导是否已经播放过
     */
    fun isPlayed(group: GuideKeys.Keys): Boolean =
        mmkv.getBoolean(keyOf(group), false)

    /**
     * 标记该组引导已经播放
     */
    fun markPlayed(group: GuideKeys.Keys) {
        mmkv.putBoolean(keyOf(group), true).apply()
    }
}
