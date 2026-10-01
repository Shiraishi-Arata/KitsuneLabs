package com.arata.kitsunelabs.launcher.game.control

import com.arata.kitsunelabs.ui.layercontroller.observable.ObservableControlLayout
import java.io.File

/**
 * 控件管理数据类
 */
data class ControlData(
    val file: File,
    val controlLayout: ObservableControlLayout,
    val isSupport: Boolean = true
)