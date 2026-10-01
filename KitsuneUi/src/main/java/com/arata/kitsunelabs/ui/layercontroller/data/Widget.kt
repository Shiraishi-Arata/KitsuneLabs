package com.arata.kitsunelabs.ui.layercontroller.data

import com.arata.kitsunelabs.ui.layercontroller.utils.getAButtonUUID

interface Widget

fun <E: Widget> createWidgetWithUUID(block: (uuid: String) -> E): E {
    return block(getAButtonUUID())
}