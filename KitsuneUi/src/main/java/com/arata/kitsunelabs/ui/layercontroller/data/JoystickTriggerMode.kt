package com.arata.kitsunelabs.ui.layercontroller.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 摇杆操控方式
 */
@Serializable
enum class JoystickTriggerMode {
    /**
     * 拖动触发
     * 手指需在摇杆上拖动才能使用
     */
    @SerialName("drag")
    DRAG,
    /**
     * 触碰触发
     * 手指碰到摇杆的可触摸范围即可触发并使用
     */
    @SerialName("touch")
    TOUCH
}
