package com.arata.kitsunelabs.launcher.sponsor

import com.arata.kitsunelabs.launcher.setting.launcherMMKV

object SponsorPrefs {
    private val mmkv get() = launcherMMKV()

    /**
     * 上次已展示结算报告的上月赞助者月份标识
     */
    var lastReportMonth: String
        get() = mmkv.getString("lastSponsorReportMonth", "") ?: ""
        set(value) {
            mmkv.putString("lastSponsorReportMonth", value)
        }
}
