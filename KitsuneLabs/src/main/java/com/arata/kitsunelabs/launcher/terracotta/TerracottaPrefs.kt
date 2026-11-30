package com.arata.kitsunelabs.launcher.terracotta

import com.arata.kitsunelabs.launcher.setting.launcherMMKV

object TerracottaPrefs {
    private val mmkv get() = launcherMMKV()

    /**
     * 玩家已阅读的联机公告版本号
     */
    var noticeVersion: Int
        get() = mmkv.getInt("terracottaNoticeVer", -1)
        set(value) {
            mmkv.putInt("terracottaNoticeVer", value).apply()
        }
}
