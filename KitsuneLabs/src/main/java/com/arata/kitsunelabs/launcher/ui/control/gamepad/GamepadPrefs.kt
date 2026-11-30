package com.arata.kitsunelabs.launcher.ui.control.gamepad

import com.arata.kitsunelabs.launcher.setting.launcherMMKV

object GamepadPrefs {
    private val mmkv get() = launcherMMKV()

    /**
     * 是否已完成手柄输入模式的选择询问
     */
    var inputModePrompted: Boolean
        get() = mmkv.getBoolean("gamepadInputModePrompted", false)
        set(value) {
            mmkv.putBoolean("gamepadInputModePrompted", value).apply()
        }
}
