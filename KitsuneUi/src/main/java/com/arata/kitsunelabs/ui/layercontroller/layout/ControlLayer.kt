package com.arata.kitsunelabs.ui.layercontroller.layout

import com.arata.kitsunelabs.ui.layercontroller.data.JoystickData
import com.arata.kitsunelabs.ui.layercontroller.data.NormalData
import com.arata.kitsunelabs.ui.layercontroller.data.TextData
import com.arata.kitsunelabs.ui.layercontroller.data.VisibilityType
import com.arata.kitsunelabs.ui.layercontroller.observable.Modifiable
import com.arata.kitsunelabs.ui.layercontroller.observable.isModified
import com.arata.kitsunelabs.ui.layercontroller.utils.randomUUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 控制布局单个层级，像图层一样存储控制组件
 * @param name 层级的名称
 * @param hide 是否隐藏层级
 * @param hideWhenMouse 是否在实体鼠标操控后隐藏
 * @param hideWhenGamepad 是否在手柄操控后隐藏
 * @param visibilityType 层级的可见场景
 * @param normalButtons 普通的按钮列表
 * @param textBoxes 文本显示框列表
 * @param joystickButtons 摇杆控件列表
 */
@Serializable
data class ControlLayer(
    @SerialName("name")
    val name: String,
    @SerialName("uuid")
    val uuid: String,
    @SerialName("hide")
    val hide: Boolean,
    @SerialName("hideWhenMouse")
    val hideWhenMouse: Boolean = true,
    @SerialName("hideWhenGamepad")
    val hideWhenGamepad: Boolean = true,
    @SerialName("visibilityType")
    val visibilityType: VisibilityType,
    @SerialName("normalButtons")
    val normalButtons: List<NormalData> = emptyList(),
    @SerialName("textBoxes")
    val textBoxes: List<TextData> = emptyList(),
    @SerialName("joystickButtons")
    val joystickButtons: List<JoystickData> = emptyList()
): Modifiable<ControlLayer> {
    override fun isModified(other: ControlLayer): Boolean {
        return this.name != other.name ||
                this.uuid != other.uuid ||
                this.hide != other.hide ||
                this.hideWhenMouse != other.hideWhenMouse ||
                this.hideWhenGamepad != other.hideWhenGamepad ||
                this.visibilityType != other.visibilityType ||
                this.normalButtons.isModified(other.normalButtons) ||
                this.textBoxes.isModified(other.textBoxes) ||
                this.joystickButtons.isModified(other.joystickButtons)
    }
}

fun createNewLayer(defaultLayerName: String = ""): ControlLayer {
    return ControlLayer(
        name = defaultLayerName,
        uuid = randomUUID(),
        hide = false,
        hideWhenMouse = true,
        hideWhenGamepad = true,
        visibilityType = VisibilityType.ALWAYS
    )
}