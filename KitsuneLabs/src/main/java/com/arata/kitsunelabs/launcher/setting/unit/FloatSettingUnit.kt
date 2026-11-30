package com.arata.kitsunelabs.launcher.setting.unit

import com.arata.kitsunelabs.launcher.setting.launcherMMKV

class FloatSettingUnit(
    key: String,
    defaultValue: Float,
    val valueRange: ClosedFloatingPointRange<Float>
) : AbstractSettingUnit<Float>(key, defaultValue) {
    override fun readValue(): Float {
        return launcherMMKV().getFloat(key, defaultValue)
    }

    override fun saveValue(v: Float): Float {
        return v.coerceIn(valueRange).also { value ->
            launcherMMKV().putFloat(key, value).apply()
        }
    }

    override fun updateState(value: Float) {
        super.updateState(value.coerceIn(valueRange))
    }
}