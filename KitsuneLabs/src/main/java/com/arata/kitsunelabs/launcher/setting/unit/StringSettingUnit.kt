package com.arata.kitsunelabs.launcher.setting.unit

import com.arata.kitsunelabs.launcher.setting.launcherMMKV

class StringSettingUnit(key: String, defaultValue: String) : AbstractSettingUnit<String>(key, defaultValue) {
    override fun readValue(): String {
        return launcherMMKV().getString(key, defaultValue)!!
    }

    override fun saveValue(v: String): String {
        launcherMMKV().putString(key, v).apply()
        return v
    }
}