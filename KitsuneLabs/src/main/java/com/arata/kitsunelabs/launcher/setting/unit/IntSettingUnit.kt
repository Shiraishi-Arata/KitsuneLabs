package com.arata.kitsunelabs.launcher.setting.unit

import com.arata.kitsunelabs.launcher.setting.launcherMMKV

class IntSettingUnit(
    key: String,
    defaultValue: Int,
    val valueRange: IntRange,
) : AbstractSettingUnit<Int>(key, defaultValue) {
    override fun readValue(): Int {
        return launcherMMKV().getInt(key, defaultValue)
            .coerceIn(valueRange)
    }

    override fun saveValue(v: Int): Int {
        return v.coerceIn(valueRange).also { value ->
            launcherMMKV().putInt(key, value).apply()
        }
    }

    override fun updateState(value: Int) {
        super.updateState(value.coerceIn(valueRange))
    }
}