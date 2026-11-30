package com.arata.kitsunelabs.launcher.setting.unit

import com.arata.kitsunelabs.launcher.setting.launcherMMKV

class LongSettingUnit(
    key: String,
    defaultValue: Long,
    val valueRange: LongRange
) : AbstractSettingUnit<Long>(key, defaultValue) {
    override fun readValue(): Long {
        return launcherMMKV().getLong(key, defaultValue)
    }

    override fun saveValue(v: Long): Long {
        return v.coerceIn(valueRange).also { value ->
            launcherMMKV().putLong(key, value).apply()
        }
    }

    override fun updateState(value: Long) {
        super.updateState(value.coerceIn(valueRange))
    }
}