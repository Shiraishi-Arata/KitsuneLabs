package com.arata.kitsunelabs.launcher.setting.unit

import com.arata.kitsunelabs.launcher.setting.launcherMMKV

class BooleanSettingUnit(key: String, defaultValue: Boolean) : AbstractSettingUnit<Boolean>(key, defaultValue) {
    override fun readValue(): Boolean {
        return launcherMMKV().getBoolean(key, defaultValue)
    }

    override fun saveValue(v: Boolean): Boolean {
        launcherMMKV().putBoolean(key, v).apply()
        return v
    }
}