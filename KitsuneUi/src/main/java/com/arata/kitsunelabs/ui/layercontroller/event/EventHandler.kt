package com.arata.kitsunelabs.ui.layercontroller.event

import com.arata.kitsunelabs.ui.layercontroller.observable.ObservableControlLayer

/**
 * 专用于处理控件触发事件的处理器
 * @param handle 处理事件
 */
class EventHandler(
    private val handle: (event: ClickEvent, pressed: Boolean) -> Unit = { _, _ -> }
) {
    /**
     * 普通的按钮按下事件
     * @param handle 决定是否处理该事件
     */
    internal fun onKeyPressed(
        clickEvents: List<ClickEvent>,
        isPressed: Boolean,
        handle: (ClickEvent) -> Boolean = { true }
    ) {
        for (event in clickEvents) {
            if (handle(event)) handle(event, isPressed)
        }
    }

    /**
     * 处理切换布局隐藏显示
     */
    internal fun onSwitchLayer(
        clickEvent: ClickEvent,
        allLayers: List<ObservableControlLayer>,
        switch: (ObservableControlLayer) -> Unit,
        show: (ObservableControlLayer) -> Unit,
        hide: (ObservableControlLayer) -> Unit
    ) {
        fun findLayer() = allLayers.find { it.uuid == clickEvent.key }

        when (clickEvent.type) {
            ClickEvent.Type.SwitchLayer -> findLayer()?.let { switch(it) }
            ClickEvent.Type.ShowLayer -> findLayer()?.let { show(it) }
            ClickEvent.Type.HideLayer -> findLayer()?.let { hide(it) }
            else -> {}
        }
    }
}