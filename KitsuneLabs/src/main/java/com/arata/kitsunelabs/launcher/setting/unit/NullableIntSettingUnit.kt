package com.arata.kitsunelabs.launcher.setting.unit

import com.arata.kitsunelabs.launcher.setting.launcherMMKV

class NullableIntSettingUnit(
    key: String,
    defaultValue: Int?,
    val valueRange: IntRange
) : AbstractSettingUnit<Int?>(key, defaultValue) {
    override fun readValue(): Int? {
        val mmkv = launcherMMKV()
        return if (mmkv.containsKey(key)) {
            mmkv.getInt(key, 0)
        } else {
            defaultValue
        }
    }

    override fun saveValue(v: Int?): Int? {
        val mmkv = launcherMMKV()
        return if (v == null) {
            mmkv.remove(key).apply()
            null
        } else {
            v.coerceIn(valueRange).also { value ->
                mmkv.putInt(key, value).apply()
            }
        }
    }

    override fun updateState(value: Int?) {
        super.updateState(value?.coerceIn(valueRange))
    }
}