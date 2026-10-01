package com.arata.kitsunelabs.ui.layercontroller.event

import com.arata.kitsunelabs.ui.layercontroller.observable.Modifiable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 按键点击事件
 * @param type 绑定的点击事件类型
 * @param key 事件唯一标识/事件值
 */
@Serializable
data class ClickEvent(
    @SerialName("type")
    val type: Type,
    @SerialName("key")
    val key: String
): Modifiable<ClickEvent> {
    @Serializable
    enum class Type {
        /**
         * 点击触发按键
         */
        @SerialName("key")
        Key,

        /**
         * 点击触发启动器事件
         */
        @SerialName("launcher_event")
        LauncherEvent,

        /**
         * 点击开关控件层
         */
        @SerialName("switch_layer")
        SwitchLayer,

        /**
         * 点击强制显示控件层
         */
        @SerialName("show_layer")
        ShowLayer,

        /**
         * 点击强制隐藏控件层
         */
        @SerialName("hide_layer")
        HideLayer,

        /**
         * 点击发送聊天消息
         */
        @SerialName("send_text")
        SendText;

        /**
         * 该点击事件类型是否关于控件层
         */
        fun isAboutLayers(): Boolean =
            this == SwitchLayer ||
                    this == ShowLayer ||
                    this == HideLayer
    }

    /**
     * 该点击事件是否关于控件层
     */
    fun isAboutLayers(): Boolean = type.isAboutLayers()

    override fun isModified(other: ClickEvent): Boolean {
        return this.type != other.type ||
                this.key != other.key
    }
}