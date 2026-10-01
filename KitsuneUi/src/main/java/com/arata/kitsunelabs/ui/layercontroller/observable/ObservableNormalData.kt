package com.arata.kitsunelabs.ui.layercontroller.observable

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arata.kitsunelabs.ui.layercontroller.data.ButtonPosition
import com.arata.kitsunelabs.ui.layercontroller.data.ButtonSize
import com.arata.kitsunelabs.ui.layercontroller.data.NormalData
import com.arata.kitsunelabs.ui.layercontroller.data.VisibilityType
import com.arata.kitsunelabs.ui.layercontroller.data.cloneNew
import com.arata.kitsunelabs.ui.layercontroller.data.filterValidEvent
import com.arata.kitsunelabs.ui.layercontroller.event.ClickEvent
import com.arata.kitsunelabs.ui.layercontroller.event.EventHandler

/**
 * 可观察的NormalData包装类
 */
class ObservableNormalData(data: NormalData) : ObservableWidget() {
    val text = ObservableTranslatableString(data.text)
    val uuid: String = data.uuid
    var position by mutableStateOf(data.position)
    var buttonSize by mutableStateOf(data.buttonSize)
    var buttonStyle by mutableStateOf(data.buttonStyle)
    var textAlignment by mutableStateOf(data.textAlignment)
    var textBold by mutableStateOf(data.textBold)
    var textItalic by mutableStateOf(data.textItalic)
    var textUnderline by mutableStateOf(data.textUnderline)
    var visibilityType by mutableStateOf(data.visibilityType)
    var clickEvents by mutableStateOf(data.clickEvents)
    var isSwipple by mutableStateOf(data.isSwipple)
    var isPenetrable by mutableStateOf(data.isPenetrable)
    var isToggleable by mutableStateOf(data.isToggleable)

    override val behavior: InteractionBehavior
        get() = InteractionBehavior.from(
            isSwipple = isSwipple,
            isToggleable = isToggleable
        )

    /**
     * 当前是否处于按下状态
     */
    var isPressed by mutableStateOf(false)
        private set

    /**
     * 开始触摸事件处理
     */
    private fun pressStart(
        eventHandler: EventHandler,
        allLayers: List<ObservableControlLayer>
    ) {
        when (behavior) {
            is InteractionBehavior.Toggle -> isPressed = !isPressed
            else -> {
                if (isPressed) return
                isPressed = true
            }
        }
        eventHandler.onKeyPressed(clickEvents, isPressed) { event ->
            eventHandler.onSwitchLayer(
                clickEvent = event,
                allLayers = allLayers,
                switch = { layer ->
                    layer.hide = !layer.hide
                },
                show = { layer ->
                    layer.hide = false
                },
                hide = { layer ->
                    layer.hide = true
                }
            )
            true
        }
    }

    override val internalRenderPosition: ButtonPosition
        get() = position

    override fun putRenderPosition(position: ButtonPosition) {
        this.position = position
    }

    override fun putWidgetSize(size: ButtonSize) {
        this.buttonSize = size
    }

    override val styleId: String?
        get() = buttonStyle

    override val widgetSize: ButtonSize
        get() = buttonSize

    override fun onCompositionStart(eventHandler: EventHandler?) {

    }

    override fun onCompositionDispose(eventHandler: EventHandler?) {
        if (isPressed) {
            //fix: 若本身未按下，不应该输出抬起事件
            isPressed = false
            eventHandler?.onKeyPressed(clickEvents, isPressed)
        }
    }

    override fun onCheckVisibilityType(): VisibilityType {
        return visibilityType
    }

    override fun supportsDeepTouchDetection(): Boolean {
        //如果有不可穿透按钮，只保留最顶层的一个不可穿透按钮及其上层的所有可穿透按钮
        return !isSwipple || !(isSwipple && isPenetrable)
    }

    override fun canProcess(): Boolean {
        //作为特性存在，筛除即可穿透又可滑动的按钮
        //因为我发现我怎么都修不好:(
        return isPenetrable && isSwipple
    }

    override fun onTouchEvent(
        eventHandler: EventHandler,
        allLayers: List<ObservableControlLayer>,
        activeWidgets: List<ObservableWidget>,
        addThis: () -> Unit,
        consumeEvent: (Boolean) -> Unit
    ) {
        if (activeWidgets.isEmpty()) {
            //新的按下事件
            addThis()
            consumeEvent(!isPenetrable)
            pressStart(eventHandler, allLayers)
        } else if (this !in activeWidgets && behavior.canBeSwipedTo) {
            //滑动联动
            //该控件允许被滑入，且活跃控件中无阻止滑动链的类型
            if (activeWidgets.none { it.behavior.blocksSwipeChain }) {
                addThis()
                pressStart(eventHandler, allLayers)
            }
        }
    }

    override fun isReleaseOnOutOfBounds(): Boolean = behavior.releaseOnOutOfBounds

    override fun onPointerBackInBounds(
        eventHandler: EventHandler,
        allLayers: List<ObservableControlLayer>
    ) {
        if (behavior.releaseOnOutOfBounds) {
            pressStart(eventHandler, allLayers)
        }
    }

    override fun onReleaseEvent(
        eventHandler: EventHandler,
        allLayers: List<ObservableControlLayer>
    ) {
        if (behavior is InteractionBehavior.Toggle || !isPressed) return
        isPressed = false
        eventHandler.onKeyPressed(clickEvents, isPressed)
    }

    fun addEvent(event: ClickEvent) {
        if (clickEvents.none { it.type == event.type && it.key == event.key }) {
            clickEvents = clickEvents + event
        }
    }

    fun removeEvent(event: ClickEvent) {
        removeEvent(event.type, event.key)
    }

    fun removeEvent(eventType: ClickEvent.Type, key: String) {
        clickEvents = clickEvents.filterNot { it.type == eventType && it.key == key }
    }

    /**
     * 移除所有匹配类型的点击事件
     */
    fun removeAllEvent(eventType: ClickEvent.Type) {
        clickEvents = clickEvents.filterNot { it.type == eventType }
    }

    fun removeAllEvent(events: Collection<ClickEvent>) {
        val keysToRemove = events.map { it.type to it.key }.toSet()
        clickEvents = clickEvents.filterNot { (it.type to it.key) in keysToRemove }
    }

    fun packNormal(): NormalData {
        return NormalData(
            text = text.pack(),
            uuid = uuid,
            position = position,
            buttonSize = buttonSize,
            buttonStyle = buttonStyle,
            textAlignment = textAlignment,
            textBold = textBold,
            textItalic = textItalic,
            textUnderline = textUnderline,
            visibilityType = visibilityType,
            _clickEvents = clickEvents.filterValidEvent(),
            isSwipple = isSwipple,
            isPenetrable = isPenetrable,
            isToggleable = isToggleable
        )
    }
}

fun ObservableNormalData.cloneNormal(): ObservableNormalData {
    return ObservableNormalData(packNormal().cloneNew())
}