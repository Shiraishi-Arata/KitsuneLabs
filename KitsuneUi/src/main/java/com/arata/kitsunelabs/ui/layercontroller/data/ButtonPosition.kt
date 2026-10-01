package com.arata.kitsunelabs.ui.layercontroller.data

import com.arata.kitsunelabs.ui.layercontroller.observable.Modifiable
import com.arata.kitsunelabs.ui.layercontroller.utils.checkInRange
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 按钮位置存储取值范围
 */
val POSITION_RANGE: IntRange = 0..10000

/**
 * 按钮的位置
 * @param x 0~10000
 * @param y 0~10000
 */
@Serializable
data class ButtonPosition(
    @SerialName("x")
    val x: Int,
    @SerialName("y")
    val y: Int
): Modifiable<ButtonPosition> {
    init {
        checkInRange("x", x, POSITION_RANGE)
        checkInRange("y", y, POSITION_RANGE)
    }

    /**
     * 计算x坐标百分比
     */
    fun xPercentage(): Float {
        return (x / 10000f).coerceAtMost(1f).coerceAtLeast(0f)
    }

    /**
     * 计算y坐标百分比
     */
    fun yPercentage(): Float {
        return (y / 10000f).coerceAtMost(1f).coerceAtLeast(0f)
    }

    override fun isModified(other: ButtonPosition): Boolean {
        return this.x != other.x ||
                this.y != other.y
    }
}

/**
 * 位于屏幕左上角
 */
val TopStartPosition = ButtonPosition(0, 0)

/**
 * 位于屏幕右上角
 */
val TopEndPosition = ButtonPosition(10000, 0)

/**
 * 位于屏幕中心
 */
val CenterPosition = ButtonPosition(5000, 5000)

/**
 * 位于屏幕左下角
 */
val BottomStartPosition = ButtonPosition(0, 10000)

/**
 * 位于屏幕右下角
 */
val BottomEndPosition = ButtonPosition(10000, 10000)
