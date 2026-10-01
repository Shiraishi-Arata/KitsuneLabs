package com.arata.kitsunelabs.ui.layercontroller.data

import androidx.compose.foundation.shape.RoundedCornerShape
import com.arata.kitsunelabs.ui.layercontroller.observable.Modifiable
import com.arata.kitsunelabs.ui.layercontroller.utils.checkInRange
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 形状有效值范围
 */
val SHAPE_RANGE: ClosedFloatingPointRange<Float> = 0.0f..100.0f

/**
 * 简易的描述按钮的各角的数据类，单位：Dp
 */
@Serializable
data class ButtonShape(
    @SerialName("topStart")
    val topStart: Float,
    @SerialName("topEnd")
    val topEnd: Float,
    @SerialName("bottomEnd")
    val bottomEnd: Float,
    @SerialName("bottomStart")
    val bottomStart: Float
): Modifiable<ButtonShape> {
    constructor(size: Float) : this(size, size, size, size)

    init {
        checkInRange("topStart", topStart, SHAPE_RANGE)
        checkInRange("topEnd", topEnd, SHAPE_RANGE)
        checkInRange("bottomEnd", bottomEnd, SHAPE_RANGE)
        checkInRange("bottomStart", bottomStart, SHAPE_RANGE)
    }

    override fun isModified(other: ButtonShape): Boolean {
        return this.topStart != other.topStart ||
                this.topEnd != other.topEnd ||
                this.bottomEnd != other.bottomEnd ||
                this.bottomStart != other.bottomStart
    }
}

/**
 * 转换为 RoundedCornerShape
 */
fun ButtonShape.toAndroidShape() = RoundedCornerShape(
    topStart = topStart,
    topEnd = topEnd,
    bottomEnd = bottomEnd,
    bottomStart = bottomStart
)